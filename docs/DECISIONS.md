# Decisions

Recorded 2026-12-29.

- **Two parts:** `android/` and `backend/` (Go standard library only). The secret, signing and quota count live
  in the backend; the app holds only a shared access token.
- **`DeviceController`** is the single seam between UI logic and transport, with demo and backend
  implementations. Local LAN control would be a third. Requested 2026-12-29.
- **Demo mode is the default**, so the APK works with no backend.
- **Device list:** `GET /v1.0/users/{uid}/devices` with the linked account's UID. It is documented and returns
  online and switch state for all plugs in one call. `/v1.0/iot-01/associated-users/devices` was not found in
  the official docs.
- **No message service; one slow poll.** The app reads on resume, after commands, on request and every 15
  minutes while on screen (an always-on tablet would otherwise go stale). The backend caches for 30 seconds. Pulsar would add a dependency and uses its own quota.
- **Commands are retried by the backend only.** They set an absolute state, and an app-level retry could arrive
  after a newer tap.
- **HTTP on the LAN is allowed** for private addresses only (`BackendUrl`), because Android's network security
  config cannot express address ranges.
- **In-app screen timeout** (keep-screen-on flag), which needs no system settings permission.
- **Wi-Fi indicator shows connection only**, not the network name, which would need location permission.
- **Versions:** AGP 9.5.3, Gradle 9.9.4, Kotlin 2.4.21, Compose BOM 2026.12.00, compileSdk 37.2,
  targetSdk 36, minSdk 29.

Tuya references: [signing](https://developer.tuya.com/en/docs/iot/new-singnature?id=Kbw0q34cs2e5g),
[device control](https://developer.tuya.com/en/docs/cloud/device-control?id=K95zu01ksols7),
[pricing](https://developer.tuya.com/en/docs/iot/membership-service?id=K9m8k45jwvg9j).

## 2026-12-29: run the backend on the tablet (Termux)

Free, no computer needed, works on any network with internet, and listens on loopback only.
Cost: the Tuya secret is stored on the tablet, and Android may stop Termux in the background.
Rejected: AWS EC2 (not free for long, exposes heater control to the internet).

## 2026-12-29: listen on 127.0.0.1 unless configured

The backend speaks plain HTTP, so reaching it from the network is now an explicit `LISTEN_ADDR` choice.

## 2026-12-31: control the vacuum over the local network

LAN control was requested for the Xiaomi S40 Pro, which has no official public cloud API. The Go backend speaks
miIO itself (standard library only). The vacuum is found by device ID because the Starlink router offers no IP
reservation. Cost: the backend must be on the vacuum's Wi-Fi. Rejected: Home Assistant (another service to
keep running), Xiaomi's unofficial cloud (needs the account login).

## 2026-12-31: one fixed way to clean

Requested: the tablet only chooses rooms. Every new clean is vacuum then mop, strong suction, water level 3 and
the careful route, overriding what was last set in the Xiaomi app. Cost: changing this needs a code change.

## 2027-01-01: phone access is a web page served by the tablet, over Tailscale

Requested: use Nestle from an iPhone, starting with the backend on the tablet. A web page needs no app store,
Apple signing or hosting. `TAILSCALE=<the tablet's Tailscale address>` listens on all interfaces, because that
address is not there until the VPN is up, and closes any connection not made to it from a Tailscale address (or
over loopback). Accepting the whole range was rejected: mobile carriers use it too.
Rejected: a native app (Xcode, signing that expires), a cloud server (cannot reach the vacuum, puts the heater
on the public internet).
