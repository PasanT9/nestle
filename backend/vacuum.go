package main

import (
	"context"
	"encoding/hex"
	"encoding/json"
	"errors"
	"net"
	"slices"
	"strconv"
	"strings"
)

var (
	errBadAction = errors.New(`The request needs "action": "start", "pause" or "dock".`)
	errNoVacuum  = errors.New("No vacuum is set up on the backend.")
	errRefused   = errors.New("The vacuum refused the request.")
	errBadRoom   = errors.New("The vacuum doesn't have that room. Refresh and choose again.")
)

// Vacuum is the Xiaomi S40 Pro (xiaomi.vacuum.ov71gl), controlled over the local network only.
// The property and action numbers come from its specification on miot-spec.org.
type Vacuum struct{ miio *Miio }

// VacuumStatus is what the app is told about the vacuum.
type VacuumStatus struct {
	Configured bool   `json:"configured"`
	Reachable  bool   `json:"reachable"`
	State      string `json:"state,omitempty"`
	Battery    *int   `json:"battery,omitempty"`
	Error      string `json:"error,omitempty"`
	Rooms      []Room `json:"rooms,omitempty"`
}

// Room is a room on the vacuum's saved map.
type Room struct {
	ID   int    `json:"id"`
	Name string `json:"name"`
}

// Every new clean is a deep clean: vacuum before mopping, strong suction, most water, careful route.
// These are property numbers and values on service 2.
var cleanSettings = []struct{ piid, value int }{{4, 4}, {9, 3}, {10, 3}, {74, 3}}

const (
	statusPaused = 5

	actionStart  = 1
	actionDock   = 3
	actionPause  = 7
	actionResume = 8
	actionRooms  = 16

	roomIDsInput = 15
)

func NewVacuum(miio *Miio) *Vacuum { return &Vacuum{miio} }

// vacuumFromEnv returns nil when no vacuum is set up. Errors name the setting, never its value.
func vacuumFromEnv(id, token, ip string) (*Vacuum, error) {
	if id == "" && token == "" {
		return nil, nil
	}
	deviceID, err := strconv.ParseUint(id, 10, 32)
	if err != nil {
		return nil, errors.New("VACUUM_ID must be the vacuum's numeric device ID")
	}
	key, err := hex.DecodeString(token)
	if err != nil || len(key) != 16 {
		return nil, errors.New("VACUUM_TOKEN must be 32 hex characters")
	}
	if ip != "" && net.ParseIP(ip) == nil {
		return nil, errors.New("VACUUM_IP must be an IP address, or left out")
	}
	return NewVacuum(NewMiio(uint32(deviceID), key, ip)), nil
}

func stateName(code int) string {
	switch code {
	case 4, 16, 17:
		return "cleaning"
	case statusPaused:
		return "paused"
	case 6, 19, 21, 24:
		return "returning"
	case 2, 3, 9:
		return "docked"
	case 1:
		return "idle"
	case 15:
		return "error"
	}
	return "busy"
}

type property struct {
	DID   string          `json:"did"`
	SIID  int             `json:"siid"`
	PIID  int             `json:"piid"`
	Code  int             `json:"code,omitempty"`
	Value json.RawMessage `json:"value,omitempty"`
}

type reading struct {
	status, battery int
	rooms           []Room
}

func (v *Vacuum) did() string { return strconv.FormatUint(uint64(v.miio.id), 10) }

func (v *Vacuum) read(ctx context.Context) (reading, error) {
	wanted := []property{{DID: v.did(), SIID: 2, PIID: 2}, {DID: v.did(), SIID: 3, PIID: 1}, {DID: v.did(), SIID: 2, PIID: 16}}
	var got []property
	if err := v.miio.Call(ctx, "get_properties", wanted, &got); err != nil {
		return reading{}, err
	}
	var r reading
	if len(got) != len(wanted) || got[0].Code != 0 || got[1].Code != 0 ||
		json.Unmarshal(got[0].Value, &r.status) != nil || json.Unmarshal(got[1].Value, &r.battery) != nil {
		return reading{}, errRefused
	}
	// The rooms are a JSON document inside a string. Without them the vacuum still works.
	var text string
	var info struct{ Rooms []Room }
	if json.Unmarshal(got[2].Value, &text) == nil && json.Unmarshal([]byte(text), &info) == nil {
		r.rooms = info.Rooms
	}
	return r, nil
}

func (v *Vacuum) Status(ctx context.Context) VacuumStatus {
	r, err := v.read(ctx)
	if err != nil {
		return VacuumStatus{Configured: true, Error: err.Error()}
	}
	return VacuumStatus{Configured: true, Reachable: true, State: stateName(r.status), Battery: &r.battery, Rooms: r.rooms}
}

// Do starts, pauses or docks, then reads the vacuum back. Rooms apply to a new clean only, in the
// order given; none means the whole home.
func (v *Vacuum) Do(ctx context.Context, action string, rooms []int) (VacuumStatus, error) {
	var err error
	switch action {
	case "start":
		err = v.start(ctx, rooms)
	case "pause":
		err = v.act(ctx, actionPause, []any{})
	case "dock":
		err = v.act(ctx, actionDock, []any{})
	default:
		err = errBadAction
	}
	if err != nil {
		return VacuumStatus{}, err
	}
	return v.Status(ctx), nil
}

func (v *Vacuum) start(ctx context.Context, rooms []int) error {
	now, err := v.read(ctx)
	if err != nil {
		return err
	}
	switch {
	case stateName(now.status) == "cleaning":
		return nil // A second tap before the screen caught up.
	case now.status == statusPaused:
		// Starting a paused vacuum would begin a new clean, so continue the old one.
		return v.act(ctx, actionResume, []any{})
	}
	ids := make([]string, len(rooms))
	for i, id := range rooms {
		if !slices.ContainsFunc(now.rooms, func(r Room) bool { return r.ID == id }) {
			return errBadRoom
		}
		ids[i] = strconv.Itoa(id)
	}
	if err := v.configure(ctx); err != nil {
		return err
	}
	if len(ids) == 0 {
		return v.act(ctx, actionStart, []any{})
	}
	return v.act(ctx, actionRooms, []any{map[string]any{"piid": roomIDsInput, "value": strings.Join(ids, ",")}})
}

func (v *Vacuum) configure(ctx context.Context) error {
	wanted := []map[string]any{}
	for _, s := range cleanSettings {
		wanted = append(wanted, map[string]any{"did": v.did(), "siid": 2, "piid": s.piid, "value": s.value})
	}
	var got []struct{ Code int }
	if err := v.miio.Call(ctx, "set_properties", wanted, &got); err != nil {
		return err
	}
	if len(got) != len(wanted) {
		return errRefused
	}
	for _, r := range got {
		if r.Code != 0 {
			return errRefused
		}
	}
	return nil
}

func (v *Vacuum) act(ctx context.Context, aiid int, in []any) error {
	var got struct {
		Code int `json:"code"`
	}
	params := map[string]any{"did": v.did(), "siid": 2, "aiid": aiid, "in": in}
	if err := v.miio.Call(ctx, "action", params, &got); err != nil {
		return err
	}
	if got.Code != 0 {
		return errRefused
	}
	return nil
}
