# Troubleshooting

## The scan finds no scooter

- Ignition on and cluster awake? The cluster only advertises while awake.
- **Only SmartXonnect must be off.** The cluster advertises no service
  UUID, so a UUID-filtered scan finds nothing on real vehicles — the app
  finds it by name (`TVSBT…`) with the filter off.
- Bluetooth on, and Bluetooth + location permissions granted
  (**More → Permissions** shows the state)?
- Forget the device and scan again; pick the model explicitly (Ntorq 125
  default) — a wrong-model guess connects but decodes nothing.

## Pairing fails ("cannot pair")

- Confirm the cluster actually shows **BT Pair** before scanning:
  ignition on, hold **MODE** for about 5 seconds. Pair mode is a state
  on the scooter — the app's Pair button can only work while the
  cluster is in it. Disconnecting and reconnecting the battery also
  forces pair mode.
- Read the exact one-line reason on the Scan screen's pair card (for
  example "Disconnected while pairing…") and include it in any report —
  each reason points at a different fix.
- If Android Bluetooth settings shows a half-finished entry for the
  cluster, forget the device there and pair again.
- Then export the log (below) — it exists from first launch; the Log
  tab shows the records and file size.

## Connected, but no navigation on the cluster

- The app must have **Notification access** (system Settings; the app
  points you there from **More → Permissions**) and the maps app must be
  actively navigating. **More** shows whether the listener is actually
  receiving, not just whether the toggle is on.
- Mirroring must be on (Home → Mirror navigation, on by default).
- Check the **Log** tab: frames in = telemetry arriving; no frames = a
  link problem, not a display problem.
- For in-app navigation: GPS fix first, then Start. The maneuver banner
  warns when the GPS fix goes stale.

## Guidance freezes with the screen off

Grant **background location** when the map screen asks (Android 11+ sends
you to the app's Settings page for this — it cannot be granted from a
dialog). Some makers also battery-optimise aggressive background apps;
excluding TVSRide from battery optimisation helps on those devices.

## The cluster clock looks wrong

The app sends your **phone's** time to the cluster with every keepalive
(about every two seconds), date included. If the dash clock drifts or
shows the wrong hour:

- Check the phone's date/time is automatic and its time zone is right —
  the cluster follows the phone in 12-hour form with AM/PM.
- Reconnect once: the next keepalive re-syncs the cluster.

## Economy, range or top speed shows `—`

Some clusters never send those values — for example the 150 SX transmits
its economy frame with the economy and range slots permanently zero.
The app shows `—` there rather than inventing a `0`. If your cluster
shows economy figures in the official app but `—` here, attach an
exported log to the report.

## Home tiles show `—` instead of numbers

That is correct with no scooter connected: `—` means *no reading yet*.
A `0` would mean the UI invented data. Connect (ignition on) and the
tiles fill in.

## Exporting a log for a bug report

**Log → Export…** writes a redacted bundle (MAC addresses, navigation
text, caller details, rider name and coordinates stripped). Attach that
to the issue instead of a screenshot of the raw log.
