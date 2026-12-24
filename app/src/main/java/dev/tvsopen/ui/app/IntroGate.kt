package dev.tvsopen.ui.app

/**
 * Pure gate for the first-run intro screen.
 *
 * The intro explains permissions, pair mode and the log before the
 * permission prompts, so both halves are required: the rider is on their
 * first run (permission coordinator's flag) and has not already completed
 * or skipped the intro. Existing installs have `isFirstRun = false`, so
 * they never see it on upgrade; a fresh install whose process died while
 * the intro was showing sees it again, because [introSeen] is only
 * recorded when the rider dismisses it.
 */
internal object IntroGate {

    fun shouldShow(introSeen: Boolean, isFirstRun: Boolean): Boolean =
        isFirstRun && !introSeen
}
