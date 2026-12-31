package main

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"sync"
	"testing"
	"time"
)

const (
	testID     = "access-id"
	testSecret = "access-secret"
	testToken  = "app-token-0123456789"
)

// fakeTuya checks every signature and serves two plugs and a lamp.
type fakeTuya struct {
	t      *testing.T
	mu     sync.Mutex
	on     map[string]bool
	calls  []string
	fail   map[string][]string // path -> queued error codes, or "500"
	tokens int
}

func (f *fakeTuya) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	f.mu.Lock()
	defer f.mu.Unlock()
	body, _ := io.ReadAll(r.Body)
	path := r.URL.Path
	f.calls = append(f.calls, r.Method+" "+path)
	isToken := strings.HasPrefix(path, "/v1.0/token")
	access := r.Header.Get("access_token")
	if isToken && access != "" {
		f.t.Errorf("token request must not send an access token")
	}
	want := sign(testID, testSecret, access, r.Header.Get("t"), r.Method, r.URL.RequestURI(), body)
	if r.Header.Get("sign") != want || r.Header.Get("sign_method") != "HMAC-SHA256" {
		f.t.Errorf("bad signature on %s", path)
	}
	reply := func(v any) { json.NewEncoder(w).Encode(map[string]any{"success": true, "result": v}) }
	if q := f.fail[path]; len(q) > 0 {
		f.fail[path] = q[1:]
		if q[0] == "500" {
			w.WriteHeader(500)
			return
		}
		io.WriteString(w, `{"success":false,"code":`+q[0]+`,"msg":"nope"}`)
		return
	}
	switch {
	case isToken:
		f.tokens++
		reply(map[string]any{"access_token": "at", "refresh_token": "rt", "expire_time": 7200})
	case path == "/v1.0/users/uid1/devices":
		var list []any
		for _, id := range []string{"p1", "p2"} {
			list = append(list, map[string]any{"id": id, "name": "Plug " + id, "category": "cz", "online": id == "p1",
				"status": []any{map[string]any{"code": "switch_1", "value": f.on[id]}, map[string]any{"code": "cur_power", "value": 125}}})
		}
		reply(append(list, map[string]any{"id": "lamp", "name": "Lamp", "category": "dj", "online": true}))
	case strings.HasSuffix(path, "/specifications"):
		reply(map[string]any{
			"functions": []any{map[string]any{"code": "countdown_1", "type": "Integer", "values": "{}"}, map[string]any{"code": "switch_1", "type": "Boolean", "values": "{}"}},
			"status":    []any{map[string]any{"code": "cur_power", "type": "Integer", "values": `{"unit":"W","scale":1}`}},
		})
	case strings.HasSuffix(path, "/commands"):
		var cmd struct {
			Commands []struct {
				Code  string
				Value bool
			}
		}
		json.Unmarshal(body, &cmd)
		if len(cmd.Commands) != 1 || cmd.Commands[0].Code != "switch_1" {
			f.t.Errorf("unexpected command %s", body)
		}
		f.on[strings.Split(path, "/")[3]] = cmd.Commands[0].Value
		reply(true)
	case strings.HasSuffix(path, "/status"):
		id := strings.Split(path, "/")[3]
		reply([]any{map[string]any{"code": "switch_1", "value": f.on[id]}, map[string]any{"code": "cur_power", "value": 430}})
	default:
		w.WriteHeader(404)
	}
}

func (f *fakeTuya) count(prefix string) (n int) {
	f.mu.Lock()
	defer f.mu.Unlock()
	for _, c := range f.calls {
		if strings.HasPrefix(c, prefix) {
			n++
		}
	}
	return
}

type rig struct {
	fake  *fakeTuya
	svc   *Service
	usage *Usage
	clock time.Time
	slept []time.Duration
	dir   string
}

func newRig(t *testing.T) *rig {
	r := &rig{fake: &fakeTuya{t: t, on: map[string]bool{}, fail: map[string][]string{}}, dir: t.TempDir(),
		clock: time.Date(2026, 12, 15, 12, 0, 0, 0, time.UTC)}
	server := httptest.NewServer(r.fake)
	t.Cleanup(server.Close)
	now := func() time.Time { return r.clock }
	r.usage = NewUsage(filepath.Join(r.dir, "usage.json"), 26000, now)
	client := NewTuyaClient(server.URL, testID, testSecret, r.usage)
	client.now = now
	client.sleep = func(d time.Duration) { r.slept = append(r.slept, d) }
	r.svc = NewService(client, "uid1", filepath.Join(r.dir, "specs.json"))
	r.svc.now = now
	r.svc.sleep = func(time.Duration) {}
	return r
}

