package main

import (
	"encoding/json"
	"log"
	"os"
	"path/filepath"
	"sync"
	"time"
)

// UsageReport is the estimate of Tuya calls made in one calendar month (UTC).
type UsageReport struct {
	Month string `json:"month"`
	Calls int    `json:"calls"`
	Quota int    `json:"quota"`
}

// Usage counts Tuya calls and keeps the count across restarts.
type Usage struct {
	mu    sync.Mutex
	path  string
	quota int
	now   func() time.Time
	month string
	calls int
}

func NewUsage(path string, quota int, now func() time.Time) *Usage {
	u := &Usage{path: path, quota: quota, now: now}
	var saved UsageReport
	if readJSON(path, &saved) {
		u.month, u.calls = saved.Month, saved.Calls
	}
	return u
}

func (u *Usage) roll() {
	if month := u.now().UTC().Format("2006-01"); month != u.month {
		u.month, u.calls = month, 0
	}
}

func (u *Usage) Add() {
	u.mu.Lock()
	defer u.mu.Unlock()
	u.roll()
	u.calls++
	writeJSON(u.path, UsageReport{u.month, u.calls, u.quota})
}

func (u *Usage) Report() UsageReport {
	u.mu.Lock()
	defer u.mu.Unlock()
	u.roll()
	return UsageReport{u.month, u.calls, u.quota}
}

func readJSON(path string, into any) bool {
	data, err := os.ReadFile(path)
	return err == nil && json.Unmarshal(data, into) == nil
}

// writeJSON replaces the file atomically. A failure is logged: it must not stop plug control.
func writeJSON(path string, v any) {
	data, err := json.Marshal(v)
	if err == nil {
		err = os.MkdirAll(filepath.Dir(path), 0o700)
	}
	if err == nil {
		err = os.WriteFile(path+".tmp", data, 0o600)
	}
	if err == nil {
		err = os.Rename(path+".tmp", path)
	}
	if err != nil {
		log.Printf("could not save %s: %v", path, err)
	}
}
