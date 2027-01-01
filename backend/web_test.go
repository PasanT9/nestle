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
	for _, c := range []struct {
		local, remote string
		ok            bool
	}{
		{"127.0.0.1:8090", "127.0.0.1:5000", true},
		{"[::1]:8090", "[::1]:5000", true},
		{"100.101.2.3:8090", "100.90.1.1:5000", true},
		{"[fd7a:115c:a1e0::1]:8090", "[fd7a:115c:a1e0::2]:5000", true},
		{"[::ffff:100.101.2.3]:8090", "[::ffff:100.90.1.1]:5000", true},
		{"192.168.1.10:8090", "192.168.1.20:5000", false},
		// A neighbour on the Wi-Fi who aims at the Tailscale address.
		{"100.101.2.3:8090", "192.168.1.20:5000", false},
		// A provider's shared address on the Wi-Fi side, reached from the ordinary network.
		{"192.168.1.10:8090", "100.90.1.1:5000", false},
		{"203.0.113.5:8090", "203.0.113.9:5000", false},
	} {
		if got := trusted(addr(c.local)) && trusted(addr(c.remote)); got != c.ok {
			t.Fatal(c.local, c.remote, got)
		}
	}
}

func TestTailscaleModeListensOnEveryInterfaceOfTheSamePort(t *testing.T) {
	if got := allInterfaces("127.0.0.1:8090"); got != ":8090" {
		t.Fatal(got)
	}
}

func mustAddrPort(s string) netip.AddrPort { return netip.MustParseAddrPort(s) }
