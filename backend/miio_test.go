package main

import (
	"context"
	"encoding/binary"
	"encoding/hex"
	"encoding/json"
	"errors"
	"net"
	"sync"
	"testing"
	"time"
)

const (
	vacID    = uint32(123456)
	vacStamp = uint32(1767225600)
)

var vacToken, _ = hex.DecodeString("00112233445566778899aabbccddeeff")

type vacRequest struct {
	ID     int             `json:"id"`
	Method string          `json:"method"`
	Params json.RawMessage `json:"params"`
}

// fakeVacuum speaks enough of the protocol on loopback. Like the real one it ignores bad checksums.
type fakeVacuum struct {
	t          *testing.T
	conn       *net.UDPConn
	mu         sync.Mutex
	got        []vacRequest
	status     int
	battery    int
	mute       bool   // never answers a request, but still answers hello
	silent     bool   // answers nothing
	replyToken []byte // when set, replies are sealed with another token
	staleFirst bool   // sends a late reply to an older request before the real one
	drop       int    // number of replies to lose before answering
	refuseSet  bool   // rejects a setting change
	shortSet   bool   // answers a setting change with no results
	nullError  bool   // puts "error": null in replies
	rooms      string // the room-information property
}

func newFakeVacuum(t *testing.T) *fakeVacuum {
	conn, err := net.ListenUDP("udp4", &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1)})
	if err != nil {
		t.Fatal(err)
	}
	f := &fakeVacuum{t: t, conn: conn, status: 9, battery: 100,
		rooms: `{"rooms":[{"id":3,"name":"Living room"},{"id":7,"name":"Kitchen"}],"map_uid":1}`}
	t.Cleanup(func() { conn.Close() })
	return f
}

// client starts the fake, so set its fields first, and points a Miio at it, finding it by "broadcast".
func (f *fakeVacuum) client(hint string) *Miio {
	go f.serve()
	m := NewMiio(vacID, vacToken, hint)
	m.port = f.conn.LocalAddr().(*net.UDPAddr).Port
	m.broadcast = "127.0.0.1"
	m.timeout = 100 * time.Millisecond
	return m
}

func (f *fakeVacuum) requests() []vacRequest {
	f.mu.Lock()
	defer f.mu.Unlock()
	return append([]vacRequest(nil), f.got...)
}

func (f *fakeVacuum) serve() {
	buf := make([]byte, 4096)
	for {
		n, from, err := f.conn.ReadFromUDP(buf)
		if err != nil {
			return
		}
		for _, reply := range f.handle(buf[:n]) {
			f.conn.WriteToUDP(reply, from)
		}
	}
}

func (f *fakeVacuum) handle(packet []byte) [][]byte {
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.silent {
		return nil
	}
	if len(packet) == 32 && binary.BigEndian.Uint32(packet[4:]) == 0xffffffff {
		hello := make([]byte, 32)
		copy(hello, packet[:4])
		binary.BigEndian.PutUint32(hello[8:], vacID)
		binary.BigEndian.PutUint32(hello[12:], vacStamp)
		return [][]byte{hello}
	}
	plain, err := decodePacket(packet, vacToken)
	if err != nil {
		return nil
	}
	var req vacRequest
	if err := json.Unmarshal(plain, &req); err != nil {
		f.t.Errorf("bad request %q: %v", plain, err)
		return nil
	}
	if stamp := binary.BigEndian.Uint32(packet[12:]); stamp < vacStamp {
		f.t.Errorf("request stamp %d is behind the vacuum's clock", stamp)
	}
	f.got = append(f.got, req)
	if f.drop > 0 {
		f.drop--
		return nil
	}
	if f.mute {
		return nil
	}
	token := vacToken
	if f.replyToken != nil {
		token = f.replyToken
	}
	seal := func(v any) []byte {
		b, _ := json.Marshal(v)
		return encodePacket(vacID, vacStamp, token, b)
	}
	replies := [][]byte{}
	if f.staleFirst {
		replies = append(replies, seal(map[string]any{"id": req.ID - 1, "result": "old"}))
	}
	reply := map[string]any{"id": req.ID, "result": f.result(req)}
	if f.nullError {
		reply["error"] = nil
	}
	return append(replies, seal(reply))
}

