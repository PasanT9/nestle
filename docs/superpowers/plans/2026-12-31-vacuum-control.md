# Vacuum Control Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.
> Steps use checkbox (`- [ ]`) syntax.

**Goal:** A Vacuum card in Utilities that opens a screen with battery, status, Start, Pause and Dock.

**Architecture:** The Go backend speaks miIO over the LAN in its own files, separate from Tuya. The app reaches it
through two new `DeviceController` methods.

**Tech Stack:** Go standard library; Kotlin, Compose, Material 3.

**Spec:** `docs/superpowers/specs/2026-12-31-vacuum-control-design.md`

## Global Constraints

- No new dependencies. The token stays in the backend: never in the app, repository, logs or error messages.
- Vacuum traffic uses no Tuya quota and never takes `Service.mu`.
- `VACUUM_ID`, `VACUUM_TOKEN` (32 hex) and `VACUUM_IP` are optional; without ID and token there is no vacuum.
- No commits unless asked. No Start, Pause or Dock on the real vacuum without permission.

## Review Focus

1. A reply to an action is lost: show an error and re-read; never send the action again (Task 2).
2. A late reply to an earlier request arrives: ignore it by `id` (Task 1).
3. The vacuum gets a new IP: rediscover without a restart (Task 1).
4. Wrong or stale token: "unreachable" with a message naming the token, no crash (Task 1).
5. A poll started before a command returns after it: it must not overwrite the command's result (Task 5).

---

### Task 1: miIO client

**Files:** Create `backend/miio.go`, `backend/miio_test.go`.

**Interfaces:** Produces
- `NewMiio(id uint32, token []byte, hint string) *Miio`; unexported fields `port` (54321), `broadcast`
  (`255.255.255.255`), `timeout` (2s) that tests override.
- `(*Miio) Call(ctx context.Context, method string, params any, result any) error`, safe for concurrent use
  (own mutex).
- `errVacuumUnreachable`, `errVacuumToken`.

**Protocol:** hello is `21310020` followed by 28 bytes of `ff`. Packet is a 32-byte header (`2131`, uint16 length,
uint32 0, uint32 device ID, uint32 stamp, 16-byte checksum) plus ciphertext, big-endian. Key = MD5(token),
IV = MD5(key+token), AES-128-CBC, PKCS7. Plaintext is JSON plus one `\x00`. Checksum =
MD5(header[0:16] + token + ciphertext). Request stamp = hello reply's stamp + seconds since it.

- [ ] Write `TestPacketMatchesPythonMiio`: token `00112233445566778899aabbccddeeff`, ID 123456, stamp 1767225600,
  plaintext `{"id": 1, "method": "miIO.info", "params": []}` gives
  `21310050000000000001e2406955b90083035ccafe9e696718cbfa0e84d78f042a36b2b7afa85bd6a9f1ed82b485a3d6c2c13a12855c97fc9a0bd7be55469c61b5393611ac2c922588d969ad8c226bde`
- [ ] Write a `fakeVacuum` UDP server on loopback, and tests: `TestCallReturnsResult`,
  `TestFindsVacuumByBroadcastWhenAddressIsStale`, `TestIgnoresOtherDeviceID`, `TestIgnoresReplyWithOldRequestID`,
  `TestWrongTokenIsReported` (`errors.Is(err, errVacuumToken)`), `TestSilentVacuumIsUnreachable`,
  `TestLostReplyIsNotResent` (fake receives the request exactly once).
- [ ] Run `go test ./... -run 'Miio|Packet|Call|Vacuum|Ignores|Finds|Token|Lost'`; expect FAIL to compile.
- [ ] Implement. Address order: last good, then hint, then broadcast hello up to 3 times. Only the hello is
  retried. Request IDs start from the Unix time and increase.
- [ ] Run `go vet ./... && go test -race ./...`; expect PASS.

### Task 2: Vacuum API

**Files:** Create `backend/vacuum.go`, `backend/vacuum_test.go`. Modify `backend/server.go`, `backend/main.go`,
`backend/.env.example`, `backend/backend_test.go` and `backend/integration_server_test.go` (new argument).

**Interfaces:** Consumes Task 1. Produces
- `type VacuumStatus struct { Configured, Reachable bool; State string; Battery *int; Error string }`, JSON
  `configured`, `reachable`, `state`, `battery`, `error`.
- `(*Vacuum) Status(ctx) VacuumStatus`, `(*Vacuum) Do(ctx, action string) (VacuumStatus, error)`.
- `NewServer(svc *Service, usage *Usage, vac *Vacuum, token string)`; `vac` nil when not configured.
- `GET /v1/vacuum` is always 200. `POST /v1/vacuum` `{"action":...}`: 200, 400 bad action, 404 not configured,
  502 unreachable or refused.

**Values:** properties status `siid 2 piid 2`, battery `siid 3 piid 1`. Call `get_properties` with
`[{"did":"<id>","siid":..,"piid":..}]`; call `action` with `{"did":"<id>","siid":2,"aiid":..,"in":[]}`.
A non-zero `code` is a failure. Actions: start 1 (8 when paused), pause 7, dock 3.

