package com.bandwatch.signal.root

import org.junit.Assert.assertEquals
import org.junit.Test

class ModemReadingCacheTest {
    @Test
    fun asksTheModemAgainOnlyAfterTheIntervalOrAChange() {
        var now = 0L
        var reads = 0
        val cache = ModemReadingCache { now }
        fun get(key: String) = cache.get(key) { reads++; emptyMap() }

        get("band 2")
        now = ModemReadingCache.INTERVAL_MS - 1
        get("band 2")
        assertEquals(1, reads)
        get("band 66")
        assertEquals(2, reads)
        now += ModemReadingCache.INTERVAL_MS
        get("band 66")
        assertEquals(3, reads)
    }
}
