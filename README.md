# TVSRide

A third-party companion app for **TVS SmartXonnect** vehicles — Ntorq, Jupiter,
Apache, Raider, iQube. Speaks the instrument cluster's Bluetooth LE protocol
directly and mirrors turn-by-turn navigation from **whatever maps app you
already use**, with **no TVS account, no TVS servers, and no telemetry upload**.

[![Latest release](https://img.shields.io/github/v/release/athulkrishna2015/TVSRideCompanion)](https://github.com/athulkrishna2015/TVSRideCompanion/releases/latest)
[![CI](https://github.com/athulkrishna2015/TVSRideCompanion/actions/workflows/android.yml/badge.svg)](https://github.com/athulkrishna2015/TVSRideCompanion/actions/workflows/android.yml)
![Android 8.0+ (API 26+)](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84)
[![Licence: GPL-3.0](https://img.shields.io/badge/Licence-GPL--3.0-blue.svg)](LICENSE)

```
Google Maps / MapMyIndia / Organic Maps / Waze
        │  (notification, read-only)
        ▼
  NotificationListenerService  ──►  pictogram + text  ──►  BLE  ──►  cluster
```

Network access (`INTERNET`) is used by in-app navigation — OpenStreetMap
tiles, Nominatim search and OSRM routing against fixed public hosts, with no
account or API key — and, only when you open **More → Support TVSRide**, for
Ko-fi's support widget from ko-fi.com. It never contacts TVS or uploads data,
and contact/call-log data stays on the device.

---

## Status

Current release: **v4.6.3** (versionCode 72, 2027-01-01) — on the
[Releases page](https://github.com/athulkrishna2015/TVSRideCompanion/releases/latest);
how releases are made is in [docs/RELEASING.md](docs/RELEASING.md).

| Area | State |
| :--- | :--- |
| Ntorq + Raider inbound | 8 frame layouts, **confirmed against a real cluster** |
| GATT / transport | **working on hardware** — GATT up in ~0.4 s, MTU 65, 20-byte frames |
| Discovery + connect | **connected to the rider's own Ntorq 125**; reconnects after a drop |
| AES-CTR handshake | built, and **the cluster never sends a challenge** — unused on this vehicle |
| Navigation HUD packets | **observed on the wire** — `0x5A 0x4E` and `0x5B 0x4F` reaching the cluster |
| Caller ID / SMS | packets wired; cluster supports it per the manual; **not yet seen live** |
| Text sanitiser | fixed on hardware — punctuation no longer becomes `X` |
| Cluster alpha-numeric rows | asymmetric: 10-char firmware line 1, 12-char app text line 2 (confirmed on hardware) |
| UI | adapted Material 3, light/dark/auto, **running on device** |
| Tests | 860+ JVM test methods (protocol, nav, transport, UI), run in CI |
| APK analysis | complete for the protocol packages |

The handshake, GATT and navigation layouts are cross-checked against **two**
independent applications. Where they agree, a fact is solid; where they differ,
both are documented rather than silently merged.

### Screenshots

Rendered disconnected by the screenshot tests (1080×2400). A genuinely new
user sees the intro first; the screens behind it are the state after the
prompts. No location, no street names, no device
identifiers: the cluster MAC is redacted wherever the UI shows it. The More
shot shows the Appearance section with the Light, Dark and Deep Black modes
and the Ntorq colourway picker.

<p align="center">
  <img src="docs/screenshots/intro.png" width="240" alt="First-run intro" />
  <img src="docs/screenshots/home.png" width="240" alt="Home" />
  <img src="docs/screenshots/overview.png" width="240" alt="Overview, disconnected" />
  <img src="docs/screenshots/more.png" width="240" alt="More — Appearance and Ntorq themes" />
</p>

More and Scan captures live in the screenshot-test baselines
(`app/src/test/screenshots/`); the crops above are the four screens a
new rider meets first.

Overview is the interesting one when disconnected: every tile reads `—` and the
fuel gauge says **No usable reading**. Neither is a placeholder. A tile showing
`0` with no scooter connected would mean the UI was inventing data.

Home shows **Mirror navigation** already on, with nothing to switch. It is the
app's reason to exist, and the bridge does nothing until a maps app posts a
navigation notification — so enabling it costs nothing and asking twice is a
worse default. The toggle is still there for anyone who wants the cluster left
alone.

The Log tab is the project's evidence base: every frame in and out is hex-dumped
with a timestamp. **Export…** opens the system *Create Document* picker (SAF), so
the rider chooses where the redacted bundle goes. In the shot above the log is
12 lines for a full launch and two connect attempts. An earlier build logged a
dropped write every two seconds for as long as the link was down, which was 28%
of every log file — the same failure hiding in the evidence as in the display.

**Exports are redacted.** MAC addresses, navigation text, caller/message details,
rider name and parked coordinates are stripped before writing the bundle, so a
shared log or JSON export is not a route and a contact list. The on-device log
keeps the full detail for debugging; only exports are cleaned. The app-scoped
route still works for a phone you cannot root:

```bash
tools/capture-session.sh                 # restart, capture, pull the session log
adb exec-out run-as dev.tvsopen cat files/logs/tvsride.log > session.log
```

### Navigation sources and testing

Any maps app that posts a conventional turn-by-turn notification works.
**More → Extra maps apps**, **Extra message apps** and **Extra call apps** let
you add providers by package name; only add apps you trust to post navigation,
call or message notifications. Call/message classification is structural
(telecom extras, `MessagingStyle`), not a hard-coded package list. A reposted
call/message notification is deduplicated by the Android notification key, and
a 3-minute watchdog clears the cluster HUD when no new navigation step arrives.
**Notification access: granted and receiving** in More reflects whether the
listener is actually bound, not just whether the Settings toggle is on. If the
system kills the listener, the app asks to be rebound so mirroring recovers
without a restart.

**Google Maps mirroring** relies on Google Maps posting its live turn-by-turn
notification. If turns do not appear on the cluster while Google Maps is open
in the foreground, put Google Maps in the **background** (switch to TVSRide or
the home screen) so Android displays the live notification. Turning the
**screen off** can also cause Google Maps to stop updating its notification —
or stop navigating altogether — which halts cluster updates; keep the screen
awake while mirroring Google Maps, or use TVSRide's in-app navigation for
screen-off riding.

The cluster's first line is firmware-rendered (distance-to-turn integer +
pictogram from the control frame); the app writes its text — the countdown
phrase inside 1 km of a turn, the rolling street name beyond it — on the
12-character second line. Spanish instructions
are recognised from the notification *content* (`gira a la izquierda`,
`Llegada: …`, `primera salida`) rather than from a UI locale switch. Roundabout
exits 1–7 map to the vendor's seven bearing pictograms, and road words are
abbreviated (`Road` → `Rd`, `Calle` → `Cll`) so street names fit; see
[docs/NAVIGATION.md](docs/NAVIGATION.md).

**More → TESTING → Keep screen on** is foreground-scoped: the screen stays awake
only while this app is in the foreground. It is off by default and is meant for
capture and debugging — it costs battery, so turn it off again afterwards.

## Download

<a href="https://f-droid.org/packages/dev.tvsopen/"><img src="https://f-droid.org/badge/get-it-on.png" alt="Get it on F-Droid" height="48"></a>
<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22dev.tvsopen%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fathulkrishna2015%2FTVSRideCompanion%22%2C%22author%22%3A%22athulkrishna2015%22%2C%22name%22%3A%22TVSRide%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Afalse%2C%5C%22fallbackToOlderReleases%5C%22%3Atrue%2C%5C%22filterReleaseTitlesByRegEx%5C%22%3A%5C%22%5C%22%2C%5C%22sortMethodChoice%5C%22%3A%5C%22date%5C%22%2C%5C%22versionExtractionRegEx%5C%22%3A%5C%22%5C%5C%5C%5Cd%2B%5C%5C%5C%5C.%5C%5C%5C%5Cd%2B%5C%5C%5C%5C.%5C%5C%5C%5Cd%2B%5C%22%2C%5C%22matchGroupToUse%5C%22%3A%5C%22%5C%22%2C%5C%22autoApkFilterByArch%5C%22%3Atrue%7D%22%7D"><img src="docs/assets/badge_obtainium.png" alt="Get TVSRide on Obtainium" height="48"></a>

Tap the badge on your phone to add TVSRide to [Obtainium](https://github.com/ImranR98/Obtainium): it tracks this
repository's GitHub releases, notifies you of new versions, and installs
updates for you (it picks the APK for your phone's CPU; the universal APK
is offered too). Or download manually:

- **Release:** download `TVSRide-v<version>.apk` from the [latest GitHub Release](https://github.com/athulkrishna2015/TVSRideCompanion/releases/latest) and install it (`adb install -r TVSRide-v<version>.apk`, or open it on the phone). Each release lists its changes, and carries `SHA256SUMS` and a build-provenance attestation (`gh attestation verify <apk> -R athulkrishna2015/TVSRideCompanion`).
- **Development build (every push/PR):** open the latest successful [*Build, test and release* run](https://github.com/athulkrishna2015/TVSRideCompanion/actions/workflows/android.yml) and download the **`apk`** artifact (`TVSRide-v<version>-<commit>.apk`). Releases and these builds are both debuggable on purpose, so `run-as` can pull the on-device log.

### Quick start (first ride)

1. Install the APK. First launch shows a one-screen intro, then the
   permission prompts (declining the optional ones never blocks
   connecting).
2. Ignition on; hold **MODE** ~5 s until the cluster reads **BT Pair**.
3. Scan, pick your model if the guess looks wrong, **Pair**, then
   **Connect**.
4. For turn-by-turn mirroring, enable **Notification access** in system
   Settings — a separate toggle no runtime dialog can grant (**More →
   Permissions** links there). Full walkthrough, including OEM battery
   settings: [Getting Started](https://github.com/athulkrishna2015/TVSRideCompanion/wiki/Getting-Started).

## Support this project

[![ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/D1D01W6NQT)

TVSRide is free and open source, built and maintained outside work hours. If
it helps your ride, you can support its development on Ko-fi — one-time
support, no account needed on your side beyond Ko-fi's own checkout. In the
app it is **More → Support TVSRide**, which loads Ko-fi's button widget
(only while that card is open) and links to the same page.

<img src="docs/support/kofi-qr.png" alt="Ko-fi QR code" width="160">

Scan the QR code to open the Ko-fi page: <https://ko-fi.com/D1D01W6NQT>.
Support is entirely optional — every feature works the same without it.

You can also support development through
[GitHub Sponsors](https://github.com/sponsors/athulkrishna2015) — the
**Sponsor** button at the top of this repository offers both. Inside the
app, **More → Support TVSRide** carries the Ko-fi widget plus UPI,
Bitcoin and Ethereum-on-Base QR codes.

### Tested on a phone — and connected to a scooter once

Those are two different claims and it is worth keeping them apart: the app has
been driven on a real phone many times, and the owner's own Ntorq 125 was
connected on real hardware (below).

CI runs `:app:detekt :app:lintDebug :app:verifyRoborazziDebug
:app:assembleDebug` and asserts the merged manifest's permission set
**exactly**, alongside the BLE and `POST_NOTIFICATIONS` permissions;
`CALL_PHONE` stays absent (`ANSWER_PHONE_CALLS` is present by design, for the
cluster's accept/reject call buttons). The app has been installed
and driven on a real device many times — which is how the Overview/Log tab swap,
an unreachable Ride Mode toggle, and a log sink that discarded every session
were all found. None of them were visible to any test.

### Connected, and what that changed

A Bluetooth connection to a real Ntorq 125 corrected more assumptions
than it confirmed — no service UUID advertised, no bonding or `9B F2`
challenge on the development bike, big-endian (not little-endian)
multi-byte fields, and a partly wrong transcribed frame table. The
full field lessons, and how to capture a log that settles a new model,
live in [Contributing a New Vehicle](https://github.com/athulkrishna2015/TVSRideCompanion/wiki/Contributing-a-New-Vehicle).

Still unconfirmed: caller ID/SMS end to end, wrap/scroll behaviour of text
longer than the 12-character line 2, and how the cluster renders the 17-byte
rider-name payload (its packet ID `0x5B 0x52` is settled, verified three ways).

### Defaults, and why each obvious-looking default is wrong

A first launch now works end to end without touching a switch:

- **A one-screen intro comes first.** Before any prompt, a short screen
  explains why permissions are asked, how to put the scooter in BT pair
  mode (MODE long-press until the cluster reads "BT Pair"), and that the
  Log tab always records. Shown once, and re-openable from More → Help.
- **Permissions are asked for up front**, in one sequence — Bluetooth,
  notifications, and the caller-ID set — plus a pointer to Notification access,
  which is a Settings toggle that no dialog in the app can grant. It matters
  because notification access is what turn-by-turn is *built on*: without it a
  rider could install, connect successfully, start a route and see nothing on the
  cluster, with nothing indicating why.
- **The last scooter reconnects on launch**, with no scanning. The stored MAC is
  the only thing that identifies a cluster, and this one advertises no service
  UUID — so a scan is both slower and less certain than reconnecting to the
  address already known.
- **Navigation mirroring is on** (above).
- **The scan does not filter on service UUID.** Measured, not preferred: a
  `ScanFilter.setServiceUuid` is applied to the advertisement packet, and this
  cluster advertises no UUID, so a filtered scan found *nothing* on the one
  vehicle known to work (hence the filter defaults off).
- **Ntorq is preselected** in the scan screen. The advertised name is `TVSBT…`
  with no model in it, so the name-based guess resolves to `UNKNOWN`, which
  selects a driver with no frame table, no navigation and no caller ID — a
  connection that looks successful while decoding nothing.
- **The scan filter and chosen model are remembered.** The default filter is
  off; a user's filter toggle and per-scooter model selection are persisted so
  reopening Scan does not silently reset either one.

### Rider name: editable, and sent to the cluster

TVS's manual documents the cluster greeting you as `HELLO RIDER`, or your name
if one is set. The More screen has a **Console greeting** editor (up to 17
characters). Saving sends the name at once when connected, otherwise on the
next connection; clearing it restores `HELLO RIDER`, which needs no frame.

The packet ID is verified three independent ways against vendor builds
(v2.13.0 bytecode, v8.14.1 array payload, and `DATA_ID_52 = 82` stated
symbolically in `NtorqMobileToCluster.sendRiderName`) — after two guessed
values were written and reverted rather than shipped. The frame is
`0x5B 0x52` with the standard sanitised 17-character payload.

---

## Developing without the scooter

The independent project [ntorq-console](https://github.com/athulkrishna2015/ntorq-console)
is a digital clone of the instrument cluster — the same Bluetooth LE protocol,
the same advertised name, and a dash drawn from TVS's own Ntorq 125 manual. It
is maintained and released separately; this repository does not vendor or link
its source.

```bash
git clone https://github.com/athulkrishna2015/ntorq-console.git
cd ntorq-console
python3 -m ntorq.cli serve --ble     # your laptop is the scooter
```

**The app is not modified in any way.** It scans, connects, writes to
`00005352-…` and reads notifications from `00005354-…`, exactly as it does
against a parked Ntorq, so the scanner, service discovery, MTU exchange, write
path and every decoder are exercised for real. The web display works without
Bluetooth at all, for when you only want the frame log.

It reproduces what the vehicle *does*, not what the protocol transcription says:
no service UUID in the advertisement, no `9B F2` challenge, no `5A 19`, plus the
all-zero frames that arrive at connect time. Each is switchable, so the app can
be tested against a cluster that does something the real one does not — which is
how you find out whether it copes. Two open questions it encodes as its own
behaviour: the asymmetric 10/12-character row layout (simulator model, not
hardware-verified wrap behaviour) and the outbound byte order (unverified;
see [docs/SIMULATOR.md](docs/SIMULATOR.md)).

There is also an **in-repo bridge** for this app's Ntorq driver:
`tools/ntorq-bridge.py` talks to a controller over `ws://127.0.0.1:8766`,
advertises `TVSBT000000` with no service UUID, emits the preserved-log cadence
(nine all-zero frames at link-up, then six identity frames about 2 s apart), and
decodes the app's outbound writes. Connect to it from the app's Scan screen
(default “Only SmartXonnect” off). It is a development aid for app-level checks,
not evidence that a real cluster accepts a frame; see
[docs/SIMULATOR.md](docs/SIMULATOR.md).

---

## Universal by architecture, Ntorq-verified by hardware

The official app splits its protocol one package per model
(`protocol/ntorq`, `protocol/jupiter`, `protocol/apache`, `protocol/raider`,
`protocol/u388`, …). We mirror that:

```
protocol/
  Constants.kt        frame ids, GATT UUIDs, checksum
  VehicleModel.kt     model registry + capability flags
  ProtocolDriver.kt   the per-model interface + generic fallback
  NtorqDriver.kt      Ntorq + Raider: transcribed frame layouts
  PacketBuilder.kt    outbound frames (nav layout proven)
  Handshake.kt        AES-CTR challenge/response
  Pictogram.kt        maneuver table + text-keyword fallback
transport/
  ScooterScanner.kt      BLE discovery by name; service-UUID filter off by default
  ScooterBleService.kt   GATT, write mutex, frame stream
  RideService.kt         foreground service
  BootReceiver.kt        re-attach after reboot, when the user opts in
nav/
  MapsNotificationListener.kt   any maps app → NavInstruction
  NavigationBridge.kt           NavInstruction → cluster frames
session/  process-scoped store the UI observes; the only shared state
prefs/    ride mode, last known cluster, appearance
log/      logger: ring buffer, rotating file sink, hex frame capture
ui/       Compose screens (Home, Overview, More, Scan, Log) + theme
```

A model with no driver still **connects and streams raw frames** — that is how a
new vehicle gets characterised without writing a driver first.

Adding a model means writing one `ProtocolDriver`. The transport does not change.

---

## What it does

- **Navigation on the cluster** from any maps app, no TVS account
- **In-app navigation** — built-in OSM map (search, routing, north-up /
  heading-up, an independent map dark mode) feeding the same cluster HUD
- **First-run intro** — permissions, pair mode and the log explained on one
  screen before the first prompt; re-openable from More → Help
- **Find my scooter** — injects the flag into the keepalive packet
- **Live telemetry** — speed, odometer, fuel, trip, engine temp, service status
- **Find and connect** — unfiltered BLE scan by default (service-UUID filter available)
- **No TVS server** — network access is only in-app navigation (OSM tiles,
  search, OSRM routing); nothing is uploaded anywhere
- **Explicit `Exit app`** in More stops the foreground service and companion
  observation before closing the app; preferences and rides are kept
- **Back to exit** — Back returns to Home, then asks: `Stop & exit` or
  `Keep running`. Back again dismisses, so mashing Back never stops the link

### Vehicle compatibility summary

| Model | Status | Notes |
| :--- | :--- | :--- |
| Ntorq 125 Race | Tested on hardware | Primary development vehicle; telemetry + navigation confirmed |
| Ntorq 150 SX (non-TFT) | Community tested | Telemetry confirmed; economy slots are permanent zeros, so those cards show `—` |
| Ntorq 150 TFT | Implemented | Vendor layouts; pictogram table still needs hardware confirmation |
| Jupiter 110 / 125 | Implemented, untested here | Driver dex-verified; no live capture yet — frame logs welcome |
| Raider 125 / 180 | Experimental | Shares the Ntorq driver per TVS's own configuration |
| Apache RTR 160 / 180 | Connects, raw frames only | No decode driver yet |
| iQube / U388 / U399 / unknown | Connects, raw frames only | Generic fallback |

Full per-feature matrix: [Vehicle Compatibility](https://github.com/athulkrishna2015/TVSRideCompanion/wiki/Vehicle-Compatibility-Matrix).

Range and fuel-economy figures are decoded from the `0x19` frame and shown
only when the cluster sends nonzero values. Clusters that never send
`0x19`, or send it with permanently zero economy slots (the 150 SX does —
issue #43), show `—` there instead of an invented `0`; see
[docs/NAVIGATION.md](docs/NAVIGATION.md).
The **low-fuel** and **engine warm-up/hot** labels are phone-side rule outputs
computed from telemetry (with hysteresis); they are never written to the
cluster.

---

## Build

On your own machine (JDK 21, Android SDK 34):

```bash
git clone https://github.com/athulkrishna2015/TVSRideCompanion.git
cd TVSRideCompanion
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Builds are CI-only on the maintainer's machine — CI is the compiler. A push runs
`:app:detekt :app:lintDebug :app:verifyRoborazziDebug :app:assembleDebug`
in `.github/workflows/android.yml` (*Build, test and release*), asserts the
merged permission set **exactly** (`CALL_PHONE` stays absent), and attaches
the APK as an artifact. The 2-core laptop budget lives only in the
local-fallback commands in [BUILD.md](docs/BUILD.md), never in
`gradle.properties` (which would also throttle CI). A GitHub Release is
published only through the release flow in
[docs/RELEASING.md](docs/RELEASING.md).

---

## Documentation

| File | Contents |
| :--- | :--- |
| [GitHub Wiki](https://github.com/athulkrishna2015/TVSRideCompanion/wiki) | rider-facing guides: getting started, navigation, map features, troubleshooting — sources in `docs/guide/`, mirrored to the wiki (with selected `docs/` files) by the *Sync wiki* workflow |
| [docs/SCOPE.md](docs/SCOPE.md) | what this project is and deliberately is not |
| `docs/PROTOCOL.md` (local-only, not committed) | the BLE protocol, with per-fact provenance |
| [docs/NAVIGATION.md](docs/NAVIGATION.md) | navigation architecture, pictogram tables, cluster display zones |
| [docs/UI_REFERENCE.md](docs/UI_REFERENCE.md) | which apps the UI draws on, and privacy rules |
| [docs/BUILD.md](docs/BUILD.md) | prerequisites, CI-first build, CPU budget, gotchas |
| [docs/RELEASING.md](docs/RELEASING.md) | how to cut a release: two clicks, the changelog draft, checks, fallbacks |
| [docs/CAPTURE.md](docs/CAPTURE.md) | what still needs a scooter, and how to get it |
| [docs/SIMULATOR.md](docs/SIMULATOR.md) | Jupiter and Ntorq bridges, no hardware required |
| `docs/FORUM_POSTS.md` (local-only, not committed) | draft posts and community caveats |
| [CHANGELOG.md](CHANGELOG.md) | release highlights |
| [research/SOURCES.md](research/SOURCES.md) | every source, and what it contributed |
| [AGENTS.md](AGENTS.md) | working rules for agents on this repo |

`ref/` holds UI reference screenshots and is **gitignored** — it contains
personal data (registration number, home location). See
[docs/UI_REFERENCE.md](docs/UI_REFERENCE.md) §3.

---

## Sources

Full attribution, licences and per-source contribution notes are in
[research/SOURCES.md](research/SOURCES.md). Every third-party repository there is
pinned to an exact commit with a clone command, so a reader reproduces precisely
what was read rather than whatever `master` is today.

| Repository | Clone URL | Licence |
| :--- | :--- | :--- |
| [overclock98/JupiterRideCompanion](https://github.com/overclock98/JupiterRideCompanion) | `https://github.com/overclock98/JupiterRideCompanion.git` | CC BY-NC 4.0 |
| [Hyundai-Kia-Connect/kia_uvo.wiki](https://github.com/Hyundai-Kia-Connect/kia_uvo.wiki) | `https://github.com/Hyundai-Kia-Connect/kia_uvo.wiki.git` | CC0 |
| [aaravavi/TVS-Connect-Application-VAPT](https://github.com/aaravavi/TVS-Connect-Application-VAPT) | `https://github.com/aaravavi/TVS-Connect-Application-VAPT.git` | CC0 1.0 |

What each contributed:

- **`overclock98/JupiterRideCompanion`** — the only working third-party app
  available. Source of the proven navigation packet layout, an independent crypto
  cross-check, and the Home-screen layout this app adapts.
- **`aaravavi/TVS-Connect-Application-VAPT`** — FEV LTD's pentest. Its crypto
  finding (CVE-2024-35537) is what demonstrated the BLE "auth" key is hardcoded.
  Background only; the server-side CVEs are unused by design, see SCOPE.
- **`Hyundai-Kia-Connect/kia_uvo.wiki`** — an unrelated vehicle, but its
  methodology (intercept, observe, reimplement) is the transferable part.

**Local artifacts** (parent folder, not redistributed here)

- `TVS Connect_8.14.1.apk` — the official app, primary protocol source, cited
  by SHA-256
- `JupiterRideCompanion/JupiterRideCompanion.apk` — that project's own build
- TechEnclave thread + `research/refs.txt` — supplied reference list
- `ref/` — TVS's Ntorq 125 owner manual, gitignored for containing personal data

**Web** — TVS product docs, Google Play listing, r/indianbikes,
1013503897/jadx-headless-mcp, morluto/rea.

---

## Licence

The TVSRide app is free software licensed under the
[GNU General Public License v3.0 or later](LICENSE) (GPL-3.0-or-later) from
v4.6.1 onward; earlier releases remain under CC BY-NC 4.0. The bundled
Figtree font is separate, under the
[SIL Open Font License 1.1](app/src/main/assets/licenses/Figtree-OFL.txt).

The protocol documentation in `docs/` reuses prose and the maneuver byte table
from `overclock98/JupiterRideCompanion` (CC BY-NC 4.0) under attribution, on
the same non-commercial terms; that documentation is not part of the app.
