# Contributing a New Vehicle

Only the Ntorq 125 family is confirmed on real hardware today (see the
[Vehicle Compatibility Matrix](Vehicle-Compatibility-Matrix)). Every
other row moves from "implemented" to "confirmed" the same way: a real
bike, a real capture, and an exported log. This page collects what the
first hardware pass taught us, and exactly what to send us for a new
model.

## What hardware taught us (Ntorq 125 field lessons)

A Bluetooth connection to a real Ntorq 125 corrected more assumptions
than it confirmed:

- **The cluster advertises no service UUID.** A scan filtered on the
  documented UUID finds nothing. It has to be found by name (`TVSBT…`).
- **No bonding and no `9B F2` challenge on the development 125** — the
  handshake is implemented and unused on that vehicle. (Other years,
  e.g. a 2018 Race Edition in issue #41, may still need the cluster's
  BT pair mode first; year matters.)
- **The transcribed frame table is partly wrong.** `0x16` arrives nearly
  as often as the speedometer and is not in the vendor-derived table;
  `0x19` is listed and never arrives on the 125 — while the 150 SX
  sends `0x19` constantly, with its economy slots permanently zero
  (issue #43). Frame tables are per-cluster facts, not per-model-name
  facts.
- **Multi-byte fields are big-endian**, not little-endian as first
  transcribed — the odometer read ~279,000 km on a bike ridden ~16,600 km.
- **Navigation mirroring had never sent a frame** in an early build:
  the bridge was handed a null instruction while the phone UI looked
  correct end to end. Lesson generalised: **verify on the wire (the
  Log tab), not on the phone screen.**

Still unconfirmed on the development bike: caller ID/SMS end to end,
wrap/scroll behaviour of text longer than the 12-character line 2, and
how the cluster renders the 17-byte rider-name payload (its packet ID
`0x5B 0x52` is settled, verified three ways).

## Capture a frame log for a new model

1. Note your **model and year** (clusters change under the same name),
   phone model, Android version, and app version (More screen).
2. Pair/connect as usual, then do a short ride — or ignition on,
   stationary, with a couple of minutes of frames.
3. **Log tab → Export…** and attach `tvsride.log` to your issue.
   Exports are redacted (MAC, street names, caller details, rider
   name, coordinates), so they are safe to share.
4. Include the **exact advertised name** from the Scan screen and, if
   pairing fails, the exact one-line reason on the pair card.
5. Cluster photos help — but redact the registration plate, address
   and anything personal first. Never commit unredacted captures.

## HCI snoop (optional, deeper)

If you can enable it (Developer options → *Enable Bluetooth HCI snoop
log*) and pull a bugreport (`adb bugreport`), the snoop file inside
shows the raw ATT traffic including a second app's session. Treat the
in-app log as primary evidence: on some phones the snoop produces an
empty file despite the toggle being on (OS permissions on the Bluetooth
stack), while the in-app log always works.

## No scooter handy?

The cluster simulator exercises scan/connect/decode paths without
hardware — see [Simulators](SIMULATOR). A simulator pass proves the
phone side only; it does not verify cluster rendering.
