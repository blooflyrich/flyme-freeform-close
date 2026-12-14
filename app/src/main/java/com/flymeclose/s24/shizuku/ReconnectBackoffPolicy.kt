package com.flymeclose.s24.shizuku

/**
 * Computes bounded exponential/stepped reconnect delays for UserService auto-recovery.
 */
class ReconnectBackoffPolicy(
    private val delaysMs: LongArray = DEFAULT_DELAYS_MS
) {
    private var attempts: Int = 0

    @Synchronized
    fun nextDelayMs(): Long? {
        if (attempts >= delaysMs.size) {
            return null
        }
        val delay = delaysMs[attempts]
        attempts++
        return delay
    }

    @Synchronized
    fun reset() {
        attempts = 0
    }

    @Synchronized
    fun attemptCount(): Int = attempts

    companion object {
        val DEFAULT_DELAYS_MS = longArrayOf(1000L, 2000L, 5000L, 10000L, 15000L)
    }
}
