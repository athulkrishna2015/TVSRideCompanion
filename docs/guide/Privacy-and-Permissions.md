# Privacy and Permissions

The short version: **TVSRide never contacts TVS, has no account, and
uploads nothing.** Contact and call-log data used for caller display
stays on your phone. CI asserts the exact merged permission set on every
build, so what is declared here is what ships.

## Permissions, one by one

| Permission | Why | If you decline |
| :--- | :--- | :--- |
| Bluetooth scan + connect | Find and talk to the cluster. Without it nothing works. | No connection possible. |
| Location (fine + coarse) | Parked-spot pin, in-app navigation GPS. On Android < 12 it is also a Bluetooth prerequisite. | In-app map GPS and parked pin don't work; on Android 12+ scanning/connecting still does. |
| Location in background | Keeps in-app guidance alive with the screen off. Asked contextually later, never batched with the first prompt. | Screen-off guidance may freeze. |
| Post notifications (Android 13+) | The foreground-service connection notice. | The service still runs; the notice is hidden. |
| Phone state, call log, contacts, answer calls | Caller ID on the cluster (name/number rendering). | Only caller display is lost — connecting and navigation are unaffected. |
| Internet + network state | In-app map tiles, place search and routing (hosts below), and the Ko-fi widget **only** while More → Support is open. | In-app map search/routing can't fetch; everything else still works offline from cache. |
| Foreground service (+ connected-device / location types) | The ride connection must survive the screen turning off. | Not user-declinable separately; part of running the service. |
| Wake lock | Keeps brief wakeups flowing for screen-off scanning/mirroring. | Screen-off delivery may be less reliable. |
| Ignore battery optimisations | Prompted from the More keep-alive card so OEM savers don't kill the link mid-ride. | The link can be killed in the background on aggressive OEM builds. |
| Receive boot completed | Optional "resume after reboot" for the connection. | Reconnect happens next time you open the app. |
| Query all packages | Detect which maps/call apps are installed for the picker lists. | Pickers fall back to manual package entry. |
| Companion-device presence (observe / run in background / start foreground) | Optional auto-connect when the scooter appears, without opening the app. | Auto-connect only happens after you open the app. |
| Bluetooth / Bluetooth admin (Android ≤ 10 only) | Legacy equivalents of scan/connect on old Android. | — |
| Bind notification listener service | Declares the notification listener the system binds to. The actual grant is the separate **Notification access** Settings toggle below — no runtime dialog can grant it. | Mirroring does nothing until you enable it in Settings. |

There is deliberately **no `CALL_PHONE`** permission: Android restricts
it to the default dialer, and the app never places calls — it only
answers/rejects via the cluster's own call buttons on your behalf when
you press them (`ANSWER_PHONE_CALLS`).

## Notification access is not a permission dialog

Reading turn-by-turn notifications from your maps app needs the system
**Notification access** toggle (Settings → Notifications → Notification
access). Android does not let apps grant this themselves. The app links
you there from **More → Permissions** and shows whether the listener is
actually bound and receiving, not just whether the toggle is on.

## Network hosts

In-app navigation talks only to fixed public hosts, with no account and
no API key:

- Map tiles: OpenStreetMap tile servers (`tile.openstreetmap.org`)
- Place search: `nominatim.openstreetmap.org`
- Routing: `router.project-osrm.org`
- Support widget: `ko-fi.com` / `storage.ko-fi.com` — loaded only while
  the Support card is open

Nothing is sent to TVS servers, ever, and there is no analytics.

## Logs and exports

The on-device log (`files/logs/tvsride.log`) keeps full frame detail on
the phone for debugging. Anything you **export/share** is redacted
first: cluster MAC, street names, caller/message details, rider name
and parked coordinates are stripped. A shared log is therefore safe to
attach to an issue — it is not a route history or a contact list.
