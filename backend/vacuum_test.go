package main

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"slices"
	"strings"
	"testing"
	"time"
)

func vacuumServer(t *testing.T, vac *Vacuum) http.Handler {
	usage := NewUsage(filepath.Join(t.TempDir(), "usage.json"), 100, time.Now)
	return NewServer(nil, usage, vac, testToken) // vacuum routes never touch the Tuya service
}

func vacuumCall(t *testing.T, h http.Handler, method, body, token string) (int, VacuumStatus) {
	r := httptest.NewRequest(method, "/v1/vacuum", strings.NewReader(body))
	r.Header.Set("Authorization", "Bearer "+token)
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	var got VacuumStatus
	json.Unmarshal(w.Body.Bytes(), &got)
	return w.Code, got
}

// actions lists the aiid of each action the fake received.
func actions(f *fakeVacuum) []int {
	ids := []int{}
	for _, r := range f.requests() {
		if r.Method != "action" {
			continue
		}
		var p struct {
			DID        string
			SIID, AIID int
		}
		json.Unmarshal(r.Params, &p)
		if p.DID != "123456" || p.SIID != 2 {
			f.t.Errorf("action sent to %q service %d", p.DID, p.SIID)
		}
		ids = append(ids, p.AIID)
	}
	return ids
}

func TestVacuumStateNames(t *testing.T) {
	for code, want := range map[int]string{
		4: "cleaning", 16: "cleaning", 17: "cleaning", 5: "paused",
		6: "returning", 19: "returning", 21: "returning", 24: "returning",
		2: "docked", 3: "docked", 9: "docked", 1: "idle", 15: "error", 11: "busy", 99: "busy",
	} {
		if got := stateName(code); got != want {
			t.Errorf("status %d = %q, want %q", code, got, want)
		}
	}
}

func TestVacuumStatusReportsStateAndBattery(t *testing.T) {
	f := newFakeVacuum(t)
	f.battery = 73
	s := NewVacuum(f.client("")).Status(context.Background())
	if !s.Configured || !s.Reachable || s.State != "docked" || s.Battery == nil || *s.Battery != 73 || s.Error != "" {
		t.Fatalf("%+v", s)
	}
}

func TestUnreachableVacuumSaysWhy(t *testing.T) {
	f := newFakeVacuum(t)
	f.silent = true
	s := NewVacuum(f.client("")).Status(context.Background())
	if !s.Configured || s.Reachable || s.Error != errVacuumUnreachable.Error() {
		t.Fatalf("%+v", s)
	}
}

func TestActionsSendTheirIDs(t *testing.T) {
	f := newFakeVacuum(t)
	h := vacuumServer(t, NewVacuum(f.client("")))
	for _, action := range []string{"start", "pause", "dock"} {
		if code, s := vacuumCall(t, h, "POST", `{"action":"`+action+`"}`, testToken); code != 200 || !s.Reachable {
			t.Fatal(action, code, s)
		}
	}
	if got := actions(f); len(got) != 3 || got[0] != 1 || got[1] != 7 || got[2] != 3 {
		t.Fatal(got)
	}
}

func TestStartResumesWhenPaused(t *testing.T) {
	f := newFakeVacuum(t)
	f.status = 5
	if _, err := NewVacuum(f.client("")).Do(context.Background(), "start", nil); err != nil {
		t.Fatal(err)
	}
	if got := actions(f); len(got) != 1 || got[0] != 8 {
		t.Fatal(got)
	}
}

func TestStartDoesNothingWhenAlreadyCleaning(t *testing.T) {
	f := newFakeVacuum(t)
	f.status = 4
	s, err := NewVacuum(f.client("")).Do(context.Background(), "start", nil)
	if err != nil || s.State != "cleaning" || len(actions(f)) != 0 {
		t.Fatal(s, err, actions(f))
	}
}

func TestOneLostReadReplyIsRetried(t *testing.T) {
	f := newFakeVacuum(t)
	f.drop = 1
	if s := NewVacuum(f.client("")).Status(context.Background()); !s.Reachable {
		t.Fatalf("%+v", s)
	}
}

// sent lists what would change the vacuum, in order, as "piid=value" or "action aiid [inputs]".
func sent(f *fakeVacuum) []string {
	out := []string{}
	for _, r := range f.requests() {
		switch r.Method {
		case "set_properties":
			var props []struct{ SIID, PIID, Value int }
			json.Unmarshal(r.Params, &props)
			for _, p := range props {
				out = append(out, fmt.Sprintf("%d=%d", p.PIID, p.Value))
			}
		case "action":
			var p struct {
				AIID int
				In   json.RawMessage
			}
			json.Unmarshal(r.Params, &p)
			out = append(out, fmt.Sprintf("action %d %s", p.AIID, p.In))
		}
	}
	return out
}

func TestStatusListsTheRooms(t *testing.T) {
	f := newFakeVacuum(t)
	s := NewVacuum(f.client("")).Status(context.Background())
	if !slices.Equal(s.Rooms, []Room{{3, "Living room"}, {7, "Kitchen"}}) {
		t.Fatalf("%+v", s.Rooms)
	}
}

func TestUnreadableRoomsDoNotHideTheVacuum(t *testing.T) {
	f := newFakeVacuum(t)
	f.rooms = "not json"
	if s := NewVacuum(f.client("")).Status(context.Background()); !s.Reachable || len(s.Rooms) != 0 {
		t.Fatalf("%+v", s)
	}
}

