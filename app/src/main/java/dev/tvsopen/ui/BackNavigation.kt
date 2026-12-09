package dev.tvsopen.ui

/** What a system Back press should do, given where the rider is. */
internal enum class BackAction { CLOSE_SCAN, GO_HOME, ASK_EXIT }

/**
 * The Back decision, kept out of the composable so it can be tested on the JVM.
 *
 * Back never exits on its own: from Home it only opens the exit dialog, and the
 * dialog consumes the next Back to dismiss itself. Rapid presses therefore
 * cycle Home and dialog and cannot stop the ride service by accident.
 */
internal object BackNavigation {
    /** Must match the first item of the bottom bar in `AppRoot`. */
    const val HOME_TAB = 0

    fun decide(scanning: Boolean, tab: Int): BackAction = when {
        scanning -> BackAction.CLOSE_SCAN
        tab != HOME_TAB -> BackAction.GO_HOME
        else -> BackAction.ASK_EXIT
    }
}
