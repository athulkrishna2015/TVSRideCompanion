package dev.tvsopen.nav

/**
 * Decides whether a quiet period really means navigation ended.
 *
 * A maps app that is backgrounded — the rider opening the camera is enough —
 * can stop reposting its notification for minutes while the route is still
 * live and the cluster should keep showing the last turn. Silence alone must
 * therefore never clear the HUD; the ongoing notification is the authority.
 */
internal object NavWatchdogPolicy {
    fun shouldClear(
        hudActive: Boolean,
        quietMs: Long,
        staleAfterMs: Long,
        navStillLive: Boolean,
    ): Boolean = hudActive && quietMs >= staleAfterMs && !navStillLive

    /**
     * Whether one ongoing notification counts as a live navigation post.
     *
     * Google Maps often leaves `category` null and marks the route only by
     * its `navigation` channel id, so category alone is too strict: it read
     * a live route as ended and the watchdog blanked the cluster after 60 s.
     * Any one of the three markers is enough, on an ongoing notification.
     */
    fun isLiveNavNotification(
        ongoing: Boolean,
        category: String?,
        channelId: String?,
        hasNavExtras: Boolean,
    ): Boolean = ongoing && (
        category == "navigation" ||
            channelId?.contains("navigation", ignoreCase = true) == true ||
            hasNavExtras
        )
}
