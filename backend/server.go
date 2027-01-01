package main

import (
	"crypto/subtle"
	"encoding/json"
	"errors"
	"net/http"
	"strings"
)

// NewServer is the API the apps use, where every /v1/ route needs the shared token, and the phone page.
func NewServer(svc *Service, usage *Usage, vac *Vacuum, token string) http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /v1/devices", func(w http.ResponseWriter, r *http.Request) {
		snapshot, err := svc.Devices(r.Context(), r.URL.Query().Get("refresh") == "true")
		respond(w, snapshot, err)
	})
	mux.HandleFunc("POST /v1/devices/{id}/power", func(w http.ResponseWriter, r *http.Request) {
		if on, ok := powerBody(w, r); ok {
			device, err := svc.SetPower(r.Context(), r.PathValue("id"), on)
			respond(w, device, err)
		}
	})
	mux.HandleFunc("POST /v1/power", func(w http.ResponseWriter, r *http.Request) {
		if on, ok := powerBody(w, r); ok {
			results, err := svc.SetAll(r.Context(), on)
			respond(w, map[string]any{"results": results}, err)
		}
	})
	mux.HandleFunc("GET /v1/usage", func(w http.ResponseWriter, r *http.Request) {
		respond(w, usage.Report(), nil)
	})
	mux.HandleFunc("GET /v1/diagnostics", func(w http.ResponseWriter, r *http.Request) {
		ok, message, last := svc.Health(r.Context())
		respond(w, map[string]any{"ok": ok, "message": message, "lastSuccessAt": last}, nil)
	})

	mux.HandleFunc("GET /v1/vacuum", func(w http.ResponseWriter, r *http.Request) {
		if vac == nil {
			respond(w, VacuumStatus{}, nil)
			return
		}
		respond(w, vac.Status(r.Context()), nil)
	})
	mux.HandleFunc("POST /v1/vacuum", func(w http.ResponseWriter, r *http.Request) {
		var body struct {
			Action string
			Rooms  []int
		}
		json.NewDecoder(http.MaxBytesReader(w, r.Body, 1024)).Decode(&body)
		switch {
		case body.Action != "start" && body.Action != "pause" && body.Action != "dock":
			respond(w, nil, errBadAction)
		case vac == nil:
			respond(w, nil, errNoVacuum)
		default:
			status, err := vac.Do(r.Context(), body.Action, body.Rooms)
			respond(w, status, err)
		}
	})

	want := []byte("Bearer " + token)
	page := webPage()
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if !strings.HasPrefix(r.URL.Path, "/v1/") {
			page.ServeHTTP(w, r)
			return
		}
		if subtle.ConstantTimeCompare([]byte(r.Header.Get("Authorization")), want) != 1 {
			reply(w, http.StatusUnauthorized, map[string]string{"error": "The access token was not accepted."})
			return
		}
		mux.ServeHTTP(w, r)
	})
}

func powerBody(w http.ResponseWriter, r *http.Request) (on, ok bool) {
	var body struct{ On *bool }
	if json.NewDecoder(http.MaxBytesReader(w, r.Body, 1024)).Decode(&body) != nil || body.On == nil {
		reply(w, http.StatusBadRequest, map[string]string{"error": `The request needs "on": true or false.`})
		return false, false
	}
	return *body.On, true
}

func respond(w http.ResponseWriter, v any, err error) {
	switch {
	case errors.Is(err, errBadAction), errors.Is(err, errBadRoom):
		reply(w, http.StatusBadRequest, map[string]string{"error": err.Error()})
	case errors.Is(err, errNoSuchPlug), errors.Is(err, errNoVacuum):
		reply(w, http.StatusNotFound, map[string]string{"error": err.Error()})
	case errors.Is(err, errOffline):
		reply(w, http.StatusConflict, map[string]string{"error": err.Error()})
	case err != nil:
		reply(w, http.StatusBadGateway, map[string]string{"error": err.Error()})
	default:
		reply(w, http.StatusOK, v)
	}
}

func reply(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	json.NewEncoder(w).Encode(v)
}
