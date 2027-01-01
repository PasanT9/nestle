package main

// The page for phones, and the rule for who may connect when it is reachable over Tailscale.

import (
	"embed"
	"errors"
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

func onTailscale(ip netip.Addr) bool {
	for _, p := range tailscale {
		if p.Contains(ip) {
			return true
		}
	}
	return false
}

// tailscaleAddr reads TAILSCALE: this device's own Tailscale address, or nothing to stay off.
func tailscaleAddr(setting string) (netip.Addr, error) {
	if setting == "" {
		return netip.Addr{}, nil
	}
	addr, err := netip.ParseAddr(setting)
	if err != nil || !onTailscale(addr) {
		return netip.Addr{}, errors.New("TAILSCALE must be this device's Tailscale address, such as 100.101.102.103")
	}
	return addr, nil
}

// tailnetListener hangs up on anything else before a byte is read. The near end must be our own
// Tailscale address, not merely one in its range, which mobile carriers use too. The far end must
// be on Tailscale, which shuts out Wi-Fi neighbours who aim at our address.
type tailnetListener struct {
	net.Listener
	self netip.Addr
}

func (l tailnetListener) allows(local, remote net.Addr) bool {
	near, far := ipOf(local), ipOf(remote)
	return (near.IsLoopback() || near == l.self) && (far.IsLoopback() || onTailscale(far))
}

// ipOf gives the zero address, which nothing allows, for anything that is not an IP and port.
func ipOf(a net.Addr) netip.Addr {
	addr, err := netip.ParseAddrPort(a.String())
	if err != nil {
		return netip.Addr{}
	}
	return addr.Addr().Unmap()
}

func (l tailnetListener) Accept() (net.Conn, error) {
	for {
		c, err := l.Listener.Accept()
		if err != nil || l.allows(c.LocalAddr(), c.RemoteAddr()) {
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