func (r *rig) devices(t *testing.T, force bool) Snapshot {
	t.Helper()
	s, err := r.svc.Devices(context.Background(), force)
	if err != nil {
		t.Fatal(err)
	}
	return s
}

// Reference value computed with: printf ... | openssl dgst -sha256 -hmac secret
func TestSignMatchesTheDocumentedStringToSign(t *testing.T) {
	got := sign("id", "secret", "", "1000", "GET", "/v1.0/token?grant_type=1", nil)
	if got != "26B236FA93A7E031186E3F4DF643D6DAB40E385732C0B3854C8AE34D0C55E69A" {
		t.Fatalf("sign = %s", got)
	}
}

func TestListsOnlyPlugsWithScaledPower(t *testing.T) {
	r := newRig(t)
	r.fake.on["p1"] = true
	s := r.devices(t, false)
	if len(s.Devices) != 2 || !s.Devices[0].On || !s.Devices[0].Online || s.Devices[1].Online {
		t.Fatalf("devices = %+v", s.Devices)
	}
	if p := s.Devices[0].PowerWatts; p == nil || *p != 12.5 {
		t.Fatalf("power = %v", p)
	}
}

func TestCacheAndSpecificationsSaveCalls(t *testing.T) {
	r := newRig(t)
	r.devices(t, false)
	r.devices(t, false)
	r.devices(t, true) // forced, but too soon after the last read
	if n := r.fake.count("GET /v1.0/users/"); n != 1 {
		t.Fatalf("list calls = %d", n)
	}
	r.clock = r.clock.Add(time.Minute)
	r.devices(t, false)
	if r.fake.count("GET /v1.0/users/") != 2 || r.fake.count("GET /v1.0/devices/p1/specifications") != 1 {
		t.Fatalf("calls = %v", r.fake.calls)
	}
	if r.usage.Report().Calls != len(r.fake.calls) {
		t.Fatalf("counted %d of %d", r.usage.Report().Calls, len(r.fake.calls))
	}
}

func TestUsageSurvivesRestartAndResetsEachMonth(t *testing.T) {
	r := newRig(t)
	r.devices(t, false)
	calls := r.usage.Report().Calls
	again := NewUsage(filepath.Join(r.dir, "usage.json"), 26000, func() time.Time { return r.clock })
	if again.Report().Calls != calls || calls == 0 {
		t.Fatalf("reloaded %d, want %d", again.Report().Calls, calls)
	}
	r.clock = r.clock.AddDate(0, 1, 0)
	if got := again.Report(); got.Calls != 0 || got.Month != "2027-01" {
		t.Fatalf("new month = %+v", got)
	}
}

func TestRetriesWithExponentialBackoff(t *testing.T) {
	r := newRig(t)
	r.fake.fail["/v1.0/users/uid1/devices"] = []string{"500", "1199"}
	r.devices(t, false)
	if len(r.slept) != 2 || r.slept[1] != 2*r.slept[0] {
		t.Fatalf("slept %v", r.slept)
	}
}

func TestDoesNotRetryAnExhaustedQuota(t *testing.T) {
	r := newRig(t)
	r.fake.fail["/v1.0/users/uid1/devices"] = []string{"28841004"}
	_, err := r.svc.Devices(context.Background(), false)
	if err == nil || !strings.Contains(err.Error(), "quota") || r.fake.count("GET /v1.0/users/") != 1 {
		t.Fatalf("err = %v, calls = %v", err, r.fake.calls)
	}
}

func TestServesStaleStatesWithAWarningWhenTuyaFails(t *testing.T) {
	r := newRig(t)
	r.devices(t, false)
	r.clock = r.clock.Add(time.Minute)
	r.fake.fail["/v1.0/users/uid1/devices"] = []string{"500", "500", "500"}
	s := r.devices(t, false)
	if len(s.Devices) != 2 || s.Warning == "" {
		t.Fatalf("snapshot = %+v", s)
	}
}