| Status codes | `state` |
|---|---|
| 4, 16, 17 | `cleaning` |
| 5 | `paused` |
| 6, 19, 21, 24 | `returning` |
| 2, 3, 9 | `docked` |
| 1 | `idle` |
| 15 | `error` |
| anything else | `busy` |

- [ ] Tests: `TestVacuumStateNames` (every row above, plus 99 → `busy`), `TestStartResumesWhenPaused` (aiid 8),
  `TestActionsSendTheirIDs`, `TestUnknownActionIsRejected` (400, fake receives nothing),
  `TestNoVacuumConfigured` (GET `configured:false`; POST 404), `TestVacuumRoutesNeedTheToken`,
  `TestFailedActionIsSentOnce`.
- [ ] Run `go test ./...`; expect FAIL. Implement. `main.go`: build the vacuum only when ID and token are set;
  exit with a named-variable error (no value) if only one is set or either is malformed.
- [ ] Run `go vet ./... && go test -race ./...`; expect PASS.
- [ ] Add `VACUUM_ID=123456789` to `backend/.env`, run the backend, and `GET /v1/vacuum`. Expect a real battery
  value. This only reads.

### Task 3: Check discovery from the tablet

**Files:** none. Needs the tablet on USB and on the vacuum's Wi-Fi.

- [ ] Deploy with `backend/termux/deploy.sh`, then `backend/termux/send-env.sh` (read both first).
- [ ] With no `VACUUM_IP` set, read `GET /v1/vacuum` on the tablet. Expect `reachable:true`.
- [ ] If it fails, stop and report. The fallback to discuss is `VACUUM_IP` or a subnet broadcast.

If the tablet is not available, continue with Task 4 and keep this open.

### Task 4: App data layer

**Files:** Modify `data/Model.kt`, `data/DeviceController.kt`, `data/BackendController.kt`,
`data/DemoController.kt` (under `android/app/src/main/java/app/nestle/home/`);
test `BackendControllerTest.kt`, `CoreTest.kt`.

**Interfaces:** Produces
- `Vacuum(configured: Boolean, reachable: Boolean = false, state: String = "", battery: Int? = null, error: String? = null)`
- `enum class VacuumAction { Start, Pause, Dock }`, sent in lower case.
- `DeviceController.vacuum(): Vacuum`, `DeviceController.vacuumAction(action: VacuumAction): Vacuum`

- [ ] Tests: reading is retried like other reads; an action is sent once; a 404 from `GET /v1/vacuum` (older
  backend) gives `configured = false`; demo starts `docked` at 100, and Start, Pause, Dock give `cleaning`,
  `paused`, `docked`.
- [ ] Run `./gradlew :app:testDebugUnitTest`; expect FAIL. Implement, including `NotConfiguredController` and
  any test fakes. Run again; expect PASS.

### Task 5: View model

**Files:** Modify `ui/DashboardViewModel.kt`; test `DashboardViewModelTest.kt`.

**Interfaces:** Produces `UiState.vacuum: Vacuum?` (null when not configured), `UiState.vacuumBusy: Boolean`,
`refreshVacuum(): Job`, `vacuumCommand(action: VacuumAction)`.

- [ ] Tests: not configured → `vacuum == null`; a failed plug read still shows the vacuum; a failed vacuum read
  leaves plugs and `readFailed` alone and marks it unreachable; a command sets `vacuumBusy` and ignores a second
  tap; a failed command shows its message and re-reads; a read started before a command does not overwrite it.
- [ ] Run tests; expect FAIL. Implement: `refresh()` also starts `refreshVacuum()` as a separate job;
  `reconnect()` clears vacuum state. Run; expect PASS.

### Task 6: Card, screen and docs

**Files:** Create `ui/VacuumScreen.kt`, `res/drawable/ic_vacuum.xml`. Modify `ui/Components.kt` (`PlugGrid`),
`ui/DashboardScreen.kt`, `MainActivity.kt`, `README.md`, `docs/DECISIONS.md`, `docs/PROGRESS.md`.

**Interfaces:** Consumes Task 5. `VacuumScreen(state: UiState, onAction: (VacuumAction) -> Unit, onBack: () -> Unit, onDismissMessage: () -> Unit)`.

- [ ] Card after the plug cards, before Add plug: "Vacuum" and e.g. "100%, docked", or "Not reachable".
  Tapping only navigates. `Screen.Vacuum` backs to Utilities.
- [ ] Screen: battery, state name (`busy` shows "Busy"), `error` text when unreachable, three buttons at least
  64dp high. Disable all when unreachable or busy; Start when cleaning; Pause unless cleaning or returning;
  Dock when docked or returning.
- [ ] While the screen is visible and the app resumed, call `refreshVacuum()` every 5 seconds.
- [ ] Docs: settings and same-Wi-Fi limit in README; decision that LAN control is now requested.
- [ ] Run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` and
  `scripts/integration-test.sh`; expect all to pass.
- [ ] Check the card and screen in demo mode on the tablet (`installDebug`).
- [ ] Ask permission, then try Start, Pause, Start (resume) and Dock on the real vacuum. If Start differs from
  Mi Home's, try action 6 instead of 1, and update the spec.
