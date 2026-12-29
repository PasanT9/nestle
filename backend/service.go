package main

import (
	"context"
	"encoding/json"
	"errors"
	"math"
	"net/url"
	"slices"
	"strings"
	"sync"
	"time"
)

// Device is a plug as the app sees it.
type Device struct {
	ID         string   `json:"id"`
	Name       string   `json:"name"`
	Online     bool     `json:"online"`
	On         bool     `json:"on"`
	PowerWatts *float64 `json:"powerWatts,omitempty"`
}

type Snapshot struct {
	Devices   []Device `json:"devices"`
	UpdatedAt int64    `json:"updatedAt"`
	Warning   string   `json:"warning,omitempty"`
}

type PowerResult struct {
	ID    string `json:"id"`
	OK    bool   `json:"ok"`
	Error string `json:"error,omitempty"`
}

// spec is what a plug says it supports; it rarely changes, so it is cached on disk.
type spec struct {
	Switch     string `json:"switch"`     // status code of the relay, "" if none
	PowerScale int    `json:"powerScale"` // cur_power is in units of 10^-scale watts
}

type statusItem struct {
	Code  string          `json:"code"`
	Value json.RawMessage `json:"value"`
}

const (
	cacheFor     = 30 * time.Second
	minForced    = 10 * time.Second
	confirmDelay = time.Second
)

var (
	errNoSuchPlug = errors.New("That plug is not linked to your account.")
	errOffline    = errors.New("The plug is offline.")
)

// plugCategories are Tuya's categories for sockets, power strips and switches.
var plugCategories = []string{"cz", "pc", "kg"}

type Service struct {
	tuya      *TuyaClient
	uid       string
	specsPath string
	now       func() time.Time
	sleep     func(time.Duration)

	mu          sync.Mutex // also serialises Tuya calls, so concurrent requests share the cache
	specs       map[string]spec
	devices     []Device
	readAt      time.Time
	lastSuccess time.Time
	lastError   string
}

func NewService(tuya *TuyaClient, uid, specsPath string) *Service {
	s := &Service{tuya: tuya, uid: uid, specsPath: specsPath, now: time.Now, sleep: time.Sleep, specs: map[string]spec{}}
	readJSON(specsPath, &s.specs)
	return s
}

// Devices returns the cached states while they are fresh. If Tuya fails and there is
// an older copy, that is returned with a warning.
func (s *Service) Devices(ctx context.Context, force bool) (Snapshot, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.snapshot(ctx, force)
}

func (s *Service) snapshot(ctx context.Context, force bool) (Snapshot, error) {
	age := s.now().Sub(s.readAt)
	if !s.readAt.IsZero() && (age < minForced || (!force && age < cacheFor)) {
		return s.cached(""), nil
	}
	devices, err := s.load(ctx)
	s.note(err)
	if err != nil {
		if s.readAt.IsZero() {
			return Snapshot{}, err
		}
		return s.cached(err.Error() + " Showing the last known states."), nil
	}
	s.devices, s.readAt = devices, s.now()
	return s.cached(""), nil
}

func (s *Service) cached(warning string) Snapshot {
	return Snapshot{slices.Clone(s.devices), s.readAt.UnixMilli(), warning}
}

func (s *Service) note(err error) {
	if err != nil {
		s.lastError = err.Error()
		return
	}
	s.lastError, s.lastSuccess = "", s.now()
}

// load reads every plug linked to the app account with a single list call.
func (s *Service) load(ctx context.Context) ([]Device, error) {
	var list []struct {
		ID       string       `json:"id"`
		Name     string       `json:"name"`
		Category string       `json:"category"`
		Online   bool         `json:"online"`
		Status   []statusItem `json:"status"`
	}
	path := "/v1.0/users/" + url.PathEscape(s.uid) + "/devices?page_no=1&page_size=50"
	if err := s.tuya.call(ctx, "GET", path, nil, &list); err != nil {
		return nil, err
	}
	devices := []Device{}
	for _, item := range list {
		if !slices.Contains(plugCategories, item.Category) {
			continue
		}
		sp, err := s.spec(ctx, item.ID)
		if err != nil {
			return nil, err
		}
		if sp.Switch == "" {
			continue
		}
		d := Device{ID: item.ID, Name: item.Name, Online: item.Online}
		apply(&d, sp, item.Status)
		devices = append(devices, d)
	}
	return devices, nil
}

