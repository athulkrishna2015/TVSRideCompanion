# Navigation

How turn-by-turn gets from any maps app onto the cluster.

## The key architectural fact

The official app's outbound surface splits cleanly in two:

| Over BLE only | Requires TVS cloud (`iceApiService`) |
| :--- | :--- |
| `sendNavigationData` | `sendWeatherData` |
| `sendNavigationInstructions` | `sendCricketData` |
| `sendNavigationAssistOn` | `sendFootballData` |
| `sendManuverString` | `sendNewsData` |
| `sendCustomTextLineOne/Two` | `sendTrafficSequence` |
| `sendDestReachedCustomText` | |
| `sendMobileData` (keepalive) | |
| `sendVehicleMode` | |

Navigation and custom text never touch the network. That is the whole reason
this app can run with no account: everything the dashboard shows is produced
locally and pushed over BLE. The cloud only adds *remote* and *content* features,
which this project drops by design. See `docs/SCOPE.md`.

## Source: the maps app, not a maps SDK

`NotificationListenerService` in the official app (`com.tvs.ble.feature`)
intercepts navigation notifications. That is what makes it provider-agnostic:
any app that posts a turn-by-turn notification in the conventional shape works.

For Google Maps the payload of interest is:

- `EXTRA_TITLE` — the maneuver, e.g. "Turn left"
- `EXTRA_TEXT` — the street, e.g. "Onto NH44"
- `EXTRA_LARGE_ICON` — the maneuver bitmap, when the provider supplies one
- `EXTRA_BIG_TEXT` / ongoing notification text — distance and ETA

### The above is wrong for Google Maps — measured, not assumed

Recorded from a live navigation on an Android 15 phone, 2026-10-12:

| Extra | Actual value |
| :--- | :--- |
| `EXTRA_TITLE` | `"550 m"` — **the distance**, not a maneuver |
| `EXTRA_TEXT` | `"Example Road"` — the street |
| `EXTRA_BIG_TEXT` | `""` — empty, despite being documented above as holding distance |
| `EXTRA_SUB_TEXT` | `"6 hr 21 min · 307 km · 4:34 AM ETA"` |

A second shape arrives near the destination (recorded 2026-10-14):

| Extra | Actual value |
| :--- | :--- |
| `EXTRA_TITLE` | `"Arrive at 11:41 AM"` — an instruction, not a distance |
| `EXTRA_TEXT` | `"Drive 1 min (450 m) to Exampletown"` — metrics **and** the real distance |
| `EXTRA_SUB_TEXT` | `"1 hr 8 min · 38 km · 9:16 PM ETA"` — trip totals, not turn distance |

That second shape carried a real bug: longest-first unit matching read the
"mi" in "1 min" as one **mile**, so every arrival decoded to a 1609 m turn and
the parenthesised 450 m was never reached. A unit match now requires a
non-letter after it (`(?![A-Za-z])`), which keeps genuine `"1 mi"` working.

So the distance is in the title and nowhere else, and the ETA is a *duration
with extra units*, not a clock. `EXTRA_LARGE_ICON` is not supplied, so
`pictogram` resolves from the wording instead, via `ManeuverResolver`.

Every consequence of getting this wrong is silent: `distanceMeters` stays at its
`-1` sentinel, the UI falls back to its no-distance branch, and a title of
`"550 m"` gets displayed where a turn instruction belongs. All of it still
*looks* like a working navigation. `NavParsing` handles both the observed
Google shape and the conventional one, and `NavParsingTest` pins both — see
`app/src/main/java/dev/tvsopen/nav/NavParsing.kt`.

One provider behaviour is worth recording on its own: **Google Maps cancels its
own navigation notification and reposts it**, roughly 9–13 seconds apart,
depending on whether the route is actively guiding. Clearing the HUD the instant
a notification is removed therefore blanked the cluster mid-journey. Removal is
debounced by 15 s and a repost cancels the pending clear — a period chosen from
those observed gaps, not from a guess.

