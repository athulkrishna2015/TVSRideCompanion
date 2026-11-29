package dev.tvsopen.transport

/** Routes a completed permission prompt to the operation that requested it. */
internal object PermissionContinuation {
    fun consume(granted: Boolean, continuation: (() -> Unit)?): Boolean {
        if (continuation == null) return false
        if (granted) continuation()
        return true
    }
}
