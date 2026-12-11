# Changelog

Highlights only. Protocol evidence and open questions live in
[docs/PROTOCOL.md](docs/PROTOCOL.md), [docs/NAVIGATION.md](docs/NAVIGATION.md)
and [docs/CAPTURE.md](docs/CAPTURE.md).

## v0.3.8 — 2026-12-09 (versionCode 27)

- Back now closes Scan, returns to Home from any tab, and on Home asks before
  leaving: `Stop & exit` (same as More's `Exit app`) or `Keep running`. Back
  again dismisses the dialog, so repeated Back presses cannot stop the service.
- Navigation (Jupiter 110/125): send the pictogram-by-name frame (`0x5B 0x50`)
  the Jupiter driver already built but the bridge never sent, use the full
  17-character rows instead of the Ntorq 10/12 widths, and treat a
  `navigation` channel id as a live route for the stale-step watchdog (Maps
  often leaves the notification category null), so text no longer vanishes
  after ~60 s of quiet. Unverified on Jupiter hardware.


## v0.3.7 — 2026-12-02 (versionCode 26)

- Navigation: read Google Maps' turn arrow from the navigation notification's
  large icon (`Notification.getLargeIcon()`) and map it to a cluster pictogram,
  so Maps now produces real turn-by-turn instead of only "GO" + street. Text
  keyword resolution still wins when a provider supplies an instruction.
- The arrow grid is logged on change for calibration; JVM tests pin right/left/
  straight classification. This is verified against Google Maps' own icon,
  not against hardware.

## v0.3.6 — 2026-12-02 (versionCode 25)

- Navigation: fixed a regression in v0.3.5 where clearing `activeNavPackage`
  on notification removal weakened the stale-step watchdog. Google Maps
  cancels and reposts its nav notification ~9–13 s apart; removal no longer
  blinds the watchdog, the pending-clear re-checks liveness, and
  `activeNavPackage` is cleared only on a real clear.

## v0.3.5 — 2026-12-01 (versionCode 24)

- Navigation: after a BLE reconnect, the live navigation notification is
  replayed. Turns posted while the link was down were previously discarded and
  never recovered when the maps app went quiet — regardless of whether that app
  was in the foreground or the screen was locked.

## v0.3.4 — 2026-12-01 (versionCode 23)

- Navigation: the 60 s stale-step watchdog no longer blanks the cluster when
  Maps stops reposting because the rider opened the camera or another app. A
  quiet route keeps its last turn while the ongoing navigation notification is
  still present; a listener that is temporarily unbound also no longer clears.
  The policy is covered by JVM tests.
- Home: a **Start navigation** button under Mirror navigation opens a picker of
  installed maps apps (including rider-added ones, with an "Other apps…"
  chooser). Our app stays connected and keeps mirroring while the chosen app is
  in the foreground.

## v0.3.1–v0.3.3 — 2026-11-28/29 (versionCodes 20–22)

- v0.3.1: log-follow re-anchoring when the level filter changes; telemetry
  and log collection scoped to small composables.
- v0.3.2: permission and reconnect edge-case fixes.
- v0.3.3: scanner timeout preserved across filter changes (stale scan
  results pruned on stop; a changed filter no longer cancels the new
  scan's timeout); first-launch defaults test aligned to the Ntorq 125
  default model.

## v0.3.0 — 2026-11-28 (versionCode 19)

[Release](https://github.com/athulkrishna2015/TVSRideCompanion/releases/tag/v0.3.0).
First release carrying the v0.2.x work below.

- Navigation: any maps app via notification listener; extra maps, message and
  call apps selectable in More. Two-line cluster layout — maneuver on the
  10-character line 1, place/ETA rolling on the 12-character line 2.
- Spanish instructions parsed from notification content (not a UI locale
  switch); roundabout exits 1–7 and street-name road-word abbreviations.
- Alerts: notification-repost dedup, 60 s stale-nav watchdog, and a More-tab
  notification-access state that reflects the real listener bind.
- Telemetry/UI: low-fuel and engine warm-up/hot labels computed phone-side from
  telemetry (never sent to the cluster), model-aware Home cards configurable in
  More, `Exit app` stops the background service and companion observation,
  `Keep screen on` is foreground-scoped.
- Log/export: `Export…` uses the system Create Document picker (SAF); the
  app-scoped `adb pull` route still works. Log and JSON exports are redacted
  (MAC, nav text, call/message details, rider name, coordinates).
- Development: `tools/ntorq-bridge.py` is a local Ntorq bridge on
  `ws://127.0.0.1:8766` (`TVSBT800450`, no service UUID) — an app-level aid,
  not hardware verification. Outbound nav byte order remains UNVERIFIED.
- No TVS account/server; `INTERNET` is only for fixed-host map tiles, search and
  routing.

## v0.2.x — earlier releases (v0.2.0 … v0.2.15)

- v0.2.15: SAF log export, alert dedup / stale-nav watchdog / progress
  distance, low-fuel and engine warm-up/hot labels, listener bind state,
  tolerance of all-zero connect frames, documented outbound byte-order gap.
- v0.2.14: Spanish/content-driven navigation and roundabout rules, place-name
  fitting and rolling, route replay, ride-flow fixes, explicit `Exit app` action.
- v0.2.13: exported-log privacy fixes, media command constants, telemetry
  formatting fixes.
- v0.2.0–v0.2.12: protocol/simulator work and per-model drivers; see
  `git log v0.2.0..v0.2.12` for the individual changes.
