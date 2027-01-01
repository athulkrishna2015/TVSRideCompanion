# Changelog

Highlights only. Protocol evidence and open questions live in
`docs/PROTOCOL.md` (local-only), [docs/NAVIGATION.md](docs/NAVIGATION.md)
and [docs/CAPTURE.md](docs/CAPTURE.md).

Each section becomes the top of its GitHub Release, so from v4.1.1 on it has
this shape (`tools/release-notes.py` reads it, and the release fails without
the summary). The *Prepare release* workflow (`tools/prepare-release.py`)
drafts it from the commits; reword it in the release PR before merging. The
whole process is in [docs/RELEASING.md](docs/RELEASING.md):

```
## vX.Y.Z — YYYY-MM-DD (versionCode N)

One sentence that says what this release is about.

- highlight
- highlight

### Upgrade notes      (optional: permissions to grant, renamed assets, resets)

### Known issues       (optional: open items a rider would notice)
```

The release adds every commit since the previous release on its own.

## v4.6.3 — 2027-01-01 (versionCode 72)

A build fix so F-Droid can publish the developer-signed APK (reproducible builds).

- Fixed: **build:** AGP dependency metadata is no longer embedded in the APK signing block, which F-Droid's reproducible-build check rejects. No behavior changes.

## v4.6.2 — 2027-01-01 (versionCode 71)

A build fix so the official F-Droid build compiles.

- Fixed: **build:** signing configuration is now single-line, so F-Droid's signing-config removal no longer breaks the Gradle script. No behavior changes.

## v4.6.1 — 2027-01-01 (versionCode 70)

TVSRide is now GPL-3.0-or-later and prepared for official F-Droid publication.

- Changed: **licence:** relicensed from CC BY-NC 4.0 to GPL-3.0-or-later (earlier releases remain CC BY-NC 4.0; protocol prose in `docs/` reused from JupiterRideCompanion stays CC BY-NC 4.0 with attribution).
- Internal: F-Droid fastlane listing metadata and fdroiddata recipe draft added. No behavior changes.

## v4.6.0 — 2026-12-31 (versionCode 69)

Two new vehicles: TVS iQube and Ronin 225 (U368), plus APK previews now show the launcher logo.

- New: TVS iQube support — battery %, range, ignition, clock/caller/message/music cards and turn-by-turn navigation
- New: TVS Ronin 225 (U368) read-only telemetry — gear, fuel, engine/intake temp, battery voltage, Trip A/B and range
- New: scanner recognises TVSiQUBE and numeric-serial cluster names
- Fixed: Legacy launcher icons so APK file previews match the installed logo
- Internal: 2 changes (ci, docs); the release notes list them all.

## v4.5.1 — 2026-12-30 (versionCode 68)

APK shrinks from 18.2 MiB to 2.3 MiB with per-CPU builds, plus Stop & exit from the notification.

- New: Stop & exit action on the ride notification
- Changed: release APK is now R8-shrunk (18.22 MiB -> 2.27 MiB universal) with per-CPU downloads (arm64-v8a, armeabi-v7a, x86_64, x86 at 2.22 MiB each); universal works on every phone
- Internal: 3 changes (build, refactor); the release notes list them all.

## v4.5.0 — 2026-12-28 (versionCode 67)

Material You redesign with Ntorq colourways and Deep Black, Ntorq 150 SX records, and the #41 pairing fix.

