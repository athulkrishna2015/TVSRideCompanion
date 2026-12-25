# Navigation

TVSRide drives the cluster's navigation display two ways, into the same
HUD pipeline. Pick whichever fits the ride.

## The cluster display

The Ntorq rows are asymmetric, and the two lines have different owners:

- **Line 1 — 10 characters, firmware-rendered.** The cluster itself
  draws the distance-to-turn integer and the pictogram from the control
  frame (`0x5A 0x4E`). App text does not belong here.
- **Line 2 — 12 characters, app text** (`0x5B 0x4F`). Within 1 km of the
  turn it carries a countdown phrase with its arrow (`LFT<- 200M` …
  `LFT<- NOW`); beyond 1 km it rolls the street name.

All text is sanitised to plain ASCII before it is written: letters,
digits, space and `+ - < > ^` survive; accented characters fold to
plain ASCII (so Spanish instructions — `gira a la izquierda`,
`Llegada: …` — work), emoji and symbols become `X`, and any other
separator collapses to a single space. The cluster cannot render
Indic or emoji glyphs, so mixed-script street names arrive folded
rather than as mojibake.

Incoming `geo:` and Google Maps links shared into TVSRide open the
in-app map (exact coordinates where the link carries them, place
search where it doesn't) — see the map-links note under in-app
navigation below.

## 1. Mirror your maps app (default)

Start navigation in the maps app you already use — Google Maps, MapMyIndia,
Organic Maps, Waze, or any app that posts a standard turn-by-turn
notification. TVSRide reads that notification (read-only, with
**Notification access** granted — see [Getting Started](Getting-Started))
and renders the pictogram, countdown and street name on the cluster.

- **More → Extra maps apps** lets you add providers by package name; only
  add apps you trust to post navigation notifications.
- A 3-minute watchdog clears the cluster HUD if no new step arrives.
- The cluster's first line is firmware-rendered (distance-to-turn +
  pictogram); the app writes its text on the second line (12 characters).

## 2. In-app navigation

Open the map from the app and search a destination here instead. Tiles,
search and routing use OpenStreetMap / Nominatim / OSRM public hosts — no
account, no API key. Guidance is spoken, and mirrored to the cluster
exactly like a maps-app notification.

### Picking a place previews it

Tapping a search result (or a recent) **flies the camera to that place**
so you see the hit before you commit. Tap **Start** when it looks right.

### Multiple stops

Add intermediate stops before the final destination:

- **Search:** tap **+ Stop** on a result to add it as a stop instead of
  the destination.
- **Map tap:** with a destination already set, tapping the map asks —
  *Navigate here* or *Add as stop* (a long-press always asks).
- Reorder with the ↑ / ↓ arrows in the Stops list, remove with ×, or
  clear all stops.

The route runs rider → stop 1 → stop 2 → … → destination. The top pill
shows the current target (`To: <stop> · stop 1/3`), reaching a stop
announces “Arrive at \<stop\>” and advances to the next target, and the
remaining distance/ETA always cover the whole journey. If you go
off-route, rerouting refetches only the stops you have not reached yet.

### Rotating and exploring the map

- **Two-finger rotate** turns the map freely; your angle sticks.
- The **compass pill** on the right rail shows the live orientation
  (`123° N`). Tap it to toggle **north-up lock**: the label flips
  between Heading-up and North-up and the map holds 0°. Tap again to
  release back to heading-up (or your manual angle). The lock persists
  across sessions.
- **Menu → Rotate map 15°** nudges the angle without gestures.
- While following during navigation the map is heading-up unless the
  north-up lock is on; the recenter button (◎) re-engages follow and
  auto-rotation. Panning the map turns follow off without resetting
  your angle.
- **Map dark mode**: the moon toggle on the right rail darkens the map
  tiles independently of the app theme, and remembers your choice.

### Map links from other apps

`geo:` links and Google Maps links shared into TVSRide open here: exact
coordinates where the link carries them, place search where it does not.
Mid-route, a new link asks before replacing your active route.

See [Map and OpenStreetMap](Map-and-OpenStreetMap) for editing the map
itself from the app.
