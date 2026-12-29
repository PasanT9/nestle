# Progress

Updated 2026-12-29.

Done: app (demo and backend modes), Home, Utilities, Rooms and Add plug screens, Go backend, running the
backend in Termux on the tablet, QA and security pass, unit and integration tests, README, Apache 2.0 license.

Checked against the real Tuya API: listing plugs and reading their state.

Not yet verified:
- Switching a real plug.
- Backend start after a tablet reboot, and survival overnight.
- Screen timeout expiry, the Wi-Fi indicator when disconnected, a 12-hour clock.

Next:
- Battery optimisation exemption for Termux.
- Live state updates (Tuya message service) are not implemented.
