// Device-side mock-location injector (hidden APIs, reflection only).
//
// Why this exists: `cmd location providers set-test-provider-location`
// accepts only --location/--accuracy on this build (Android 14, Realme),
// so fixes pushed through the shell command always carry speed 0 and no
// bearing. Some consumers gate on those fields; this injector sets full
// Location objects (speed + bearing) through the hidden
// ILocationManager.setTestProviderLocation binder API instead.
//
// Build (host, Android SDK present):
//   javac --release 8 -cp ~/Android/Sdk/platforms/android-34/android.jar \
//       -d classes Inject.java
//   <build-tools>/d8 --output dexout classes/Inject.class
//   (cd dexout && zip ../inject.jar classes.dex)
//   adb push inject.jar /data/local/tmp/inject.jar
//   adb push fixes.txt  /data/local/tmp/fixes.txt
//   adb shell app_process -cp /data/local/tmp/inject.jar / Inject \
//       /data/local/tmp/fixes.txt [packageName]
//
// fixes.txt line format: lat lon speedMps bearingDeg delayMsBeforeThisFix
// (generate with make-fixes.py from a GPX track).
//
// The optional second argument is the packageName passed to
// setTestProviderLocation(provider, location, packageName, attributionTag).
// It MUST be non-null: the service builds a CallerIdentity from it and
// throws NullPointerException on null (the attributionTag may be null).
// Default is com.android.shell (the uid this process runs as). Passing
// another app's name is accepted by the service but does not change the
// binder uid; see README.md for what that does and does not buy you.
//
// The gps test provider must already exist:
//   adb shell cmd location providers add-test-provider gps \
//       --supportsSpeed --supportsBearing
//   adb shell cmd location providers set-test-provider-enabled gps true
// and mock locations must be allowed for the shell uid:
//   adb shell appops set 2000 android:mock_location allow

import android.location.Location;
import android.location.LocationManager;
import android.os.IBinder;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.FileReader;
import java.lang.reflect.Method;

public class Inject {
    public static void main(String[] args) throws Exception {
        String packageName = args.length > 1 ? args[1] : "com.android.shell";

        // app_process has no Context: go through the location binder directly.
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "location");
        Class<?> stubCls = Class.forName("android.location.ILocationManager$Stub");
        Method asInterface = stubCls.getMethod("asInterface", IBinder.class);
        Object iloc = asInterface.invoke(null, binder);

        // Hidden-API signature varies by Android version, e.g. API 34:
        // setTestProviderLocation(String, Location, String, String).
        Method setter = null;
        for (Method m : iloc.getClass().getMethods()) {
            if (m.getName().equals("setTestProviderLocation")) { setter = m; break; }
        }
        System.out.println("setter=" + setter);
        Class<?>[] pts = setter.getParameterTypes();

        BufferedReader br = new BufferedReader(new FileReader(args[0]));
        String line;
        int n = 0;
        while ((line = br.readLine()) != null) {
            String[] p = line.trim().split("\\s+");
            if (p.length < 5) continue;
            long delay = Long.parseLong(p[4]);
            if (delay > 0) Thread.sleep(delay);
            Location loc = new Location(LocationManager.GPS_PROVIDER);
            loc.setLatitude(Double.parseDouble(p[0]));
            loc.setLongitude(Double.parseDouble(p[1]));
            loc.setAccuracy(5f);
            loc.setSpeed(Float.parseFloat(p[2]));
            loc.setBearing(Float.parseFloat(p[3]));
            // The service re-marks test-provider locations mock=true on
            // delivery regardless of this call; kept to document that it
            // was tried (2026-12-17) and made no difference downstream.
            loc.setMock(false);
            loc.setTime(System.currentTimeMillis());
            loc.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
            Object[] callArgs = new Object[pts.length];
            callArgs[0] = LocationManager.GPS_PROVIDER;
            callArgs[1] = loc;
            if (pts.length > 2) callArgs[2] = packageName;
            if (pts.length > 3) callArgs[3] = null; // attributionTag
            try {
                setter.invoke(iloc, callArgs);
            } catch (Throwable e) {
                System.out.println("SETTER FAILED: " + e);
                if (e.getCause() != null) System.out.println("cause: " + e.getCause());
                e.printStackTrace(System.out);
                System.out.flush();
                return;
            }
            n++;
            if (n <= 3 || n % 25 == 0) {
                System.out.println("fix#" + n + " " + p[0] + "," + p[1]
                        + " v=" + p[2] + " b=" + p[3]);
                System.out.flush();
            }
        }
        System.out.println("DONE fixes=" + n);
        System.out.flush();
    }
}