// Vacuum then mop, strong suction, water level 3, careful route.
var deepClean = []string{"4=4", "9=3", "10=3", "74=3"}

func TestStartSetsTheCleaningSettingsThenCleansEverywhere(t *testing.T) {
	f := newFakeVacuum(t)
	h := vacuumServer(t, NewVacuum(f.client("")))
	if code, _ := vacuumCall(t, h, "POST", `{"action":"start"}`, testToken); code != 200 {
		t.Fatal(code)
	}
	if got := sent(f); !slices.Equal(got, append(slices.Clone(deepClean), "action 1 []")) {
		t.Fatal(got)
	}
}

func TestStartCleansTheChosenRoomsInOrder(t *testing.T) {
	f := newFakeVacuum(t)
	h := vacuumServer(t, NewVacuum(f.client("")))
	if code, _ := vacuumCall(t, h, "POST", `{"action":"start","rooms":[7,3]}`, testToken); code != 200 {
		t.Fatal(code)
	}
	want := append(slices.Clone(deepClean), `action 16 [{"piid":15,"value":"7,3"}]`)
	if got := sent(f); !slices.Equal(got, want) {
		t.Fatal(got)
	}
}

func TestUnknownRoomStartsNothing(t *testing.T) {
	f := newFakeVacuum(t)
	h := vacuumServer(t, NewVacuum(f.client("")))
	if code, _ := vacuumCall(t, h, "POST", `{"action":"start","rooms":[99]}`, testToken); code != 400 {
		t.Fatal(code)
	}
	if got := sent(f); len(got) != 0 {
		t.Fatal(got)
	}
}

func TestRefusedSettingStartsNothing(t *testing.T) {
	f := newFakeVacuum(t)
	f.refuseSet = true
	h := vacuumServer(t, NewVacuum(f.client("")))
	if code, _ := vacuumCall(t, h, "POST", `{"action":"start"}`, testToken); code != 502 {
		t.Fatal(code)
	}
	if got := actions(f); len(got) != 0 {
		t.Fatal(got)
	}
}

func TestUnconfirmedSettingsStartNothing(t *testing.T) {
	f := newFakeVacuum(t)
	f.shortSet = true
	if _, err := NewVacuum(f.client("")).Do(context.Background(), "start", nil); err == nil {
		t.Fatal("expected a failure")
	}
	if got := actions(f); len(got) != 0 {
		t.Fatal(got)
	}
}

func TestResumingLeavesSettingsAlone(t *testing.T) {
	f := newFakeVacuum(t)
	f.status = 5
	if _, err := NewVacuum(f.client("")).Do(context.Background(), "start", []int{3}); err != nil {
		t.Fatal(err)
	}
	if got := sent(f); !slices.Equal(got, []string{"action 8 []"}) {
		t.Fatal(got)
	}
}

func TestUnknownActionIsRejected(t *testing.T) {
	f := newFakeVacuum(t)
	h := vacuumServer(t, NewVacuum(f.client("")))
	for _, body := range []string{`{"action":"explode"}`, `{}`, `nonsense`} {
		if code, _ := vacuumCall(t, h, "POST", body, testToken); code != 400 {
			t.Fatal(body, code)
		}
	}
	if len(f.requests()) != 0 {
		t.Fatal(f.requests())
	}
}

func TestNoVacuumConfigured(t *testing.T) {
	h := vacuumServer(t, nil)
	if code, s := vacuumCall(t, h, "GET", "", testToken); code != 200 || s.Configured {
		t.Fatal(code, s)
	}
	if code, _ := vacuumCall(t, h, "POST", `{"action":"start"}`, testToken); code != 404 {
		t.Fatal(code)
	}
}

func TestVacuumRoutesNeedTheToken(t *testing.T) {
	h := vacuumServer(t, nil)
	for _, method := range []string{"GET", "POST"} {
		if code, _ := vacuumCall(t, h, method, `{"action":"start"}`, "wrong"); code != 401 {
			t.Fatal(method, code)
		}
	}
}

func TestFailedActionIsSentOnce(t *testing.T) {
	f := newFakeVacuum(t)
	f.mute = true
	h := vacuumServer(t, NewVacuum(f.client("")))
	if code, _ := vacuumCall(t, h, "POST", `{"action":"dock"}`, testToken); code != 502 {
		t.Fatal(code)
	}
	time.Sleep(50 * time.Millisecond)
	if got := actions(f); len(got) != 1 {
		t.Fatal(got)
	}
}

func TestVacuumSettings(t *testing.T) {
	const token = "00112233445566778899aabbccddeeff"
	if v, err := vacuumFromEnv("", "", "192.168.1.5"); v != nil || err != nil {
		t.Fatal(v, err)
	}
	if v, err := vacuumFromEnv("123456789", token, ""); v == nil || err != nil {
		t.Fatal(v, err)
	}
	for _, bad := range [][3]string{
		{"123456789", "", ""}, {"", token, ""}, {"abc", token, ""},
		{"1", "short", ""}, {"1", token, "not-an-ip"},
	} {
		_, err := vacuumFromEnv(bad[0], bad[1], bad[2])
		if err == nil || !strings.Contains(err.Error(), "VACUUM_") || strings.Contains(err.Error(), token) {
			t.Fatal(bad, err)
		}
	}
}
