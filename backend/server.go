package main

import (
	"crypto/subtle"
	"encoding/json"
	"errors"
	"net/http"
)

// NewServer is the API the tablet app uses. Every route needs the shared app token.
func NewServer(svc *Service, usage *Usage, token string) http.Handler {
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

	want := []byte("Bearer " + token)
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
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
	case errors.Is(err, errNoSuchPlug):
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