func (s *Service) spec(ctx context.Context, id string) (spec, error) {
	if sp, ok := s.specs[id]; ok {
		return sp, nil
	}
	type point struct{ Code, Type, Values string }
	var got struct {
		Functions []point `json:"functions"`
		Status    []point `json:"status"`
	}
	if err := s.tuya.call(ctx, "GET", "/v1.0/devices/"+url.PathEscape(id)+"/specifications", nil, &got); err != nil {
		return spec{}, err
	}
	var sp spec
	for _, f := range got.Functions {
		isSwitch := f.Type == "Boolean" && (f.Code == "switch" || strings.HasPrefix(f.Code, "switch_"))
		// A strip has several relays; the first one stands for the plug.
		if isSwitch && (sp.Switch == "" || f.Code == "switch_1" || f.Code == "switch") {
			sp.Switch = f.Code
		}
	}
	for _, p := range got.Status {
		if p.Code == "cur_power" {
			var values struct{ Scale int }
			json.Unmarshal([]byte(p.Values), &values)
			sp.PowerScale = values.Scale
		}
	}
	s.specs[id] = sp
	writeJSON(s.specsPath, s.specs)
	return sp, nil
}

func apply(d *Device, sp spec, status []statusItem) {
	for _, item := range status {
		switch item.Code {
		case sp.Switch:
			json.Unmarshal(item.Value, &d.On)
		case "cur_power":
			var raw float64
			if json.Unmarshal(item.Value, &raw) == nil {
				watts := raw / math.Pow10(sp.PowerScale)
				d.PowerWatts = &watts
			}
		}
	}
}

func (s *Service) command(ctx context.Context, d Device, on bool) error {
	body := map[string]any{"commands": []map[string]any{{"code": s.specs[d.ID].Switch, "value": on}}}
	err := s.tuya.call(ctx, "POST", "/v1.0/devices/"+url.PathEscape(d.ID)+"/commands", body, nil)
	s.note(err)
	if err != nil {
		// The plug may have switched even so. Make the next read go to Tuya.
		s.readAt = s.now().Add(-cacheFor)
	}
	return err
}

// find looks only at listed plugs, so a caller cannot put an arbitrary ID into a Tuya URL.
func (s *Service) find(ctx context.Context, id string) (int, error) {
	if s.readAt.IsZero() {
		if _, err := s.snapshot(ctx, false); err != nil {
			return 0, err
		}
	}
	i := slices.IndexFunc(s.devices, func(d Device) bool { return d.ID == id })
	if i < 0 {
		return 0, errNoSuchPlug
	}
	return i, nil
}

// SetPower switches one plug, then reads it back so the app shows its real state.
func (s *Service) SetPower(ctx context.Context, id string, on bool) (Device, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	i, err := s.find(ctx, id)
	if err != nil {
		return Device{}, err
	}
	if !s.devices[i].Online {
		return Device{}, errOffline
	}
	if err := s.command(ctx, s.devices[i], on); err != nil {
		return Device{}, err
	}
	// The reported state can lag behind the command, so allow one more read.
	d := s.devices[i]
	d.On = on
	for attempt := 0; attempt < 2; attempt++ {
		s.sleep(confirmDelay)
		var status []statusItem
		if s.tuya.call(ctx, "GET", "/v1.0/devices/"+url.PathEscape(id)+"/status", nil, &status) != nil {
			// The command was accepted; keep it and drop the now unknown power reading.
			d.On, d.PowerWatts = on, nil
			break
		}
		apply(&d, s.specs[id], status)
		if d.On == on {
			break
		}
	}
	s.devices[i] = d
	return d, nil
}

// SetAll switches every plug and reports each outcome.
func (s *Service) SetAll(ctx context.Context, on bool) ([]PowerResult, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if _, err := s.snapshot(ctx, false); err != nil {
		return nil, err
	}
	results := []PowerResult{}
	for i, d := range s.devices {
		err := errOffline
		if d.Online {
			err = s.command(ctx, d, on)
		}
		if err != nil {
			results = append(results, PowerResult{ID: d.ID, Error: err.Error()})
			continue
		}
		s.devices[i].On, s.devices[i].PowerWatts = on, nil
		results = append(results, PowerResult{ID: d.ID, OK: true})
	}
	// One list call confirms them all. Make the next read go to Tuya.
	s.sleep(confirmDelay)
	s.readAt = s.now().Add(-cacheFor)
	return results, nil
}

// Health reports whether Tuya is answering, using the cache so it costs no extra call.
func (s *Service) Health(ctx context.Context) (ok bool, message string, lastSuccess int64) {
	s.mu.Lock()
	defer s.mu.Unlock()
	snapshot, err := s.snapshot(ctx, false)
	if !s.lastSuccess.IsZero() {
		lastSuccess = s.lastSuccess.UnixMilli()
	}
	switch {
	case err != nil:
		return false, err.Error(), lastSuccess
	case s.lastError != "":
		return false, s.lastError, lastSuccess
	case len(snapshot.Devices) == 0:
		return false, "Connected to Tuya, but no plugs are linked. Check the app account link and TUYA_APP_UID.", lastSuccess
	}
	return true, "The backend and Tuya are both answering.", lastSuccess
}