### The live provider is the official TVS app, not Google Maps

Observed on device 2026-10-14, and this changes which field matters:

| Extra | Actual value |
| :--- | :--- |
| `EXTRA_TITLE` | `"Turn left onto Example Road"` — maneuver **with** the street |
| `EXTRA_TEXT` | `"2.32 km • 3 min • 11:40 AM ETA"` — trip metrics, not a street |

So `displayLine` prefers the title: it is the only field carrying the turn
instruction. Preferring the street showed an ETA fragment on both cluster lines
and the maneuver never reached the dash at all — which reads as "only ETA, no
turn-by-turn". The Google shape still works because a distance-only title parses
to an empty maneuver and falls through to the street.

The app text goes on the single text channel (`0x5B 0x4F`,
`DATA_ID_NAVIGATIONDATA1`): line 1 is firmware-rendered (distance-to-turn
integer + pictogram from the `0x4E` control frame), so the app must not try
to put a maneuver there, and the secondary `0x50` channel was never observed
rendering on the Ntorq 125 Race. An earlier revision split text across both
channels and carried ETA on the primary line; that is superseded — matching
the manual's "AFTER 900m / TAKE RIGHT" layout is the firmware's job, not the
app's.

MapMyIndia (also present in the official APK) posts its own shape; Organic Maps
follows the Android navigation notification convention. Neither has been observed
on hardware, so both are still assumptions.

The official app bundles Mappls (`com.mappls.*`) — that is the *server-side*
turn engine and needs an API key, so it is out of scope here.

## The Ntorq 125 cluster's display zones

From a photograph of the owner's own instrument cluster, captured in
display-test mode with all segments lit. This is **observation of hardware**,
not of the protocol — but it bounds what the protocol has to drive.

| Zone | Displayed as | Our decoded field |
| :--- | :--- | :--- |
| Trip selector | `TRIP A / B` | `SELECTED_TRIP` |
| Distance | `ODO / TRIP A / TRIP B`, km | `ODOMETER` (SM1 idx 3-5), `TRIP_F_METER` (idx 14-16) |
| Timer | `MIN / SEC / MILLI` | `LAP_TIME`, `TIME_60KMPH` |
| **Avg speed** | `AVG SPEED` km/h | `AVERAGE_SPEED` (SM1 idx 7) |
| **Top speed** | `TOP SPEED` km/h | `TOP_SPEED` (SM1 idx 9) |
| **0-60** | seconds | `TIME_60KMPH` (SM1 idx 13) |
| Speed | large central digits, `KM/H` | `SPEED` (SM1 idx 2) |
| Fuel | two gauges — an `H-E-F` bar and a segment bar with a pump icon | `FUEL_LEVEL` (SM1 idx 6) |

Two dedicated icon zones sit on the lower right: a **navigation/location pin**
and a **phone/notification** glyph. Both have a display region, so this cluster
is built to show caller ID and turn-by-turn.

This independently corroborates the byte offsets — `AVG SPEED`, `TOP SPEED` and
`0-60` are exactly the three values the official app's Vehicle Overview screen
renders from `NtorqSpeedOMeter1`.

### What the cluster actually displays — TVS's own list

The table above comes from a photograph. TVS's Ntorq 125 connected-cluster
manual enumerates the display elements outright, which settles a question the
photo could not: **which decoded fields are displayable at all.**

Street mode (the riding mode):

| Manual ref | Element |
| :--- | :--- |
| 1a | Odometer, km |
| 1b | Digital clock, 12-hour |
| 1c | Fuel gauge — **six** digital bars |
| 1d | Speedometer, km/h |
| 1e | Engine temperature gauge — **six** digital bars |
| 1f | Helmet icon |
| 1g | Low battery indicator |
| 1h | **Service reminder** (spanner icon) |
| 1k | Trip A, B and F |
| 1m | Side stand indicator |

