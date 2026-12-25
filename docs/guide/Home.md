# TVSRide Wiki

TVSRide is a free, open-source companion app for **TVS SmartXonnect**
vehicles (Ntorq, Jupiter, Apache, Raider, iQube). It talks to the
instrument cluster directly over Bluetooth LE — no TVS account, no TVS
servers, no telemetry upload.

- **Mirror navigation** from any maps app (Google Maps, MapMyIndia,
  Organic Maps, Waze, …) onto the cluster display.
- **In-app navigation** on OpenStreetMap with route guidance spoken and
  mirrored to the cluster — now with **multiple stops**, free **map
  rotation** with a **north-up lock**, an independent **map dark mode**,
  and a **preview fly-to** when you pick a place.
- **Live telemetry**: speed, odometer, fuel, trip, engine temperature,
  service status.

## Start here

1. [Getting Started](Getting-Started) — install, the first-run intro,
   permissions, first connect.
2. [Navigation](Navigation) — mirroring your maps app, in-app navigation
   with stops, and how the cluster display works.
3. [Map and OpenStreetMap](Map-and-OpenStreetMap) — rotate, compass, scale
   bar, and using the OSM editor from the app (sign in, add places).
4. [Vehicle Compatibility](Vehicle-Compatibility-Matrix) — what works on
   which bike, per model and year.
5. [Privacy & Permissions](Privacy-and-Permissions) — every permission
   explained, and exactly which hosts the in-app map talks to.
6. [Troubleshooting](Troubleshooting) — scan finds nothing, pairing fails,
   guidance frozen with the screen off, clock questions.
7. [Contributing a New Vehicle](Contributing-a-New-Vehicle) — capture a
   frame log that actually settles a model's support row.
8. [Support](Support) — support the project on Ko-fi.

## Good to know

- The cluster advertises **no Bluetooth service UUID**, so the app finds it
  **by name** (`TVSBT…`). The scan screen's service filter defaults off for
  exactly this reason.
- With a remembered scooter, the app **reconnects directly on launch** —
  it never scans first.
- Network access is only for in-app maps (OpenStreetMap tiles, Nominatim
  search, OSRM routing) and, only when you open **More → Support**, the
  Ko-fi support widget. Nothing is ever sent to TVS.

Project home: <https://github.com/athulkrishna2015/TVSRideCompanion>
