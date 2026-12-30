# Getting Started

## Install

**Automatic updates:** tap [Add TVSRide to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22dev.tvsopen%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fathulkrishna2015%2FTVSRideCompanion%22%2C%22author%22%3A%22athulkrishna2015%22%2C%22name%22%3A%22TVSRide%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Afalse%2C%5C%22fallbackToOlderReleases%5C%22%3Atrue%2C%5C%22filterReleaseTitlesByRegEx%5C%22%3A%5C%22%5C%22%2C%5C%22sortMethodChoice%5C%22%3A%5C%22date%5C%22%2C%5C%22versionExtractionRegEx%5C%22%3A%5C%22%5C%5C%5C%5Cd%2B%5C%5C%5C%5C.%5C%5C%5C%5Cd%2B%5C%5C%5C%5C.%5C%5C%5C%5Cd%2B%5C%22%2C%5C%22matchGroupToUse%5C%22%3A%5C%22%5C%22%2C%5C%22autoApkFilterByArch%5C%22%3Atrue%7D%22%7D) on your
phone. [Obtainium](https://github.com/ImranR98/Obtainium) will track this repository's GitHub releases, notify you of
new versions, and install updates (picking the APK for your phone's CPU).

Or download the latest APK manually from the
[Releases page](https://github.com/athulkrishna2015/TVSRideCompanion/releases/latest)
and install it on the phone you ride with:

```bash
adb install -r TVSRide-v<version>.apk
# or open the APK on the phone and tap Install
```

Development builds (every push) are attached as the **`apk`** artifact on
the [*Build, test and release* workflow runs](https://github.com/athulkrishna2015/TVSRideCompanion/actions/workflows/android.yml).

## First launch

Before any prompt, a short intro screen explains the three things
first-time riders trip over: why permissions are asked, how to put the
scooter into BT pair mode, and where the log lives if something fails.
Tap **Continue** and the permission sequence starts. You can re-open
the intro any time from **More → Help**.

The app then asks for its permissions **up front, in one sequence**:

- Bluetooth (scan + connect) — without it, nothing works.
- Precise location (coarse + fine as a pair on Android 12+) — needed for
  the in-app map's GPS and for "last parked" on older Android versions.
- Notification posting (Android 13+) — for the connection notice.
- Caller-ID permissions (phone state, contacts, call log) — optional;
  declining them only turns off call mirroring, never blocks connection.

**Notification access** (so the app can read turn-by-turn notifications
from your maps app) is a separate system Settings toggle that no app can
grant itself. On first run the app points you there; you can also open it
any time from **More → Permissions**. Maps mirroring does nothing until
this is on — the app shows whether the listener is actually receiving.

Background ("Allow all the time") location is asked for **later, on the
map screen**, only after foreground location exists — Android ignores it
when batched with the foreground ask. It keeps guidance running with the
screen off.

### If the connection or mirroring drops in the background (OEM battery savers)

Some Android skins kill background Bluetooth services and notification
listeners aggressively. The app works either way once foregrounded, but
for screen-off riding on those devices:

- **Samsung One UI:** Apps → TVSRide → Battery → **Unrestricted**.
  Also re-check Notification access stayed on after updates.
- **Xiaomi / Redmi / POCO (MIUI / HyperOS):** enable **Auto-start** for
  TVSRide and set its Battery saver to **No restrictions**
  (App info → Battery).
- **Realme UI / Oppo ColorOS:** allow **auto-launch / background
  activity** for TVSRide in App management, with battery set to
  **No restrictions**.

Menu names vary by version. In-app shortcut: the **More → Keep the
connection alive** card links to battery settings and shows whether
optimisation is exempted.

## Connecting to your scooter

1. Ignition on, cluster awake.
2. Put the cluster in pair mode: hold the **MODE** button for about
   5 seconds until the cluster screen reads **BT Pair**. Pair mode is a
   state on the scooter — the phone cannot enter it for you, and the
   steps below only work while the cluster shows it. (Disconnecting and
   reconnecting the battery also forces pair mode.)
3. **More → Connection → Scan** (or the Connect card on Home).
4. The cluster appears by its advertised name (`TVSBT…`). Leave
   **Only SmartXonnect** off — the cluster advertises no service UUID, so
   a filtered scan finds nothing.
5. Tap the device. If the model guess looks wrong, pick your model
   (Ntorq 125 is the default); your choice is remembered per scooter.
6. First time only: tap **Pair with this scooter**, then **Connect**.
   If pairing fails, the card on the Scan screen shows a one-line
   reason — note it down for a bug report (see
   [Troubleshooting](Troubleshooting)).
7. The app connects and remembers the address. From then on it
   **reconnects directly on launch** without scanning.

## No scooter handy? Test with the simulator

The independent [ntorq-console](https://github.com/athulkrishna2015/ntorq-console)
project is a digital clone of the cluster — the same name, the same
Bluetooth service, the same frames:

```bash
git clone https://github.com/athulkrishna2015/ntorq-console.git
cd ntorq-console && python3 -m ntorq.cli serve --ble
```

The app needs no changes to connect to it. See the repository's
`docs/SIMULATOR.md` for details and caveats.
