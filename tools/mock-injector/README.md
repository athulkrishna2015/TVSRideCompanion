# Mock-location injector (hidden APIs)

Device-side injector that replays a GPX track into Android's `gps` test
provider **with speed and bearing**, for capture work against third-party
apps on a scooter-less bench. Built 2026-12-17 during the official-app
capture round 2 (`live-captures/2026-12-16/official-capture-r2/`).

## Why

`cmd location providers set-test-provider-location` accepts only
`--location` and `--accuracy` on this build (Android 14, Realme): every
`--speed`/`--bearing` spelling is rejected as an unknown option, so fixes
pushed that way always carry speed 0. This injector sets full `Location`
objects through the hidden `ILocationManager.setTestProviderLocation`
binder API via reflection (`Inject.java`), because that class is not in
the public SDK stub jar.

## Build and run

```bash
# once: test provider + permissions
adb shell cmd location providers add-test-provider gps --supportsSpeed --supportsBearing
adb shell cmd location providers set-test-provider-enabled gps true
adb shell appops set 2000 android:mock_location allow

# compile (d8 in older build-tools rejects class files newer than v52,
# hence --release 8)
javac --release 8 -cp ~/Android/Sdk/platforms/android-34/android.jar \
    -d classes Inject.java
<build-tools>/d8 --output dexout classes/Inject.class
(cd dexout && zip ../inject.jar classes.dex)

python3 make-fixes.py TRACK.gpx fixes.txt
adb push inject.jar /data/local/tmp/inject.jar
adb push fixes.txt  /data/local/tmp/fixes.txt
adb shell app_process -cp /data/local/tmp/inject.jar / Inject \
    /data/local/tmp/fixes.txt
```

Verify with `adb shell dumpsys location`: the gps line should show
`vel=<speed> bear=<deg>`.

## Hidden-API notes (the parts that cost time)

- `android.os.ServiceManager` and `android.location.ILocationManager`
  are hidden; both are reached purely by reflection. The setter's
  signature varies by version — API 34 here is
  `setTestProviderLocation(String provider, Location loc,
  String packageName, String attributionTag)`. The code finds it by name
  and fills trailing String parameters reflectively.
- **`packageName` must be non-null.** Passing null makes the service
  throw `NullPointerException` from
  `CallerIdentity.<init>(..., requireNonNull(packageName))`, surfaced
  client-side as `InvocationTargetException` with the remote stack in
  the cause. `attributionTag` may be null.
- Passing another app's package name (tried: the designated mock app
  `su.mya.mocklock`, and `com.tvsm.connect` itself) is accepted, but the
  binder uid stays shell (2000). It did **not** change downstream
  behaviour for the consumer below.
- `Location.setMock(false)` is public API but the location service
  re-marks test-provider deliveries `mock=true` regardless (visible in
  dumpsys). There is no supported way to inject a non-mock fix.
- stdin is not forwarded through `adb shell app_process`, which is why
  the fix list is a file the Java side reads and sleeps over, not a pipe.

## What it proved (2026-12-17, RMX3312)

- **Google Maps follows these fixes.** Blue dot and bearing cone track
  the replayed route along the roads.
- **Mappls (TVS Connect's in-app nav) ignores mock locations entirely.**
  Verified under every variant tried: speedless shell fixes;
  speed+bearing fixes; fixes attributed to the designated mock package
  and to `com.tvsm.connect` itself; teleports mid-navigation;
  exit-and-restart reseeding; re-searching the destination after a
  teleport. The arrow, banner ("Continue straight 39 m", 0 km/h) and
  route origin stay frozen at the real last-known location, and fresh
  route previews keep routing from that same origin (4.94 km every
  time). The SDK presumably drops `isMock()` fixes in its location
  engine. Consequence: an official-app countdown-to-zero/arrival
  capture cannot be produced with mock GPS on this device; rounds 1–2
  captured everything a frozen first manoeuvre emits (connect
  sequence, nav-start `Assist On` loop, blank-then-real control frames,
  keepalive cadence) and no more.
- **GPX Mock Location (`su.mya.mocklock` 0.2.3) does not rescue this:**
  pulled from the tablet and installed on the phone, its picker returns
  both GPX variants tried but its parser fails with the identical
  `Unexpected token (position:TEXT DtbsxbUYAEItejIQ...@1:37)` — the
  stream it reads is not the file picked (same token for two different
  files; the files are byte-identical on device, md5-verified). It
  worked on the tablet against Google Maps (2026-12-13), so this is a
  device/DocumentsUI-specific failure, not a format problem.
- **Tablet (SM-T220, Android 14 / OneUI): mock works, with two conditions**
  (2026-12-17, v4.1.8 smoke test). With `mock_location_app` still set to
  `su.mya.mocklock`, the shell injector's test provider was removed ~1 s
  after fix #1 once a location client started — fix #2 then fails with
  "gps provider is not a test provider". Setting
  `mock_location_app=com.android.shell` **and** starting the injector only
  after Google Maps was already navigating kept the override for a
  sustained replay: Maps' bearing and speed followed the fixes and the
  mirrored turn countdown reached the cluster (2500 m → 2100 m). Restore
  `mock_location_app` to its previous value afterwards. Screen-off on this
  tablet did **not** stop Maps notifications: across 45 s dark, fresh
  "nav step mirrored" events kept arriving in our listener and the
  countdown kept decreasing — the lockscreen behaviour reported on the
  phone (RMX3312) did not reproduce here.

## Byte 14 of the nav control frame (round-2 finding)

Round 1 suggested byte 14 = 1 iff a real distance is sent. Round 2
(all 2485 active frames, distance 50 m) carries **5**. Same app
version, so byte 14 is a quantity, not a flag — next-to-next
instruction distance (in km or 100 m units) is the leading candidate.
The vendor 8.14.1 builder writes 0 there (smali in
`BleNavigationSendData$Companion.byteArrayForIceBikeNavigation`: the
byte-14 array is a literal `[0]`), and the cluster renders distance +
pictogram identically for 0, 1 and 5 (hardware-verified across our
builds). Our app keeps writing 1 while navigating; the simulator
decoder no longer flags other values.
