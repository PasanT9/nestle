// Command nestle-backend holds the Tuya credentials and serves the Nestle tablet app.
package main

import (
	"errors"
	"log"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"time"
)

func main() {
	if err := run(); err != nil {
		log.Fatal(err)
	}
}

// listenAddr keeps the server private to this machine unless it is told otherwise.
// It speaks plain HTTP, so anyone who can reach it can watch the access token go by.
func listenAddr(configured string) string {
	if configured == "" {
		return "127.0.0.1:8080"
	}
	return configured
}

func run() error {
	env := func(name, fallback string) string {
		if v := os.Getenv(name); v != "" {
			return v
		}
		return fallback
	}
	for _, name := range []string{"TUYA_ACCESS_ID", "TUYA_ACCESS_SECRET", "TUYA_APP_UID", "TUYA_BASE_URL", "NESTLE_TOKEN"} {
		if os.Getenv(name) == "" {
			return errors.New(name + " is not set; see README.md")
		}
	}
	token := os.Getenv("NESTLE_TOKEN")
	if len(token) < 24 {
		return errors.New("NESTLE_TOKEN is too short; generate one with: openssl rand -hex 32")
	}
	quota, err := strconv.Atoi(env("TUYA_MONTHLY_QUOTA", "26000"))
	if err != nil || quota <= 0 {
		return errors.New("TUYA_MONTHLY_QUOTA must be a positive number")
	}
	vacuum, err := vacuumFromEnv(os.Getenv("VACUUM_ID"), os.Getenv("VACUUM_TOKEN"), os.Getenv("VACUUM_IP"))
	if err != nil {
		return err
	}
	dir := env("DATA_DIR", "data")
	usage := NewUsage(filepath.Join(dir, "usage.json"), quota, time.Now)
	client := NewTuyaClient(os.Getenv("TUYA_BASE_URL"), os.Getenv("TUYA_ACCESS_ID"), os.Getenv("TUYA_ACCESS_SECRET"), usage)
	service := NewService(client, os.Getenv("TUYA_APP_UID"), filepath.Join(dir, "specs.json"))

	server := &http.Server{
		Addr:              listenAddr(os.Getenv("LISTEN_ADDR")),
		Handler:           NewServer(service, usage, vacuum, token),
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       10 * time.Second,
		WriteTimeout:      90 * time.Second, // "all on" with retries takes a while
		IdleTimeout:       time.Minute,
	}
	// TAILSCALE also lets devices on your Tailscale network in, and still nobody else.
	self, err := tailscaleAddr(os.Getenv("TAILSCALE"))
	if err != nil {
		return err
	}
	if self.IsValid() {
		server.Addr = allInterfaces(server.Addr)
	}
	listener, err := net.Listen("tcp", server.Addr)
	if err != nil {
		return err
	}
	if self.IsValid() {
		listener = tailnetListener{listener, self}
	}
	log.Printf("listening on %s", server.Addr)
	if cert := os.Getenv("TLS_CERT"); cert != "" {
		return server.ServeTLS(listener, cert, os.Getenv("TLS_KEY"))
	}
	return server.Serve(listener)
}