func (f *fakeVacuum) result(req vacRequest) any {
	switch req.Method {
	case "get_properties":
		var wanted []struct {
			DID  string `json:"did"`
			SIID int    `json:"siid"`
			PIID int    `json:"piid"`
		}
		json.Unmarshal(req.Params, &wanted)
		out := []map[string]any{}
		for _, w := range wanted {
			var value any = f.status
			if w.SIID == 3 {
				value = f.battery
			} else if w.PIID == 16 {
				value = f.rooms
			}
			out = append(out, map[string]any{"did": w.DID, "siid": w.SIID, "piid": w.PIID, "code": 0, "value": value})
		}
		return out
	case "set_properties":
		code := 0
		if f.refuseSet {
			code = -4004
		}
		var wanted []any
		json.Unmarshal(req.Params, &wanted)
		out := []map[string]any{}
		for range wanted {
			out = append(out, map[string]any{"code": code})
		}
		if f.shortSet {
			return out[:0]
		}
		return out
	case "action":
		return map[string]any{"code": 0}
	}
	return "pong"
}

func ping(m *Miio) (string, error) {
	var out string
	err := m.Call(context.Background(), "ping", []any{}, &out)
	return out, err
}

func TestPacketMatchesPythonMiio(t *testing.T) {
	got := encodePacket(123456, 1767225600, vacToken, []byte(`{"id": 1, "method": "miIO.info", "params": []}`))
	want := "21310050000000000001e2406955b90083035ccafe9e696718cbfa0e84d78f042a36b2b7afa85bd6a9f1ed82b485a3d6c2c13a12855c97fc9a0bd7be55469c61b5393611ac2c922588d969ad8c226bde"
	if hex.EncodeToString(got) != want {
		t.Fatalf("packet = %x", got)
	}
}

func TestCallReturnsResult(t *testing.T) {
	f := newFakeVacuum(t)
	if out, err := ping(f.client("127.0.0.1")); err != nil || out != "pong" {
		t.Fatal(out, err)
	}
}

func TestFindsVacuumByBroadcastWhenAddressIsStale(t *testing.T) {
	f := newFakeVacuum(t)
	m := f.client("192.0.2.1") // nothing lives here
	for range 2 {
		if out, err := ping(m); err != nil || out != "pong" {
			t.Fatal(out, err)
		}
	}
}

func TestIgnoresOtherDeviceID(t *testing.T) {
	f := newFakeVacuum(t)
	m := f.client("127.0.0.1")
	m.id = vacID + 1
	if _, err := ping(m); !errors.Is(err, errVacuumUnreachable) {
		t.Fatal(err)
	}
}

func TestIgnoresReplyWithOldRequestID(t *testing.T) {
	f := newFakeVacuum(t)
	f.staleFirst = true
	if out, err := ping(f.client("127.0.0.1")); err != nil || out != "pong" {
		t.Fatal(out, err)
	}
}

func TestWrongTokenIsReported(t *testing.T) {
	f := newFakeVacuum(t)
	f.replyToken = make([]byte, 16)
	if _, err := ping(f.client("127.0.0.1")); !errors.Is(err, errVacuumToken) {
		t.Fatal(err)
	}
}

func TestSilentVacuumIsUnreachable(t *testing.T) {
	f := newFakeVacuum(t)
	f.silent = true
	if _, err := ping(f.client("127.0.0.1")); !errors.Is(err, errVacuumUnreachable) {
		t.Fatal(err)
	}
}

func TestLostReplyIsNotResent(t *testing.T) {
	f := newFakeVacuum(t)
	f.mute = true
	if _, err := ping(f.client("127.0.0.1")); !errors.Is(err, errVacuumMute) {
		t.Fatal(err)
	}
	time.Sleep(50 * time.Millisecond)
	if n := len(f.requests()); n != 1 {
		t.Fatalf("request sent %d times", n)
	}
}

func TestANullErrorIsNotARefusal(t *testing.T) {
	f := newFakeVacuum(t)
	f.nullError = true
	if out, err := ping(f.client("127.0.0.1")); err != nil || out != "pong" {
		t.Fatal(out, err)
	}
}
