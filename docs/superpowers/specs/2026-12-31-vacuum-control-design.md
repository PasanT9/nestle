# Vacuum control: design

2026-12-31. Approved.

## Intent

Control the Xiaomi Robot Vacuum S40 Pro (`xiaomi.vacuum.ov71gl`) from Nestle, beside the plugs.

**Goals:** show battery and status; Start, Pause and Dock.
**Not in this version:** zones, maps, adjustable suction or mop settings, schedules, more than one vacuum. Room
selection was added later; see the end of this document.
**Must not:** break plug control when the vacuum is unreachable, put the token in the app, repository or logs,
or use Tuya quota.

## Approaches

1. **Go backend speaks to the vacuum on the LAN (chosen).** No new service or dependency. We maintain the protocol.
2. Home Assistant in between. Richer features, but another service that must always run.
3. Xiaomi cloud (unofficial). Needs the account login on the tablet and can break at any time.

## Constraints

- The backend (Termux on the tablet) must be on the vacuum's Wi-Fi. Away from it, only the vacuum stops working.
- Go standard library only.
- Starlink's router offers no IP reservation, so the address has to be discovered.

## Backend

- New `vacuum.go`, separate from `Service` and with its own lock, so slow Tuya calls never block it.
- Settings: `VACUUM_ID` and `VACUUM_TOKEN`; `VACUUM_IP` optional hint. All optional: without them there is no vacuum.
- Protocol: miIO over UDP 54321 (AES-128-CBC, MD5), matching `miio/protocol.py` in python-miio 0.5.12.
  Replies with a bad checksum are dropped.
- Finding it: try the last known address; else broadcast the hello to `255.255.255.255`, retry up to 3 times and
  match the device ID. The hello carries no token.
- API, behind the existing access token:
  - `GET /v1/vacuum`: configured, reachable, state, battery.
  - `POST /v1/vacuum` with `{"action": "start" | "pause" | "dock"}`; nothing else is accepted.
- Properties: status `2.2`, battery `3.1`.
- Actions: start `2.6` or `2.1`, continue `2.8`, pause `2.7`, dock `2.3`. Start sends continue when paused.
- State shown: Cleaning, Paused, Returning, Docked (charging or charged), Idle, Busy (dock work, mapping,
  updating), Error. Unknown codes show as Busy.

## App

- A **Vacuum** card in the Utilities grid, after the plugs, showing battery and state. Tapping it opens the
  vacuum's control screen; the card itself switches nothing. Back returns to Utilities. Hidden when not configured.
- The vacuum is not a `Device`: it stays out of All on/off, the watt summary and rooms.
- `DeviceController` gains read and action calls for it. Demo mode gets a fake vacuum.
- Refresh every 5 seconds while the control screen is visible; in Utilities, with the normal poll.

```
Utilities:  [ Water Pump ] [ Water Heater ] [ Starlink ] [ Vacuum       ] [ Add plug ]
                                                         [ 100%, docked ]

Vacuum:     < Vacuum
                           100%
                          Docked
               [ Start ]  [ Pause ]  [ Dock ]
```

## Testing

- Go: a fake UDP vacuum covering discovery, a changed address, bad checksums, timeouts and each action.
- App: ViewModel tests for hidden, unreachable and each action.
- Real vacuum: reading is safe. Start, Pause and Dock move it, so ask first.

## Unverified

- Broadcast discovery from Termux on the tablet. Check early; the feature is not done without it.
- Which start action matches the Mi Home button (`2.6` or `2.1`), and that `2.3` docks it.

## Docs

`DECISIONS.md` (LAN control now requested; same-Wi-Fi requirement), `README.md`, `.env.example`.

## Added 2026-12-31, at the user's request

- Room selection: rooms come from property `2.16`; action `2.16` takes their IDs as text in input `15`
  (`"7,3"`). No selection cleans the whole home. The selection clears after Start.
- Before every new clean set `2.4`=4 (vacuum then mop), `2.9`=3 (strong), `2.10`=3 (water level 3) and
  `2.74`=3 (careful route, taken to be the requested "deep clean"). Resuming changes nothing.
- The card and screen reuse the plug cards' style.
