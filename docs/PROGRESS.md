# Progress

Updated 2026-12-31.

Done: app (demo and backend modes), Home, Utilities, Rooms and Add plug screens, Go backend, running the
backend in Termux on the tablet, QA and security pass, unit and integration tests, README, Apache 2.0 license.

QA pass (2026-12-31): added screen tests and vacuum integration tests; fixed a misleading room label during a
clean, unconfirmed settings being accepted, a vanished room staying selected, a false "no vacuum" message while
loading, and a stale Utilities card. Demo mode walked through on the tablet in a separate copy of the app.

Checked against the real Tuya API: listing plugs and reading their state.

Vacuum control (design and plan in `docs/superpowers/`): status, rooms, Start, Pause and Dock, built and tested.

Checked on the tablet (2026-12-31): discovery without `VACUUM_IP`, the Vacuum card and screen.
Fixed there: the Termux scripts never restarted a running backend (`pgrep -x` matched nothing).

Phone page (2027-01-01): built, tested in headless Chrome against a fake Tuya and fake vacuum, and deployed.
On the tablet: served over the Tailscale address, Wi-Fi connections dropped, plugs and vacuum readable.
The user reports the vacuum working (2027-01-01).

Not yet verified:
- Phone page away from home (iPhone on mobile data).
- Vacuum: checked live on 2026-12-31 (Storeroom only, fixed settings, Start, Pause, Dock). Not yet tried:
  resume, whole home, several rooms in order, and a full clean through the mopping pass.
- Switching a real plug.
- That the Utilities screen re-reads the vacuum every 30 seconds (no test covers it).
- Backend start after a tablet reboot, and survival overnight.
- Screen timeout expiry, the Wi-Fi indicator when disconnected, a 12-hour clock.

Next:
- Battery optimisation exemption for Termux.
- Live state updates (Tuya message service) are not implemented.
