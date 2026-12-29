package main

import (
	"bytes"
	"context"
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"strconv"
	"strings"
	"sync"
	"time"
)

// TuyaClient calls the Tuya Cloud API.
// Signing: https://developer.tuya.com/en/docs/iot/new-singnature?id=Kbw0q34cs2e5g
type TuyaClient struct {
	baseURL, accessID, secret string
	usage                     *Usage
	http                      *http.Client
	now                       func() time.Time
	sleep                     func(time.Duration)

	mu      sync.Mutex // guards the token
	access  string
	refresh string
	expires time.Time
}

func NewTuyaClient(baseURL, accessID, secret string, usage *Usage) *TuyaClient {
	return &TuyaClient{
		baseURL: strings.TrimRight(baseURL, "/"), accessID: accessID, secret: secret, usage: usage,
		http: &http.Client{Timeout: 10 * time.Second}, now: time.Now, sleep: time.Sleep,
	}
}

// sign covers both kinds of request: token requests pass an empty access token.
// pathAndQuery must have its query keys in alphabetical order.
func sign(accessID, secret, access, t, method, pathAndQuery string, body []byte) string {
	bodyHash := sha256.Sum256(body)
	toSign := method + "\n" + hex.EncodeToString(bodyHash[:]) + "\n\n" + pathAndQuery
	mac := hmac.New(sha256.New, []byte(secret))
	mac.Write([]byte(accessID + access + t + toSign))
	return strings.ToUpper(hex.EncodeToString(mac.Sum(nil)))
}

// TuyaError is a refusal from Tuya. Its message is safe to show to the user.
type TuyaError struct {
	Code int
	Msg  string
}

func (e *TuyaError) Error() string {
	switch e.Code {
	case 28841004, 28841104:
		return "Your Tuya API quota for this month is used up."
	case 28841101, 28841105, 28841106:
		return "The Tuya project is missing an API subscription or authorisation."
	case 1004:
		return "Tuya rejected the request signature. Check the access ID and secret."
	case 2001:
		return "The plug is offline."
	}
	return fmt.Sprintf("Tuya error %d: %s", e.Code, e.Msg)
}

var errUnreachable = errors.New("Couldn't reach Tuya. Check the internet connection.")

const attempts = 3

// call makes an authorised request and decodes its result into out.
func (c *TuyaClient) call(ctx context.Context, method, path string, body, out any) error {
	var payload []byte
	if body != nil {
		var err error
		if payload, err = json.Marshal(body); err != nil {
			return err
		}
	}
	token, err := c.token(ctx)
	if err != nil {
		return err
	}
	err = c.send(ctx, method, path, token, payload, out)
	var refused *TuyaError
	if errors.As(err, &refused) && (refused.Code == 1010 || refused.Code == 1011) {
		c.forget(token)
		if token, err = c.token(ctx); err != nil {
			return err
		}
		err = c.send(ctx, method, path, token, payload, out)
	}
	return err
}

func (c *TuyaClient) forget(token string) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.access == token {
		c.access, c.refresh = "", ""
	}
}

func (c *TuyaClient) token(ctx context.Context) (string, error) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.access != "" && c.now().Before(c.expires) {
		return c.access, nil
	}
	var got struct {
		Access  string `json:"access_token"`
		Refresh string `json:"refresh_token"`
		Seconds int    `json:"expire_time"`
	}
	var err error = errUnreachable
	if c.refresh != "" {
		err = c.send(ctx, "GET", "/v1.0/token/"+c.refresh, "", nil, &got)
		c.refresh = ""
	}
	if err != nil {
		err = c.send(ctx, "GET", "/v1.0/token?grant_type=1", "", nil, &got)
	}
	if err != nil {
		return "", err
	}
	c.access, c.refresh = got.Access, got.Refresh
	c.expires = c.now().Add(time.Duration(got.Seconds)*time.Second - time.Minute)
	return c.access, nil
}

// send makes one request, backing off and retrying failures that are likely to pass.
// Every command we send sets an absolute state, so repeating one is harmless.
func (c *TuyaClient) send(ctx context.Context, method, path, access string, body []byte, out any) error {
	wait := 500 * time.Millisecond
	for attempt := 1; ; attempt++ {
		retry, err := c.once(ctx, method, path, access, body, out)
		if err == nil || !retry || attempt == attempts || ctx.Err() != nil {
			return err
		}
		c.sleep(wait)
		wait *= 2
	}
}

func (c *TuyaClient) once(ctx context.Context, method, path, access string, body []byte, out any) (retry bool, err error) {
	req, err := http.NewRequestWithContext(ctx, method, c.baseURL+path, bytes.NewReader(body))
	if err != nil {
		return false, errUnreachable
	}
	t := strconv.FormatInt(c.now().UnixMilli(), 10)
	req.Header.Set("client_id", c.accessID)
	req.Header.Set("t", t)
	req.Header.Set("sign_method", "HMAC-SHA256")
	req.Header.Set("sign", sign(c.accessID, c.secret, access, t, method, path, body))
	if access != "" {
		req.Header.Set("access_token", access)
	}
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}

	c.usage.Add()
	res, err := c.http.Do(req)
	if err != nil {
		// The error text holds the URL, which can carry the refresh token, so drop it.
		return true, errUnreachable
	}
	defer res.Body.Close()
	data, err := io.ReadAll(io.LimitReader(res.Body, 4<<20))
	if err != nil || res.StatusCode >= 500 || res.StatusCode == 429 {
		return true, errUnreachable
	}
	var envelope struct {
		Success bool            `json:"success"`
		Code    int             `json:"code"`
		Msg     string          `json:"msg"`
		Result  json.RawMessage `json:"result"`
	}
	if err := json.Unmarshal(data, &envelope); err != nil {
		return false, fmt.Errorf("Tuya sent an unreadable reply (HTTP %d).", res.StatusCode)
	}
	if !envelope.Success {
		switch envelope.Code {
		case 1110, 1111, 1199: // too many concurrent or frequent requests, system busy
			retry = true
		}
		return retry, &TuyaError{envelope.Code, envelope.Msg}
	}
	if out == nil {
		return false, nil
	}
	if err := json.Unmarshal(envelope.Result, out); err != nil {
		return false, errors.New("Tuya sent a reply in an unexpected shape.")
	}
	return false, nil
}
