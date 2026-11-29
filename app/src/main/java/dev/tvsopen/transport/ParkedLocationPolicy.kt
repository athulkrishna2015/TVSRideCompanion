package dev.tvsopen.transport

/** Pure policy for accepting a cached location as a parked-place fix. */
internal object ParkedLocationPolicy {
    const val MAX_AGE_MS = 30 * 60 * 1000L

    fun isRecent(locationTimeMillis: Long, nowMillis: Long): Boolean =
        locationTimeMillis > 0L && nowMillis >= locationTimeMillis &&
            nowMillis - locationTimeMillis <= MAX_AGE_MS
}
