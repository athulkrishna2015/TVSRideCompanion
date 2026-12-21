# Known issues awaiting hardware or an owner decision

Found by reading the code on 2026-12-14. **None has been reproduced.** Each one
changes what the cluster receives or shows, or how the phone acts on a cluster
button, so none should be changed without a live cluster or the owner's say-so.
Line references re-checked 2026-12-21 against commit `cea1c58`; the behaviour
descriptions were not re-verified.

## Bluetooth link

- **Back-to-back writes still do not wait for completion,** but a write the
  stack reports busy is now retried (up to 5 times, 15 ms apart) instead of
  dropped, and logged as `stack busy`. Against the simulator this recovered
  every busy write seen; a real cluster has not been checked yet.
- **Reconnect limit can be bypassed.** `reconnectAttempt` resets on `CONNECTED`
  (`LinkController.kt:323`), which is published at GATT connect, before service
  discovery. A cluster that connects and then fails discovery is retried
  indefinitely.
- **Fixed 2026-12-15, checked against the simulator only:**
  - **A waiting reconnect could not be cancelled.** It cleared its own handle as
    its wait began. Picking another cluster during the wait was then switched
    back when the old retry fired, a disconnect left the retry running, and a
    connect timeout started a second retry chain. The handle now stays until
    the retry fires.
  - **The first write raced the notification subscription.** A frame sent
    while the descriptor write was pending (usually the rider name) was
    answered busy and lost without a log line. Writes now wait for the
    subscription to finish, and a failed rider-name write is logged.

## Cluster buttons

- **"Reject" answers a ringing call when call control is unavailable.**
  Since #11, `CallButtons.handle` (`ClusterButtons.kt:92-103`, as of
  `bf0507f`) ends the call through `TelecomManager.endCall` when
  `ANSWER_PHONE_CALLS` is granted. It falls back to a headset-hook press in
  three cases: the permission was declined, the phone runs Android 8.x
  (`endCall` needs API 28; the app supports API 26), or the telecom call throws.
  The dialer treats hook as answer-then-hang-up, so on a ringing call Reject
  answers. Doing nothing in that case may be the better behaviour; that is an
  owner decision.

## Navigation frames

- **One-row models get the control frame every 3 s, not 1.5 s.** The loop
  delay uses the text-swap interval when the
  driver is not two-row (`NavigationBridge.kt:260`); the class KDoc says 1.5 s.
- **`ManeuverResolver` rule order** (`Pictogram.kt:202`, `ManeuverResolver`): bare `left`,
  `right` and `exit` rules run before the `head <compass>` rules, so "Head
  north on Exit Rd" resolves to the exit pictogram. `earlier` maps to exit and
  `merge` to right-at-junction.
- **OSRM `continue` ignores its modifier** (`OsrmRoute.kt:166`): a "continue
  left" step shows the straight arrow. Roundabout exit numbers are not used.
- **`distanceFromProgress` treats progress units as metres**
  (`NavParsing.kt:108`). Nothing guarantees a maps app uses metres there.

## Text sent to the cluster

- **Emoji runs are not collapsed.** The comment in `PacketBuilder.sanitize`
  says a run becomes one `X`; the pattern (`PacketBuilder.kt:316`,
  `EMOJI_OR_SYMBOL`) has no quantifier, so a multi-codepoint emoji becomes
  several.
- **Truncate, then trim.** `sanitize` (`PacketBuilder.kt:234`) takes 17
  characters and then trims, so a space at the boundary costs a column.
- **`fitStreet` strips every non-ASCII letter and ignores `max`**
  (`NavShortCodes.kt:42`): a name like "José" becomes "Jos". `streetLine` then
  runs the instruction compressor over the place name, dropping "in", "the",
  "a", "at".
- **Brightness frame year byte** is `YEAR and 0xFF` (`ClusterFrames.kt:168`;
  2026 gives `0xEA`), where the keepalive uses `% 100`. May be faithful to the
  vendor app.

## Phone-side state

- **Thermal and low-fuel alerts clear only on reconnect** (`Session.kt`).
- **A stale ride found at start is closed at "now" and left out of totals**
  (`RideLog.kt:99`, `RideLog.start`).
