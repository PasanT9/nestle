package main

import (
	"net"
	"net/http"
	"net/http/httptest"
	"net/netip"
	"strings"
	"testing"
)

func fetch(h http.Handler, path string) *httptest.ResponseRecorder {
	w := httptest.NewRecorder()
	h.ServeHTTP(w, httptest.NewRequest("GET", path, nil))
	return w
}

func TestThePhonePageNeedsNoTokenButTheAPIDoes(t *testing.T) {
	h := NewServer(nil, nil, nil, testToken)
	for path, kind := range map[string]string{"/": "text/html", "/app.js": "javascript", "/style.css": "text/css", "/icon.png": "image/png"} {
		w := fetch(h, path)
		if w.Code != 200 || !strings.Contains(w.Header().Get("Content-Type"), kind) {
			t.Fatal(path, w.Code, w.Header().Get("Content-Type"))
		}
		if !strings.Contains(w.Header().Get("Content-Security-Policy"), "default-src 'self'") {
			t.Fatal(path, "has no content security policy")
		}
	}
	for _, path := range []string{"/v1/devices", "/v1/vacuum", "/v1/nothing"} {
		if w := fetch(h, path); w.Code != 401 {
			t.Fatal(path, w.Code)
		}
	}
}

func TestOnlyThisMachineAndTailscaleMayConnect(t *testing.T) {
	addr := func(s string) net.Addr { return net.TCPAddrFromAddrPort(mustAddrPort(s)) }
	l := tailnetListener{self: netip.MustParseAddr("100.101.2.3")}
	for _, c := range []struct {
		local, remote string
		ok            bool
	}{
		{"127.0.0.1:8090", "127.0.0.1:5000", true},
		{"[::1]:8090", "[::1]:5000", true},
		{"100.101.2.3:8090", "100.90.1.1:5000", true},
		{"[::ffff:100.101.2.3]:8090", "[::ffff:100.90.1.1]:5000", true},
		{"192.168.1.10:8090", "192.168.1.20:5000", false},
		// A neighbour on the Wi-Fi who aims at the Tailscale address.
		{"100.101.2.3:8090", "192.168.1.20:5000", false},
		// Mobile carriers use the same range: their address for this machine is not ours.
		{"100.70.0.9:8090", "100.70.0.10:5000", false},
		{"203.0.113.5:8090", "203.0.113.9:5000", false},
	} {
		if got := l.allows(addr(c.local), addr(c.remote)); got != c.ok {
			t.Fatal(c.local, c.remote, got)
		}
	}
}

func TestTailscaleSettingMustBeThisDevicesTailscaleAddress(t *testing.T) {
	for _, good := range []string{"100.101.2.3", "fd7a:115c:a1e0::1"} {
		if addr, err := tailscaleAddr(good); err != nil || addr.String() != good {
			t.Fatal(good, addr, err)
		}
	}
	if addr, err := tailscaleAddr(""); err != nil || addr.IsValid() {
		t.Fatal("unset must leave it off:", addr, err)
	}
	for _, bad := range []string{"on", "192.168.1.10", "0.0.0.0", "100.101.2.3:8090"} {
		if _, err := tailscaleAddr(bad); err == nil {
			t.Fatal(bad, "was accepted")
		}
	}
}

func TestTailscaleModeListensOnEveryInterfaceOfTheSamePort(t *testing.T) {
	if got := allInterfaces("127.0.0.1:8090"); got != ":8090" {
		t.Fatal(got)
	}
}

func mustAddrPort(s string) netip.AddrPort { return netip.MustParseAddrPort(s) }