Sport mode adds lap distance, lap timer and the shortest-time (0–60) indicator.
Ride stats mode adds previous/best lap distance, timer, **average speed**,
shortest time and **top speed** — but only when the bike is in sport mode and
static.

Two consequences that cost a wrong tile each:

- **Range is not on this cluster.** `DISTANCE_TO_EMPTY` decodes from `0x19`
  indexes 11–12, but the cluster has no element for it. It is an app or cloud
  figure, and this app has neither. Same for `AVERAGE_FUEL_ECONOMY`. The manual
  goes further and tells riders not to derive mileage from the fuel gauge at
  all. Neither is shown on the cluster. On the phone's Overview they are
  shown when the cluster actually sends nonzero `0x19` values; the 150 SX
  sends those slots as permanent zeros, which the app treats as no
  reading rather than a 0 (issue #43).
- **The fuel gauge has six bars, not five.** `FUEL_LEVEL` is a nibble; the
  dashboard now reports `n/6`. A clamp at 5 was silently discarding a full
  tank.

The dashboard's tile set is therefore generated from `ui/ClusterTiles.kt`, where
every entry cites a manual reference. Adding a tile needs a cluster element,
not just a byte offset we can decode.

### The display is asymmetric: 10 characters on line 1, 12 on line 2

The Jupiter reference implementation targets a single 17-character row, and the
protocol's text payload is 17 bytes. Neither carries over. The Ntorq 125 manual
renders every navigation string the cluster can produce, and the **longest
examples fit 12 characters on line 2**:

| Displayed | Chars |
| :--- | ---: |
| `AFTER 900m` | 10 |
| `TAKE RIGHT` | 10 |
| `10Km 700m` | 9 |
| `STAY SAME RD` | 12 |
| `DISTANCE REM` | 12 |
| `TAKE U-TURN` | 11 |
| `MOBILE DATA` | 11 |
| `YOU ARRIVED` | 11 |
| `RE-ROUTING` | 10 |

Two of those are exactly 12 **and are truncations**:

- `DISTANCE REMAINING` → `DISTANCE REM`
- `STAY SAME ROAD` → `STAY SAME RD`

TVS's own UI truncates at **12** on the longer row. The rider has confirmed the
display is asymmetric: **line 1 has 10 characters, line 2 has 12**. The
all-segments-on photograph's segment grid corroborates the unequal line widths.

`RowChars.NTORQ_LINE_1 = 10` and `RowChars.NTORQ_LINE_2 = 12` model this
asymmetry, with the manual page cited — but live capture (2026-12-16)
settled which line is the app's: line 1 is firmware-rendered distance and
pictogram, so only line 2's 12 characters are app text, and both text
channels are built for 12. `RowChars.NTORQ = 12` is retained for the legacy
single-row path. The 17-byte payload is still sent — the extra bytes are
zero-padded and the terminator stays at index 19 — because that is the
frame shape the cluster expects; only the *usable characters* differ.

Two consequences worth having:

- A street name no longer loses its tail to the row width. It used to be cut
  at 12 on line 2, so `"Example Road - Hill Route"` (17) became
  `"Example Rd -"` — the destination half gone. Compression
  (`Road` → `Rd`, filler dropped) shrinks it first, and whatever still
  overflows rolls instead of clipping.
- The `+` and `-` that `sanitize()` now preserves both **appear in TVS's own
  rendered strings** (`TAKE U-TURN`, `10Km 700m`), which is the first direct
  evidence that the cluster renders them. The nav arrow prefixes (`<-`, `->`,
  `^`) are kept on the same ASCII-printable reasoning but are still
  unverified on hardware.

**Update (live capture, 2026-12-16):** Settled for the Ntorq 125 Race.
Line 1 is firmware-rendered — the distance-to-turn integer and pictogram
come from the `0x4E` control frame, and app text sent for that line never
appears. Line 2 is the one free-text line, fed by `0x5B 0x4F` at 12
characters. The second channel `0x5B 0x50` was never observed rendering
across six sampled minutes of riding footage, so the primary text must be
a complete instruction on its own. (The simulator still wraps a 17-char
packet into 10 then 12 as a development model; that is not firmware
behavior.)

## Packet layouts (proven)

Transcribed from `BleNavigationPacketBuilder` in the working third-party Jupiter
app. These are **not inferred** — that app drives a real cluster over the same
GATT service this project uses.

### Control packet — `0x5A 0x4E`, 20 bytes, no checksum

```
[0]      0x5A        start byte (START_BYTE_CONTROL = 90)
[1]      0x4E        DATA_ID_NAVIGATION_CONTROL = 78
[2..3]   distance to turn, metres   saturating uint16; >= 65535 -> 0xFFFF
[4..5]   remaining time, minutes    uint16
[6..8]   remaining distance, metres uint24; if <= 0, reuses distance-to-turn
[9]      maneuver id (pictogram)
[10]     text rows in use            (upstream hardcodes 1)
[11]     active flag                 1 = navigating
[12..18] zero
[19]     0xFF        terminator
```

The start byte is `0x5A` for the control frame but `0x5B` for the text frame —
not a typo in the reference app, and easy to get wrong.

**No checksum byte.** Only the mobile-data keepalive carries one. An earlier
draft of this repo added a checksum to the nav frames; that was wrong and has
been corrected in `PacketBuilder.navigationControl`.

### Text packet — `0x5B 0x4F`, 20 bytes, no checksum

```
[0]      0x5B        start byte (START_BYTE_TEXT = 91)
[1]      0x4F        DATA_ID_NAVIGATIONDATA1 = 79
[2..18]  17 characters of UTF-8, zero-padded
[19]     0xFF
```

`0x50` is the second text channel (`DATA_ID_NAVIGATIONDATA2`). Message rows use
`0x4C` (76) and `0x63` (99).

> Text is truncated to 17 **characters**, then encoded — so a multibyte
> character can overrun the field and displace the terminator. `PacketBuilder`
> clamps by bytes as well as characters.

### Text compression, arrows and rolling

A 10/12-character display cannot show a Maps sentence, so each line is
compressed before it is framed (`NavShortCodes`, pinned by
`NavShortCodesTest`):

- Maneuvers become codes: `Turn left` → `LFT`, `Turn slight right` → `SRG`,
  `Make a U-turn` → `UTN`, `roundabout` → `RND`, `merge` → `MRG`,
  `fork keep left` → `FRK-L`, `ramp` → `RMP`, `exit` → `EXT`.
- Modifiers shrink: `toward(s)` → `twd`, `then` → `>`, `onto` → `to`,
  `Street/Road/Avenue/Highway` → `St/Rd/Ave/Hwy`, filler (`in`, `the`, `at`,
  `take`, `make`, bare `turn`) is dropped.
- `In 200 meters, turn slight right onto Main Street, then turn left.`
  becomes `200 m, SRG to Main St, > LFT`.

The phone strip's combined line gains an ASCII arrow prefix from the
pictogram (`<-` left, `->` right, `^` straight, `U` U-turn, `O` roundabout)
for glanceability. The cluster phrase carries the same arrow beside its
direction word (below): it always corresponds to the manoeuvre — sharp
turns double it, slight turns single it. Wire-safe by construction: every
arrow character survives `PacketBuilder.sanitize()`, pinned by
`SanitizeTest`.

Whatever still overflows its row rolls instead of clipping: `RollingText`
shows one window per send over `text + " - "`, advancing each control-frame
tick and restarting at the head for a new instruction. A short line is
returned untouched.

### One free-text line, phrase-led

On the Ntorq 125 Race the firmware renders line 1 itself (distance +
pictogram glyph from the control frame), leaving line 2 — 12 characters on
`0x4F` — as the only app text. That line therefore carries a complete
instruction on its own. Inside 1 km of the turn it is the countdown
phrase from `NavInstruction.countdownLine` — truncated action word, the
arrow that points the way the manoeuvre goes, and the distance:
`LFT<- 200M` → `LFT<- 50M` → `LFT<- NOW`; `STR^ 800M` on a straight leg;
`DST NOW` at the destination. At/over 1 km the phrase gives way and the street
name (place only, rolling one character per send) owns the line — the
firmware distance integer is still on line 1 either way (rider-reported
2026-12-17, from cluster photos: "only say in 500m turn left like that
for less than 1000m", with long place names clipped under the old
phrase/street alternation). Text of 12 characters or fewer is shown in
full, never scrolled.

Short codes for every pictogram (`ShortCodeCoverageTest` pins each id in
`Pictograms.ALL` to its token + arrow; OSM turn values
`left/slight_left/sharp_left/through/right/slight_right/sharp_right/
reverse/merge_to_left/merge_to_right/slide_left/slide_right` map onto
the same families):

| Manoeuvre | Token + arrow | Example (500 m) |
| :--- | :--- | :--- |
| Continue straight (through) | `STR^` | `STR^ 500M` |
| Turn left | `LFT<-` | `LFT<- 500M` |
| Turn right | `RGT->` | `RGT-> 500M` |
| Slight left (bear/slide/keep left) | `SLL<` | `SLL< 500M` |
| Slight right (bear/slide/keep right) | `SLR>` | `SLR> 500M` |
| Sharp left (incl. at junction) | `SHL<<` | `SHL<< 500M` |
| Sharp right (incl. at junction) | `SHR>>` | `SHR>> 500M` |
| U-turn (incl. OSM `reverse`) | `UTN^V` | `UTN^V 500M` |
| Roundabout exits 1–7 | `RND1<>`…`RND7<>` | `RND2<> 500M` |
| Roundabout (bare/180°, see note) | `RND<>` | `RND<> 500M` |
| Fork, keep left / right | `FKL<` / `FKR>` | `FKL< 500M` |
| Fork, no side (title tier) | `FRK^` | `FRK^ 500M` |
| Left / right at junction (incl. take-at-junction) | `JCL<-` / `JCR->` | `JCL<- 500M` |
| Take next left / right | `NXL<-` / `NXR->` | `NXL<- 500M` |
| Left/right after a curve, continue-left/right | `CVL<-` / `CVR->` | `CVL<- 500M` |
| Merge left / right (title tier) | `MGL<^` / `MGR^>` | `MGL<^ 500M` |
| Merge onto highway / enter highway | `MRG^` | `MRG^ 500M` |
| Exit highway (no side) | `EXT` | `EXT 500M` |
| Exit on the left / right (title tier) | `EXL<` / `EXR>` | `EXL< 500M` |
| Destination / arrived | `DST` | `DST 500M` |
| Destination on left / right (title tier) | `DSL<-` / `DSR->` | `DSL<- 500M` |
| Take ferry / leave ferry | `FRY` / `FEX` | `FRY 500M` |
| Head N / NE / E / SE / S / SW / W / NW | `HDN^` `HDNE^>` `HDE>` `HDSEV>` `HDSV` `HDSW<V` `HDW<` `HDNW<^` | `HDNE^> 500M` |
| Depart / start (title tier) | `DEP^` | `DEP^ 500M` |
| Use left / centre / right lane (title tier) | `LNL<` / `LNC^` / `LNR>` | `LNL< 500M` |

Rows marked "title tier" have no dedicated TVS pictogram id: the side
word in the provider title supplies the split over the generic
pictogram. Not adopted from the provider-side wish list, because the
TVS pictogram set (the only ids the Ntorq cluster can draw) has no
entries for them: separate U-turn left/right, roundabout turn /
exit-roundabout / rotary as distinct manoeuvres, intermediate waypoint
arrival, ferry-train, road-name-change, and exits 8/9. Client states
(rerouting, GPS lost, toll/tunnel) are phone-side conditions, not route
steps, and are not sent as countdown phrases.

Inside 50 m the distance becomes `NOW` for every manoeuvre
(`LFT<- NOW`, `STR^ NOW`, `DST NOW`). Roundabouts share the `<>` arrow
at every exit — the exit number is in the token, and whether exits run
clockwise depends on drive side. Id 68 (180°) stays bare `RND<>`
because it is also the resolver's bare-roundabout id: claiming
"exit 4" for a plain "roundabout ahead" would mislead. `EXT` carries
no arrow: a slip road diverges to either side, and the cluster
pictogram shows which. Every other arrow points the way the manoeuvre
goes — sharp doubles it, slight singles it. The official TVS app by contrast sends maneuver-only text
(`Turn left`, Mappls short text) hard-clipped at the 17-byte payload and
never sends a street name on the Ntorq `0x4F` channel at all (vendor
source + 2026-12-16 captures) — there is no official scrolling behaviour
to copy; the 1 km phrase / scrolling-street split above is ours.

Official capture (2026-12-16, TVS Connect 8.14.3 against the simulator)
settled the wire details: `rows = 1` always, plain Mappls maneuver text
(`Turn left`) on `0x4F`, zero `0x50` frames, byte 14 of the control frame
set exactly while a real distance is sent, and control+text pairs at
~80 ms intervals (write-response-bound, no deliberate delay). Ours ticks
at 0.75 s (halved from 1.5 s on 2026-12-19 so the street window scrolls
twice as fast, ~1 char per 0.75 s) — the cluster treats the control frame
as liveness, and the flood only invites stack-busy drops. The `0x50` secondary path stays
in the planner for drivers that offer it (unit-tested via a wrapper);
no production driver does. A blank control frame precedes the first real
one in the official stream; ours sends the real frame directly.

### Language, providers and alerts (v0.3.0)

- **Spanish is content-driven, not a UI locale switch.** `NavParsing` reads
  Spanish ETA units (`minuto(s)`, `hora(s)`) and arrival clocks such as
  `Llegada: 11:53 a.m.`; `NavShortCodes` shortens Spanish wording from the
  notification itself — `gira a la izquierda` → `IZQ`,
  `muy a la derecha` → `M-DER`, `rotonda`/`glorieta` → `RND`,
  `toma la salida` → `SAL`, `has llegado` → `LLEG`. The same rules apply whatever
  language the phone is set to.
- **Roundabout exits 1–7** are recognised in English (`first`…`seventh`,
  `1st`…`7th`) and Spanish (`primera salida`, `1a salida` / `1. salida`) and mapped to the
  vendor's seven clockwise bearing pictograms (ids 65–71); a bare roundabout
  uses 68. Exit rules are checked before the generic roundabout rule so
  “second exit at the roundabout” does not collapse to a plain roundabout.
- **Street-name road words are abbreviated** to fit the rows: English
  `Street/Road/Avenue/Highway` → `St/Rd/Ave/Hwy`, Spanish
  `Calle/Avenida/Carrera/Diagonal/Transversal/Autopista` →
  `Cll/Av/Cra/Dg/Tv/Autop`. Filler words are dropped last, after the content
  rules have matched.
- **Providers are selectable in More.** Extra maps apps, extra message apps and
  extra call apps can be added by package name. Calls and messages are still
  classified structurally (telecom extras and `MessagingStyle`) rather than by
  a hard-coded package list.
- **Notification-repost dedup:** mirrored call/message alerts are keyed by the
  Android notification key (`AlertDedup`); no caller number or message body is
  retained, hashed or logged. Navigation removal keeps a 15 s grace period for
  Maps' cancel/repost cycle (above).
- **Stale-nav watchdog:** if no new navigation step arrives for 3 minutes, the HUD is
  cleared, because some maps apps leave the notification up after the ride
  ends. A distance-less “Starting navigation…” repost is ignored while a live
  step is active, so it cannot blank the cluster.
- **Listener state is reported honestly:** More shows “Notification access:
  granted and receiving” only when the listener is actually bound; “granted,
  reader not bound” means the Settings toggle is on but Android has not bound
  the service. If the listener is killed, the app requests a rebind.

## External map links and fuzzy search (2026-12-19)

Map links from other apps open in in-app navigation: `geo:` URIs and
Google Maps https URLs arrive as VIEW intents on MainActivity, shared
text (place name + link) as SEND. `ExternalMapLink` (pure, unit-tested)
extracts exact coordinates where the link carries them — `geo:lat,lon`,
`/maps/place/<name>/@lat,lon`, `destination=`/`q=` coordinates — and
falls back to a place search otherwise. Short `goo.gl` links carry
neither and resolving them would mean fetching google.com, outside the
fixed OSM/OSRM/Nominatim host rule, so shared short links search the
accompanying text instead. The parser allowlists schemes/hosts and
range-checks coordinates; the destination text is never logged.

In-app search is fuzzy-tolerant: Nominatim gets a soft viewbox bias
around the rider's location (`bounded=0`, nothing excluded) plus
`dedupe=1`, and an empty answer retries once with the punctuation-free
query and once without the trailing (half-typed) word
(`searchPlacesFuzzy`). At most three requests, only on the empty path.

## In-app map: rotation, multiple stops, preview, OSM editor links

Picking a search result (or a recent, or an external point) flies the camera
to that place (`previewAt` + `animateTo`) before Start, so the rider can see
the hit instead of a pin kilometres off-screen.

The map rotates freely: osmdroid's `RotationGestureOverlay` handles the
two-finger gesture, the orientation it leaves behind becomes the manual
orientation, and auto behaviour (heading-up while following during
navigation, untouched orientation otherwise) only resumes from the recenter
button. The compass pill shows the live orientation and resets north-up.
A scale bar (`ScaleBarOverlay`) sits bottom-left.

Multiple stops route as OSRM waypoints between the rider and the final
destination (`fetchRoutes(from, waypoints)`); the parser records where each
leg ends (`legEndsM`). Add stops from search (**+ Stop**), a map tap once a
destination is set, or a long-press (the pin prompt chooses navigate-here /
add-as-stop / add-place-on-OSM), reorder or remove them in the search card,
and reaching a stop advances the current target with an "Arrive at \<stop\>"
announcement. Reroutes refetch only the unreached waypoints.

OpenStreetMap account actions are browser links built in `OsmLinks`
(login, editor centred on a point/area, new note, place page): signing in
and adding/editing places happen on osm.org, so the app stores no OSM
credentials. osmdroid's own tile cache already serves revisited areas
offline; tile *downloading* for travel is not built.

## What still needs the Ntorq

The frame layouts are proven on the Jupiter and the control/text frames were
observed on the owner's Ntorq on 2026-10-13. What is still open is whether that
cluster places a 17-byte packet across its confirmed 10-/12-character rows the
way the app assumes (wrap, scroll, truncate or one line), which pictogram table
it uses, and whether it prefers big- or little-endian navigation control bytes
(`docs/PROTOCOL.md` §4c). See `docs/CAPTURE.md` §3.

## Pictogram IDs

`Pictogram.kt` holds the full table transcribed from the official
`ManeuverUtils.getShortInstruction()`. Notable points:

- **The upstream switch has a bug-shaped quirk**: `case 21` returns
  `continue_straight`, identical to `case 7`. Preserved as-is rather than
  "fixed", because the cluster may genuinely treat 7 and 21 as the same glyph
  under different conditions, and changing it would hide that.
- **Roundabouts are 65–71**, an exit bearing in 45° steps. India drives left,
  so these are clockwise. The Jupiter report documents a separate 82–88 block
  for counter-clockwise/right-hand traffic; the official Ntorq-path table does
  not contain those, which is consistent with an India-only cluster image.
- **Highway exit/enter appears twice** — as `9`/`10` in the main switch and as
  `34`/`35` in the default branch. Both kept.
- `41` is special-cased *before* the switch in both vehicle branches, so it is
  treated as a U-turn that predates the table.

### Conflict with the Jupiter table

The Jupiter report's table differs where the two overlap:

| ID | Official app | Jupiter report |
| :--- | :--- | :--- |
| 1 | sharp left turn | slight left (down) |
| 2 | slight left | slight left (up) |
| 13 | left at junction | left branch off straight |
| 15 | left at fork | Y-junction left |
| 21 | continue straight | crossroad |

The official table is preferred: it is the vendor's own current mapping, while
the Jupiter table is one owner's empirical work on a different cluster. A user
override table (below) settles it per device.

## Two-tier resolution

Tier 1 — explicit override, stored per device.
Tier 2 — `ManeuverResolver.fromText()` keyword matching.

The official app does not do the hash-harvesting the Jupiter companion app
documents; it ships a fixed table plus the string resource names. Simpler, and
the table can be patched without a firmware flash.

## Calibration

`NtorqCalibrationResponse` (data id `0x37`) and
`JupiterCalibrationResponse` expose:

```
byte 1   data id (0x37)
byte 2   CALIBRATION_COMMAND
byte 3   CALIBRATION_ID
byte 4   DATA_LENGTH
bytes 5-8 CALIBRATION_DATA_1..4
byte 9   CHECKSUM
byte 10  reserved[9]
byte 19  end byte
```

Commands seen upstream: `MODIFY_CALIBRATION_PARAMS`, `WRITE_CALIBRATION`,
`WRITE_REQUEST_CALIBRATION`, `READ_CALIBRATION`.

Calibration ids: `FOLLOW_ME_HEAD_LAMP_CALIBRATION_ID`,
`TSL_ON_OFF_CALIBRATION_ID`, `IDLE_START_STOP_CALIBRATION_ID`.

This is the mechanism for pushing a corrected pictogram table to a cluster that
mis-renders one. It is the right hook for the override UI. **Untested on
hardware** — see `docs/CAPTURE.md`.

## Picture-in-picture / caller image

`NtorqCallerImageResponse` declares the same layout as the calibration response,
which suggests the cluster reuses that frame shape for image transfer. The
official app has `DELAY_FOR_WIFI_CALLER_IMAGE_TRANSFER` and
`updateProfilePictureToCluster`, so caller images are a Wi-Fi-mirrored feature
(`WIFI_MIRRORING_PACKET`). Out of scope for v1.

## Conflict with the Jupiter table

The pictogram table in `Pictogram.kt` comes from the **official** app. The
third-party Jupiter app ships its own mapping in `NavigationTurnData`, and it
differs. Both are recorded below rather than merged silently — the reference
app's is the one known to work on hardware, the official one is the vendor's
current intent.

| ID | Official app | Jupiter companion |
| :--- | :--- | :--- |
| 0 | turn left | turn left |
| 5 | slight right | continue straight |
| 7 | continue straight | slight right |
| 8 | destination | continue straight |
| 13 | left at junction | left branch off straight |
| 15 | left at fork | Y-junction left |
| 21 | continue straight | crossroad |
| 41 | U-turn (pre-switch) | roundabout sharp right |
| 65 | roundabout exit 45° | roundabout slight left |
| 68 | roundabout exit 180° | roundabout straight |
| 88 | (absent) | roundabout U-turn, counter-clockwise |

The official app's own switch also has `case 41` returning `make_a_u_turn`
before the switch in both vehicle branches, while the companion app assigns 41
to a roundabout bearing. These are two different tables, not one with typos.

`PacketBuilder`/`Pictogram.kt` currently use the **official** table. If the
Ntorq renders arrows wrongly, flipping to the companion table is the first
thing to try — see `docs/CAPTURE.md` §3.