- New: **ui:** Take colours from the wallpaper (Material You)
- New: **ui:** Add shared Material components
- New: **ui:** Restyle Home, Overview and More
- New: **ui:** Restyle Scan, Log, Intro and the map controls
- New: **ui:** Use the Figtree font
- New: **ui:** Redraw the launcher icon and make it themeable
- New: **theme:** M3 Expressive modes (Auto/Light/Dark/Deep Black) with 34 Ntorq colourways plus an opt-in Wallpaper palette
- New: **records:** Ntorq 150 SX top speed, 0-60 runs, ride breakdown and full-tank mileage
- Fixed: **ble:** Defer MTU request until after service discovery (#41 pairing)
- Fixed: **ble:** Refresh GATT cache and log services on incomplete discovery (#41)
- Fixed: **ui:** Adjust colours and map buttons after a check on a phone
- Fixed: **ui:** Keep the map buttons clear of the turn card
- Internal: 11 changes (chore, ci, docs, other); the release notes list them all.

## v4.4.2 — 2026-12-27 (versionCode 66)

Recognise TVSLE advertised names as likely clusters, plus 7 more changes.

- Fixed: **scan:** Recognise TVSLE advertised names as likely clusters
- Internal: 7 changes (ci, docs, other, test); the release notes list them all.

## v4.4.1 — 2026-12-24 (versionCode 65)

Carried zero economy/top-speed bytes are not readings.

- Fixed: **session:** Carried zero economy/top-speed bytes are not readings

## v4.4.0 — 2026-12-24 (versionCode 64)

One-screen first-run intro before the permission prompts, plus 7 more changes.

- New: **ui:** One-screen first-run intro before the permission prompts
- Fixed: **ui:** Pass flattened component name to notification listener settings
- Fixed: **session:** Fold Jupiter ECONOMY_STATUS into tripStatus
- Fixed: **nav:** Street names alone never resolve a maneuver pictogram
- Internal: 4 changes (ci, test); the release notes list them all.

## v4.3.0 — 2026-12-23 (versionCode 63)

Manual map rotation, multiple stops, OSM editor links; Ko-fi support card, plus 14 more changes.

- New: **nav:** Manual map rotation, multiple stops, OSM editor links; Ko-fi support card
- New: **support:** Bundle UPI, Bitcoin and Ethereum-on-Base QR codes
- New: **support:** Wire GitHub Sponsors into repo and app
- New: **nav:** North/heading toggle and independent map dark mode
- Fixed: **transport:** Parent link jobs to the link, fail CCCD retries, guard switch and wake lock
- Fixed: **detekt:** Extract connection switch and single-exit readAndClear
- Fixed: **test:** Rebase nav fixtures to latitude 11, longitude 0
- Fixed: **detekt:** Constant OSM URLs, single-exit arrivals, drop legIndexAt
- Fixed: **nav:** Drop always-true condition in stop arrival check
- Fixed: **detekt:** Simplify stop-arrival condition via takeIf
- Fixed: **support:** Fill the dialog width with the QR codes
- Internal: 4 changes (chore, docs, other, test); the release notes list them all.

## v4.2.0 — 2026-12-20 (versionCode 62)

Rider-configurable cadences with restore defaults, plus 24 more changes.

- New: **settings:** Rider-configurable cadences with restore defaults
- New: **settings:** Free-form cadence values instead of preset chips
- New: **nav:** Open external map links in-app; fuzzy place search
- New: **nav:** Trampoline deep-link activity and parser hardening
- Fixed: **transport:** Keep cluster clock alive for the whole ride
- Fixed: **detekt:** Justify keepalive/keyboard suppressions
- Fixed: **log:** A throwing sink can no longer break the caller
- Fixed: **detekt:** Throw via error() in sink test
- Fixed: **test:** Count writer calls, not recorded successes
- Fixed: **nav:** Double street scrolling speed with a 750 ms tick
- Fixed: **ui:** Shorten 80 ms chip label so it does not wrap
- Fixed: **ui:** Wrap cadence chips with FlowRow
- Fixed: **ui:** Opt in to experimental layout API for FlowRow
- Fixed: **detekt:** Named clamp bounds and preset-aligned labels
- Fixed: **test:** Tall screenshot canvas 5000dp for the longer More list
- Fixed: **detekt:** Single-return parsing stages and extracted effects
- Fixed: **nav:** Strict google TLD match and decode place labels
- Fixed: **nav:** Review fixes - MessagingStyle, bridge state confinement, log mask, Nominatim pacing
- Fixed: **transport:** Review fixes - retry counter, async contact lookup, genuine write timeout
- Fixed: **nav:** Second review round - maps-subdomain roots, com-cc hosts, forged-extra validation
- Fixed: **test:** Wrap over-length URL line after fixture scrub
- Fixed: **test:** Align expected labels/coords with scrubbed fixtures
- Internal: 3 changes (chore, docs); the release notes list them all.

## v4.1.10 — 2026-12-17 (versionCode 61)

Improves navigation mirroring and reconnect reliability, tightens location access handling, and matches official caller-ID frames.

- Fixed: **nav:** Arrows+distance phrase under 1km, scrolling street, auto-resume and location permissions
- Fixed: **nav:** Adopt consolidated maneuver short-code table; detekt cleanups
- Fixed: **nav:** Table-driven title direction overrides; MainActivity function count
- Fixed: **test:** Fix expected Jupiter frame width, SVC street window, departure guard, timestamp
- Fixed: **transport:** Match official caller ID frames
- Fixed: **transport:** Simplify caller repeat loop
- Internal: 4 test-only changes; the release notes list them all.

## v4.1.9 — 2026-12-17 (versionCode 60)

Total remaining from trip-metrics; never inherit stale HUD total, plus 6 more changes.

- Fixed: **nav:** Total remaining from trip-metrics; never inherit stale HUD total
- Fixed: **nav:** Inline remaining extraction for detekt TooManyFunctions
- Fixed: **nav:** Arrow classifier thirds logic; blank end frames; roundabout exits
- Fixed: **nav:** Detekt-clean roundabout exits and classifier angle
- Fixed: **nav:** Flatten roundabout exit block for detekt nesting
- Internal: 2 changes (docs); the release notes list them all.

## v4.1.8 — 2026-12-17 (versionCode 59)

Missed calls finally count on the cluster, and in-app navigation
stays live screen-off, resumes after reconnects, and searches as
you type.

- Fixed: **missed calls:** counted from missed-call notifications
  into keepalive byte 10, where the cluster firmware renders
  "N MISSED CALLS" like the official app; the count resets at trip
  end. Missed calls no longer post a caller alert.
- Fixed: **in-app navigation:** search suggestions populate live as
  you type (600 ms debounce, stale hits dropped, spinner shown).
- Fixed: **in-app navigation:** the maneuver banner shows the full
  instruction with a large arrow and countdown plus a GPS-freshness
  line, for a safe glance while riding.
- Fixed: **navigation (all providers):** screen-off Maps repost
  gaps no longer blank the route (stale watchdog 60 s → 3 min), and
  leaving the nav screen no longer stops guidance — a reconnect
  resumes the live step by itself.
- Fixed: **in-app navigation:** dead-reckoning falls back to the
  cluster's own speed when GPS delivery freezes, and a parked rider
  never accumulates off-route reroute time.

## v4.1.7 — 2026-12-16 (versionCode 58)

Aligns the navigation wire format with the official app's captured
frames, ending the page-flip fight on the Ntorq text line.

- Fixed: **nav:** the Ntorq now sends `rows = 1` with the single `0x4F`
  text line, like the official app (249 primary frames, zero secondary
  in capture), instead of `rows = 2` with a `0x50` line the Race
  firmware does not render. Phrase and street name alternate on the one
  line.
- Fixed: **nav:** control frame byte 14 is set while a real distance is
  sent, matching the official app byte for byte.

## v4.1.6 — 2026-12-16 (versionCode 57)

Navigation on the cluster now reads like the official app — a live
countdown phrase on the one free-text line — and the in-app countdown no
longer freezes when GPS delivery pauses screen-off.

- Fixed: **nav:** the text line carries the official-style phrase
  (`IN 200M LFT` → `IN 50M LFT` → `LFT NOW`, `STAY 8K` on long legs)
  rebuilt from the live distance every tick, instead of a clipped
  rolling maneuver. The full 12-character line is used: line 1 is
  firmware-rendered distance (settled by live console capture).
- Fixed: **nav:** long place names scroll on their own slots while the
  turn is far instead of being cut off behind arrows and ETA suffixes;
  the street line is now the place name only.
- Fixed: **in-app navigation:** when GPS fixes stop (screen off / OEM
  background freeze), progress dead-reckons along the route at the last
  known speed so the countdown keeps moving, and snaps back on the next
  real fix. Location also listens on the network provider now.
- Fixed: **nav:** the control frame carries the total remaining
  distance when the provider knows it, like the official app.

## v4.1.5 — 2026-12-15 (versionCode 56)

Alert and greeting frames are no longer silently lost, repeat calls stop
vanishing from the log, and a message arriving during a call is delivered
when the call ends (field-reported on a live Ntorq 125, 2026-12-15).

- Fixed: **log:** repeated identical outbound frames (a repeat call to the
  same number masks to identical bytes) are dumped again after the pacing
  interval instead of vanishing from the evidence log forever; inbound
  and outbound pacing gates are now keyed separately.
- Fixed: **transport:** call/message/greeting/music frames are written
  with brief retries and logged only after the write lands — a dropped
  frame no longer reads as "mirrored". The rider-name greeting is awaited
  before the reconnect alert replay and retried through the connect
  setup window.
- Fixed: **session:** a message posted during a call is held and shown
  when the call clears instead of being dropped; the same caller posted
  by telephony and then by the dialer notification is sent once.
- Fixed: **nav:** removing a call/message notification re-arms its dedup
  key immediately, so a redial or new chat message reusing the same key
  inside the cooldown is not swallowed.
- Fixed: **transport:** the telephony caller-ID watcher is re-checked on
  every service start, so a permission granted while the service runs
  takes effect without a restart.

## v4.1.4 — 2026-12-15 (versionCode 55)

Navigation text scrolls again on long street names (field-reported).

- The rolling-window keys collapse the changing numbers providers embed
  in reposts (countdown distances, ETA clocks) instead of resetting
  the scroll every tick. Calls/messages were unaffected — their
  sender strings are constant per alert.

## v4.1.3 — 2026-12-15 (versionCode 54)

Fixes a crash on reconnect after screen lock (field-reported).

- Fixed `ForegroundServiceDidNotStartInTimeException` crash when
  reconnecting after screen lock: every service start now answers with
  `startForeground()` (with the connectedDevice fallback), and the
  find-my replay on connection-state changes is sent only once per
  link instead of on every observation.

## v4.1.2 — 2026-12-15 (versionCode 53)

Engine temperature now reads correctly on SM4-layout clusters, and releases can be prepared in two clicks.

- Fixed: **protocol:** Engine temperature uses vendor -40 encoding on SM4 layouts
- Internal: 4 changes (ci, docs, test); the release notes list them all.

### Known issues

- The cluster's **Reject** button answers a ringing call when the app can't
  end calls itself: the call-control permission (`ANSWER_PHONE_CALLS`) was
  declined, the phone runs Android 8.x, or ending the call fails. In those
  cases the app can only press the headset button.
- Thermal and low-fuel alerts clear only when the cluster reconnects.
- The Ntorq 125 fuel gauge scale is still unconfirmed: it needs a capture with
  fuel in the tank.

## v4.1.1 — 2026-12-15 (versionCode 52)

A build and release update: no change to the app itself since v4.1.0, but
releases are now named, checksummed and verifiable. Also fixes engine
temperature decoding (raw-as-degrees bug).

- The APK is now `TVSRide-v<version>.apk` (it was `app-debug.apk`).
  Development builds from CI add the commit, `TVSRide-v4.1.1-a1b2c3d.apk`,
  so they can't be mistaken for a release.
- Every release carries `SHA256SUMS` and a GitHub build-provenance
  attestation. It is published only if its signing certificate is the
  project key, so it always installs over the previous release.
- Release notes list every change since the previous release, including
  commits that did not come through a pull request.
- CI: screenshot tests get a 2 GB heap. A screenshot mismatch on the tall
  More screen used to crash with OutOfMemoryError (the failed v4.1.1 attempt
  earlier today) instead of showing the difference. Each run now shows a test
  summary.

### Upgrade notes

- The download is named `TVSRide-v4.1.1.apk`, not `app-debug.apk`. It is the
  same app (`dev.tvsopen`) signed with the same key, so it installs over
  v4.1.0 and keeps your settings and logs.

### Known issues

- If the call-control permission (`ANSWER_PHONE_CALLS`) is declined, the
  cluster's **Reject** button answers the call: without the permission the app
  can only press the headset button.
- Thermal and low-fuel alerts clear only when the cluster reconnects.
- The Ntorq 125 fuel gauge scale is still unconfirmed: it needs a capture with
  fuel in the tank.

## v4.1.0 — 2026-12-15 (versionCode 51)

- **Ntorq 150 TFT** is now a supported model: its cluster scrambles
  frames (XOR 0xEA), handled by a transport codec so drivers and logs
  still see plain frames. TFT telemetry, navigation (including
  cluster clear at route end), music title/artist/time frames,
  WhatsApp/Facebook/Instagram **counts**, caller frames, and the
  cluster accept/reject buttons (`ANSWER_PHONE_CALLS`, with the
  headset-hook fallback when declined) are supported. Every other
  model builds identical bytes to before.
- Night-mode flips no longer end in-app navigation (`uiMode`/`density`
  config changes handled).
- Transport hardening from the code-quality series: BLE writes the
  stack reports busy are retried, writes are held until subscribed,
  caller ID comes from the phone-state broadcast (a message no longer
  replaces a call), group-summary notifications are no longer mirrored
  as messages, and link state lives in a dedicated LinkController.
- Structure: protocol cleanup with byte-identical pin tests,
  MapNavViewModel, thinner MainActivity with AppViewModel and
  observable prefs, MoreScreen split into sections with externalised
  strings, and Roborazzi screenshot tests for every screen
  (light/dark) in CI.

## v4.0.3 — 2026-12-14 (versionCode 50)

- Dark-mode switch no longer ends in-app navigation: `uiMode` (and
  `density`) added to MainActivity's handled config changes. Without
  `uiMode`, a night-mode flip recreated the activity, wiping the
  navigation session held in Compose state (route, destination,
  banner) — reproduced on API 37 with activity relaunch logs and no
  touch input (Discussion #8).

## v4.0.2 — 2026-12-14 (versionCode 49)

- Privacy: the Home “Last Parked” card no longer shows the raw parked
  latitude/longitude on the main screen. It shows a neutral subtitle
  instead (the ago/away info and tap-to-open behaviour are unchanged).

## v4.0.1 — 2026-12-14 (versionCode 48)

- Boot/presence/sticky-started processes now register protocol drivers:
  `Nucleus.init()` ran only in the activity, so a process started by the
  boot receiver, companion presence or sticky restart resolved every
  model to the generic driver — connected, but decoding nothing.
  `RideService.onCreate` now registers too (idempotent).
- Voice guidance no longer writes the spoken instruction (street
  names) to the log, and exported logs redact announce lines left by
  older builds.

## v4.0.0 — 2026-12-14 (versionCode 47)

Major release: in-app navigation graduates, and the 0.3.x hardening
series ships as one stable line.

- **In-app navigation (OpenStreetMap)**: keyless tiles, Nominatim
  search with recent destinations, OSRM routing with alternatives,
  spoken turn guidance at real distances, automatic rerouting, and
  screen-off guidance. The map is full-bleed with floating overlays
  (search pill, maneuver banner, Start/Stop, remaining/ETA pill,
  zoom/recenter rail); Follow, Steps and route-alternatives live in a
  Menu. Everything mirrors to the cluster over the same HUD as
  provider-notification navigation — no Google account, no API key,
  no TVS contact.
- **Google Maps mirroring** end-to-end including screen-off, with the
  pictogram/readout fixes from the 0.3.x line.
- **Reliability**: GATT writes time out instead of wedging the link
  forever; boot resume falls back correctly when the location
  foreground-service type is refused from the background; sticky
  restart and companion-presence auto-connect actually reconnect
  (manifest feature declaration added); declining a caller-ID
  permission now turns the switch off instead of leaving it
  apparently on.
- **Guidance correctness**: follow mode cancels only on a genuine
  pan, voice guidance announces actual distances, progress tracking
  is hinted to the rider's along-route position, and the engine
  ticks on time so a stationary off-route rider still reroutes.

## v0.3.27 — 2026-12-13 (versionCode 46)

- Extra-apps picker: suggestions no longer re-offer packages that are
  already in “Added” (Maps appeared in both lists with a no-op Add
  button). The suggestion pool refreshes on add/remove.

## v0.3.26 — 2026-12-13 (versionCode 45)

- Presence auto-connect can now actually associate: the manifest was
  missing `android.software.companion_device_setup`, so every
  `CompanionDeviceManager.associate()` call was refused while the More
  switch happily read On. Declared (not required) alongside the existing
  companion permissions/service.
- Extra-apps picker: manually added package names are now validated
  against the installed-apps list. A typo previously persisted forever
  as a dead entry in “Added” (verified on device with a bogus package);
  duplicates and this app’s own package are rejected too, with an inline
  error.

## v0.3.25 — 2026-12-13 (versionCode 44)

- Boot resume fixed: starting the ride service from the boot receiver
  failed on Android 14+ because the `location` foreground-service type is
  refused from the background without background-location eligibility —
  the service stopped itself (blaming Bluetooth in the log) and never
  connected. Startup now falls back to a `connectedDevice`-only
  foreground entry and widens to the location type once the app is
  foregrounded again.

## v0.3.24 — 2026-12-13 (versionCode 43)

- Scan: Back with a device row expanded (the model picker) now collapses
  the row instead of closing the whole scan screen and stopping the scan.
  A second Back closes Scan as before.

## v0.3.23 — 2026-12-13 (versionCode 42)

- More → Alerts: declining a caller-ID permission (phone state, contacts
  or call log) now actually turns "Phone & app calls" off. The switch and
  its preference previously stayed On after a denial — at first run and
  via the toggle's re-ask alike — claiming caller display was active with
  no permission behind it. The preference reverts on denial and the
  switch re-reads it on resume; toggling on again re-asks only what is
  still missing.

## v0.3.22 — 2026-12-13 (versionCode 41)

- In-app navigation: the guidance engine now also ticks once a second
  while navigating, not only on new GPS fixes. A rider stopped off-route
  (or a provider repeating an identical fix) previously never triggered
  the reroute timer, because an unchanged position does not relaunch the
  effect that evaluates it.

## v0.3.21 — 2026-12-13 (versionCode 40)

- In-app navigation: the map is now full-bleed with floating overlays
  instead of stacked panels that squeezed it to a strip (in landscape the
  map was ~100 px tall). Search lives behind a pill, Follow/Steps/
  route-alternatives/Stop moved into a Menu (Steps open as a dialog),
  Start/Stop sits bottom-left, remaining/ETA bottom-center, and zoom/
  recenter on the right rail.
- Follow mode can no longer switch itself off: the map's initial
  programmatic centring sometimes fires its scroll event >500 ms late,
  which looked exactly like a user pan. Follow now cancels only on a
  genuine single-finger pan past touch slop (pinch/taps never cancel it),
  and the map returns to north-up when follow is off instead of staying
  at the last heading.
- Voice guidance announces the actual distance to the turn; starting a
  navigation already 100 m from the turn no longer says "350 meters".
- Progress tracking is biased to the rider's last along-route position, so
  loop/parallel geometry cannot snap progress across the route; the
  keyboard search key now submits a search; a missing GPS fix says so
  instead of leaving Start silently disabled; a reroute finishing after
  Stop no longer resurrects the route.

## v0.3.20 — 2026-12-13 (versionCode 39)

- BLE transport: a GATT write that the stack never answers no longer wedges
  the write lock forever (it silently killed keepalive, navigation frames
  and rider-name updates on 2026-12-13). Writes now time out after 3 s, the
  link is closed, and the existing reconnect backoff takes over.

## v0.3.19 — 2026-12-13 (versionCode 38)

- In-app navigation: rotating the device no longer loses the navigation
  session (the activity now handles orientation config changes instead of
  recreating), and follow mode no longer cancels itself on the map's
  initial centering.

## v0.3.18 — 2026-12-13 (versionCode 37)

- In-app navigation: follow mode no longer cancels itself — programmatic
  centering is timestamp-guarded so only a genuine user pan turns follow
  off. Dropped pins are no longer recorded as recent destinations.

## v0.3.17 — 2026-12-13 (versionCode 36)

- In-app navigation: fix the follow-cancel listener signatures
  (`MapListener.onScroll(ScrollEvent)`) so the build passes and panning
  the map reliably turns follow off.

## v0.3.16 — 2026-12-13 (versionCode 35)

- In-app navigation: the destination search block collapses while
  navigating (map gets the space), and the follow camera no longer fights
  the rider — it only drives while navigating, panning the map turns
  follow off, and the recenter button brings it back. The map can finally
  be explored freely.

## v0.3.15 — 2026-12-13 (versionCode 34)

- In-app navigation: pinch-to-zoom now works (osmdroid's multitouch
  controller is off by default and must be enabled explicitly), and the
  map view receives proper resume/pause lifecycle forwarding.

## v0.3.14 — 2026-12-13 (versionCode 33)

- In-app navigation: clip the heading-rotated map to its layout bounds so
  it no longer draws over the maneuver banner and controls.

## v0.3.13 — 2026-12-13 (versionCode 32)

- In-app navigation map tiles: standard OpenStreetMap tiles in both themes.
  The CARTO dark basemap now requires an API key (tiles come back
  watermarked), so the app chrome follows the theme while the map stays
  keyless.

## v0.3.12 — 2026-12-13 (versionCode 31)

- In-app navigation is now full-featured: large next-turn banner with arrow
  and distance, remaining-distance/ETA/speed bar, spoken turn guidance
  (on-device TTS at 350/150/60 m), route alternatives to choose from,
  automatic rerouting when well off-route, follow-me camera with
  heading-up rotation, zoom/recenter controls, tap-the-map destination drop,
  multi-result place search with recent destinations, a turn-by-turn steps
  list, and theme-aware map tiles (dark CARTO basemap in dark mode).

## v0.3.11 — 2026-12-13 (versionCode 30)

- In-app navigation now keeps updating with the screen off: the ride
  service enters foreground with the `location` type (only when a location
  permission is granted), so GPS delivery continues in the background
  instead of freezing the HUD at its last instruction. Verified on a
  tablet against the cluster simulator with a mock-GPS ride, screen off.

## v0.3.10 — 2026-12-13 (versionCode 29)

- In-app navigation (keyless): new **In-app navigation (OSM)** screen with an
  OpenStreetMap view, Nominatim place search and OSRM routing — its own
  maneuver engine publishes into the same HUD/session pipeline as provider
  notifications, so turn-by-turn reaches the cluster with no other maps app
  involved. Network access (`INTERNET`) is used only by this feature, against
  fixed OSM/OSRM/Nominatim hosts; CI continues to assert the exact merged
  permission set.
- Verified end-to-end on a tablet against the laptop cluster simulator with
  a mock-GPS ride: Google Maps navigation (including with the screen off)
  and in-app navigation both mirror distance, ETA and pictogram updates.

## v0.3.9 — 2026-12-11 (versionCode 28)

Full-codebase review release. Highlights:

- Navigation: roundabout ordinal exits resolve correctly ("second exit at
  the roundabout" is exit 2, not 1; Spanish `segunda`/`tercera salida`
  likewise); destination/exit/fork phrases beat generic left/right; unknown
  pictograms fall back to straight, not left. The TVS provider's trip-metrics
  string is no longer mistaken for a street (line 2 stays clean and its
  rolling window no longer resets every repost). Clock-only ETAs with a
  trailing "ETA" word and 24-hour clocks parse. The Google Maps arrow
  classifier now handles dark (non-white) arrows and 3px shafts, and the
  icon is only rendered when text resolution found no pictogram. The bridge
  caches the Jupiter pictogram-by-name frame only after a successful write
  and advances rolling windows only on successful sends.
- Protocol: inbound frames must have the fixed 20-byte shape, terminator and
  (for layouts) an accepted start byte — short/bad frames no longer refresh
  telemetry freshness. Keepalive bytes follow the per-model layouts
  (Jupiter byte 5 = 0, network code at byte 11, unknown ambient no longer
  claims a fabricated 25 °C). UTF-8 truncation no longer mangles astral
  characters. Frame-table fixes (calibration reserved field, Wi-Fi password
  field overlap, SM3 end byte). Dead builders/catalogues removed; the
  superseded zero-clock keepalive is renamed `mobileDataLegacyNoClock`.
  Capability flags made truthful (Ntorq caller/text on, calibration/Wi-Fi
  off, find-my off for the 125 Race).
- Transport/session/log: `START_STICKY` restarts now actually resume the
  last connection (null intent was a no-op). GATT connects time out after
  15 s instead of hanging forever; async service-discovery failures retry
  and then fail the link loudly instead of sitting "connected" with no
  write path. The reconnect loop can no longer wedge on a stuck CONNECTING
  state. Bridge keepalive/navigation stop on disconnect; an alert that
  arrived while disconnected is replayed on reconnect. HUD/scanner state
  updates are atomic; scanner merges preserve device identity signals and
  a failed scan no longer leaves a timeout armed for the next scan.
  "WARMED UP" can fire again after a connect reset, and a ride retained
  across process death keeps its distance. Log exports now mask caller,
  navigation and media text frames (not just rider name/SMS), and Clear
  truncates the log files so the next export matches the screen.
- UI/build: Home cards are now derived from driver capabilities (models
  with the generic driver are no longer offered navigation/find-my they
  cannot perform). The phantom `INTERNET` permission and unused osmdroid
  dependency are removed, along with every embedded-maps claim that
  described code which never shipped; CI now asserts the exact merged
  permission set. First-run asks for location on Android 12+ too (Last
  Parked was dead there), caller-ID permissions can be re-asked from More,
  permanently-denied Bluetooth shows a path to system settings, and
  rotation no longer loses the scan screen or the pending permission
  operation. Find-My persists and re-syncs on connect; companion
  association can be retried after transient failure or an explicit
  toggle. Release notes are generated from this changelog, and the bump
  script refuses a release with no changelog section or a duplicate tag.
- Tools: `decode-snoop` tags frames by ATT opcode/value offset (and its
  fixture now builds real ATT Write Commands), `jupiter-bench` decodes
  keepalive time and calibration from the correct bytes, and
  `ntorq-bridge` now ticks its physics decay with ignition off.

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
  `ws://127.0.0.1:8766` (`TVSBT000000`, no service UUID) — an app-level aid,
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
