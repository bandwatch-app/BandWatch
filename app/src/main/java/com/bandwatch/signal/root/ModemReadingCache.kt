package com.bandwatch.signal.root

import com.bandwatch.signal.model.RadioDetails

/**
 * Keeps the modem from being asked on every read, to save battery. A new [get] key, such as a
 * different SIM or a change in the carriers Android reports, asks it again right away.
 */
internal class ModemReadingCache(private val now: () -> Long) {
    private var key: Any? = null
    private var readAtMs = 0L
    private var readings: Map<Int, RadioDetails>? = null

    fun get(key: Any, read: () -> Map<Int, RadioDetails>): Map<Int, RadioDetails> {
        readings?.takeIf { key == this.key && now() - readAtMs < INTERVAL_MS }?.let { return it }
        return read().also {
            this.key = key
            readAtMs = now()
            readings = it
        }
    }

    companion object {
        const val INTERVAL_MS = 15_000L
    }
}
