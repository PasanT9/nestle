package main

// The page for phones, and the rule for who may connect when it is reachable over Tailscale.

import (
	"embed"
	"io/fs"
	"net"
	"net/http"
	"net/netip"
)

//go:embed web
var webFiles embed.FS

// webPage serves the phone page. It holds no secrets: it asks for the token and uses the API.
func webPage() http.Handler {
	files, err := fs.Sub(webFiles, "web")
	if err != nil {
		panic(err) // the directory is embedded at build time
	}
	server := http.FileServerFS(files)
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		h := w.Header()
		h.Set("Content-Security-Policy", "default-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
		h.Set("Referrer-Policy", "no-referrer")
		h.Set("X-Content-Type-Options", "nosniff")
		h.Set("Cache-Control", "no-cache")
		server.ServeHTTP(w, r)
	})
}

// Tailscale gives every device an address from these ranges.
var tailscale = []netip.Prefix{netip.MustParsePrefix("100.64.0.0/10"), netip.MustParsePrefix("fd7a:115c:a1e0::/48")}

// trusted reports whether an address is this machine or on the Tailscale network.
func trusted(a net.Addr) bool {
	addr, err := netip.ParseAddrPort(a.String())
	if err != nil {
		return false
	}
	ip := addr.Addr().Unmap()
	for _, p := range tailscale {
		if p.Contains(ip) {
			return true
		}
	}
	return ip.IsLoopback()
}

// tailnetListener hangs up on anything else before a byte is read. Both ends must be trusted:
// that shuts out Wi-Fi neighbours even when they aim at the Tailscale address.
type tailnetListener struct{ net.Listener }

func (l tailnetListener) Accept() (net.Conn, error) {
	for {
		c, err := l.Listener.Accept()
		if err != nil || (trusted(c.LocalAddr()) && trusted(c.RemoteAddr())) {
			return c, err
		}
		c.Close()
	}
}

// allInterfaces keeps the port and drops the host, since the Tailscale address comes and goes.
func allInterfaces(addr string) string {
	_, port, err := net.SplitHostPort(addr)
	if err != nil {
		return addr
	}
	return ":" + port
}
