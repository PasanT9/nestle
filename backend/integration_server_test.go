package main

import (
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
	"time"
)

// TestIntegrationServer runs the real backend against the fake Tuya until it is killed,
// for scripts/integration-test.sh. It is skipped in a normal test run.
func TestIntegrationServer(t *testing.T) {
	addr := os.Getenv("NESTLE_IT_ADDR")
	if addr == "" {
		t.Skip("NESTLE_IT_ADDR is not set")
	}
	fake := &fakeTuya{t: t, on: map[string]bool{}, fail: map[string][]string{}}
	tuya := httptest.NewServer(fake)
	defer tuya.Close()
	dir := t.TempDir()
	usage := NewUsage(filepath.Join(dir, "usage.json"), 26000, time.Now)
	client := NewTuyaClient(tuya.URL, testID, testSecret, usage)
	vacuum := NewVacuum(newFakeVacuum(t).client(""))
	api := NewServer(NewService(client, "uid1", filepath.Join(dir, "specs.json")), usage, vacuum, testToken)
	t.Fatal(http.ListenAndServe(addr, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		// Lets the test make Tuya refuse the next switch command.
		if r.URL.Path == "/it/fail-next-command" {
			fake.mu.Lock()
			fake.fail["/v1.0/devices/p1/commands"] = []string{"2008"}
			fake.mu.Unlock()
			return
		}
		api.ServeHTTP(w, r)
	})))
}