func TestRefreshesExpiredAndRejectedTokens(t *testing.T) {
	r := newRig(t)
	r.devices(t, false)
	r.clock = r.clock.Add(3 * time.Hour)
	r.devices(t, false)
	if r.fake.count("GET /v1.0/token/rt") != 1 {
		t.Fatalf("calls = %v", r.fake.calls)
	}
	r.clock = r.clock.Add(time.Minute)
	r.fake.fail["/v1.0/users/uid1/devices"] = []string{"1010"}
	if s := r.devices(t, false); s.Warning != "" || r.fake.tokens != 3 {
		t.Fatalf("warning %q, tokens %d", s.Warning, r.fake.tokens)
	}
}

func TestSetPowerSendsTheSwitchAndReadsItBack(t *testing.T) {
	r := newRig(t)
	d, err := r.svc.SetPower(context.Background(), "p1", true)
	if err != nil || !d.On || d.PowerWatts == nil || *d.PowerWatts != 43 {
		t.Fatalf("device = %+v, err = %v", d, err)
	}
	if !r.devices(t, false).Devices[0].On {
		t.Fatal("cache not updated")
	}
}

func TestSetPowerRefusesOfflineAndUnknownPlugs(t *testing.T) {
	r := newRig(t)
	for _, id := range []string{"p2", "lamp", "../token"} {
		if _, err := r.svc.SetPower(context.Background(), id, true); err == nil {
			t.Fatalf("%s accepted", id)
		}
	}
	if r.fake.count("POST") != 0 {
		t.Fatal("a command was sent")
	}
}

func TestSetAllReportsEachPlug(t *testing.T) {
	r := newRig(t)
	got, err := r.svc.SetAll(context.Background(), true)
	if err != nil || len(got) != 2 || !got[0].OK || got[1].OK || got[1].Error == "" {
		t.Fatalf("results = %+v, err = %v", got, err)
	}
}

func TestAPIRequiresTheAppToken(t *testing.T) {
	r := newRig(t)
	api := NewServer(r.svc, r.usage, nil, testToken)
	request := func(method, path, auth, body string) *httptest.ResponseRecorder {
		w := httptest.NewRecorder()
		req := httptest.NewRequest(method, path, bytes.NewBufferString(body))
		req.Header.Set("Authorization", auth)
		api.ServeHTTP(w, req)
		return w
	}
	for _, auth := range []string{"", "Bearer wrong", testToken} {
		if w := request("GET", "/v1/devices", auth, ""); w.Code != 401 {
			t.Fatalf("%q got %d", auth, w.Code)
		}
	}
	if len(r.fake.calls) != 0 {
		t.Fatal("unauthorised request reached Tuya")
	}
	good := "Bearer " + testToken
	if w := request("POST", "/v1/devices/p1/power", good, `{"on":true}`); w.Code != 200 || !strings.Contains(w.Body.String(), `"on":true`) {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	if w := request("POST", "/v1/devices/p1/power", good, `{}`); w.Code != 400 {
		t.Fatalf("missing on: %d", w.Code)
	}
	for _, path := range []string{"/v1/devices", "/v1/usage", "/v1/diagnostics"} {
		if w := request("GET", path, good, ""); w.Code != 200 || strings.Contains(w.Body.String(), testSecret) {
			t.Fatalf("%s: %d %s", path, w.Code, w.Body)
		}
	}
}

func TestAFailedCommandMakesTheNextReadAskTuya(t *testing.T) {
	r := newRig(t)
	r.devices(t, false)
	// Tuya switched the plug but the reply was an error.
	r.fake.fail["/v1.0/devices/p1/commands"] = []string{"2008"}
	if _, err := r.svc.SetPower(context.Background(), "p1", true); err == nil {
		t.Fatal("expected the command to fail")
	}
	r.fake.on["p1"] = true
	if !r.devices(t, true).Devices[0].On {
		t.Fatal("served the state from before the command")
	}
}

func TestListensOnlyOnThisMachineUnlessTold(t *testing.T) {
	if got := listenAddr(""); got != "127.0.0.1:8080" {
		t.Fatalf("default listen address is %q", got)
	}
	if got := listenAddr(":8080"); got != ":8080" {
		t.Fatalf("configured address ignored: %q", got)
	}
}
