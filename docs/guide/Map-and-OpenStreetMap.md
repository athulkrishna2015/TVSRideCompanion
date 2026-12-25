# Map and OpenStreetMap

The in-app map is built on [osmdroid](https://github.com/osmdroid/osmdroid)
(OpenStreetMap tiles, cached on-device as you browse).

## Map features

| Feature | Where |
| :--- | :--- |
| Two-finger rotate | pinch-twist gesture on the map |
| Rotate ±15° | map Menu |
| North-up lock | tap the compass pill (label flips Heading-up / North-up) |
| Compass (live orientation) | right rail (`123° N`) |
| Map dark mode | moon toggle on the right rail — independent of app theme |
| Scale bar | bottom-left of the map |
| Heading-up follow | during navigation (recenter ◎ re-engages) |
| Multiple stops | search **+ Stop**, map tap/long-press pin prompt |
| Preview fly-to | automatic when you pick a search result |
| Steps list | Menu → Steps |
| Alternative routes | Menu → Route 1/2/… |

Revisited areas keep working offline from osmdroid's tile cache. Automatic
tile *downloading* for a trip area is not built — browse the area once on
Wi-Fi if you want it cached.

## OpenStreetMap from the app

The map's **Menu** has an OpenStreetMap section. These open
[openstreetmap.org](https://www.openstreetmap.org) in your **browser** —
signing in and editing happen there, so **TVSRide never sees or stores
your OSM password**:

- **OpenStreetMap login** — sign in or create an account.
- **Add a place on OpenStreetMap** — opens the OSM editor centred on your
  pin/destination; after signing in, drop the POI (shop, fuel station,
  café…) and save it. New places you add become findable by everyone’s
  search, including this app's.
- **Edit this area on OpenStreetMap** — the editor centred where you are
  looking (fix a missing road, a wrong name).
- **Report a map problem** — starts an OSM note at the map centre.
- **Open destination on OpenStreetMap** — the destination on the OSM
  website, marker dropped.

Tips: add the place while stopped (the editor needs a calm moment and a
connection). OSM edits are public and reviewed by the community — add
facts, not opinions, and a good changeset comment helps reviewers.
