# Vehicle Compatibility Matrix

What is actually confirmed, per model — not what the app merely attempts.
TVS clusters differ by year and variant under the same model name, so
"works on my 125" does not automatically transfer.

Legend: ✓ confirmed on hardware · ◐ implemented, not (yet) confirmed on
that model · — not decoded/offered · ? no data yet

| Model | BLE connect | Speed / odometer / fuel | Turn-by-turn cluster display | Caller ID / SMS | Find-my |
| :--- | :---: | :---: | :---: | :---: | :---: |
| Ntorq 125 Race | ✓ | ✓ | ✓ | ◐ | ◐ |
| Ntorq 150 SX (non-TFT) | ✓ | ✓ | ◐ | ? | ? |
| Ntorq 150 TFT (U577) | ◐ | ◐ | ◐ | ◐ | ◐ |
| Jupiter 110 / 125 | ◐ | ◐ | ◐ | ◐ | ◐ |
| Raider 125 / 180 | ◐ | ◐ | ◐ | ◐ | ◐ |
| Apache RTR 160 / 180 | ◐ raw only | — | — | — | — |
| iQube / U388 / U399 / unknown | ◐ raw only | — | — | — | — |

## Notes per model

- **Ntorq 125 Race** — the development vehicle. Telemetry layouts and the
  navigation frames (`0x5A 0x4E` control, `0x5B 0x4F` text) were observed
  on the wire and on the cluster. Caller ID/SMS packets are wired and the
  manual says the cluster supports them, but they have not been seen live
  yet. The 125 does not send `0x19`, so economy/range cards show `—`.
- **Ntorq 150 SX (non-TFT)** — community capture (issue #43): connects and
  streams telemetry; it sends `0x19` regularly but with the economy and
  range slots permanently zero, so those cards show `—` rather than `0`
  (fixed in v4.4.1). Navigation control/text frames were captured leaving
  the phone during a ride.
- **Ntorq 150 TFT** — same frame tables with the vendor XOR scramble;
  layouts captured from real frames in Dec 2026. The pictogram table on
  this cluster still needs hardware confirmation.
- **Jupiter 110 / 125** — driver transcribed from the Scoot simulator spec
  and dex-verified against TVS Connect. No live capture yet from this
  project; Jupiter navigation fixes shipped in v0.3.8/v0.3.9 are awaiting
  on-bike retest (see issue #3). Frame logs from owners are the fastest
  way to firm this row up.
- **Raider 125 / 180** — TVS's own configuration binds Raider to the Ntorq
  connection profile, so the app serves it with the Ntorq driver. Not yet
  separately tested on a Raider.
- **Apache / iQube / unknown** — no model-specific decode driver yet. The
  app connects and streams raw frames (that is how new vehicles get
  characterised); telemetry tiles stay `—`. Apache support needs a
  capture from a real bike — see
  [Contributing a New Vehicle](Contributing-a-New-Vehicle).

## Year matters

Clusters change under the same model name. When reporting, always give
the **model year** alongside the model — a 2018 Ntorq 125 Race Edition
and a newer one are not necessarily the same Bluetooth hardware, and
pairing behaviour has already differed between owners.
