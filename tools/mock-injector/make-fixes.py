#!/usr/bin/env python3
"""GPX track -> fixes.txt for the Inject app_process program.

Usage: make-fixes.py TRACK.gpx FIXES.txt

Each output line: lat lon speedMps bearingDeg delayMsBeforeThisFix
Speed and bearing are derived from consecutive track points (haversine
distance over the GPX timestamps). First fix has delay 0.
"""

import math
import re
import sys
from datetime import datetime, timezone


def parse_ts(s: str) -> float:
    return datetime.strptime(s, "%Y-%m-%dT%H:%M:%SZ").replace(
        tzinfo=timezone.utc).timestamp()


def haversine_m(a, b) -> float:
    r = 6371000.0
    p1, p2 = math.radians(a[0]), math.radians(b[0])
    dp = math.radians(b[0] - a[0])
    dl = math.radians(b[1] - a[1])
    h = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(math.sqrt(h))


def bearing_deg(a, b) -> float:
    y = math.sin(math.radians(b[1] - a[1])) * math.cos(math.radians(b[0]))
    x = (math.cos(math.radians(a[0])) * math.sin(math.radians(b[0]))
         - math.sin(math.radians(a[0])) * math.cos(math.radians(b[0]))
         * math.cos(math.radians(b[1] - a[1])))
    return (math.degrees(math.atan2(y, x)) + 360) % 360


def main() -> None:
    if len(sys.argv) != 3:
        sys.exit("usage: make-fixes.py TRACK.gpx FIXES.txt")
    text = open(sys.argv[1]).read()
    pts = [(float(a), float(b), c) for a, b, c in
           re.findall(r'lat="([\d.-]+)" lon="([\d.-]+)"><time>([^<]+)</time>', text)]
    if len(pts) < 2:
        sys.exit("no track points found (expected inline <time> after lat/lon)")

    lines = []
    for i, (lat, lon, ts) in enumerate(pts):
        if i == 0:
            delay_ms, speed, brg = 0, 8.0, 0.0
        else:
            dt = parse_ts(ts) - parse_ts(pts[i - 1][2])
            dist = haversine_m(pts[i - 1][:2], (lat, lon))
            delay_ms = int(dt * 1000)
            speed = dist / dt if dt else 8.0
            brg = bearing_deg(pts[i - 1][:2], (lat, lon))
        lines.append(f"{lat:.6f} {lon:.6f} {speed:.2f} {brg:.1f} {delay_ms}")

    open(sys.argv[2], "w").write("\n".join(lines) + "\n")
    print(f"fixes={len(lines)} -> {sys.argv[2]}")


if __name__ == "__main__":
    main()
