package com.bandwatch.signal.model

/**
 * Remembers carriers that dropped off the list while the phone stayed on the same main cell.
 * Samsungs stop listing the extra 4G carriers once 5G connects, whether or not they are still in use.
 */
class RecentCarriers(private val keepMs: Long = 10 * 60_000L) {

    /** Two carriers can share a band and width, so [copy] counts them. */
    private data class Key(val tech: NetworkTech, val band: Int, val widthKhz: Int?, val copy: Int)

    private class Seen(val channel: RadioChannel, val atMs: Long)

    private var cell: Any? = null
    private val seen = linkedMapOf<Key, Seen>()

    @Synchronized
    fun addTo(snapshot: CellularSnapshot, nowMs: Long): CellularSnapshot {
        val main = snapshot.primaryCell
        val currentCell = main?.let { listOf(snapshot.activeSubId, snapshot.plmn, it.cellId, it.channelNumber, it.pci) }
        if (currentCell != cell) {
            cell = currentCell
            seen.clear()
        }
        if (currentCell == null || snapshot.channels.isEmpty()) return snapshot

        val active = keysOf(snapshot.channels)
        active.forEach { (key, channel) -> seen[key] = Seen(channel, nowMs) }
        seen.values.removeAll { nowMs - it.atMs > keepMs }
        return snapshot.copy(recentChannels = seen.filterKeys { it !in active }.values.map { it.channel })
    }

    private fun keysOf(channels: List<RadioChannel>): Map<Key, RadioChannel> {
        val counts = mutableMapOf<Key, Int>()
        return channels.filter { it.bandNumber != null }.associateBy { channel ->
            val first = Key(channel.tech, channel.bandNumber ?: 0, channel.widthKhz, 0)
            val copy = counts.getOrDefault(first, 0)
            counts[first] = copy + 1
            first.copy(copy = copy)
        }
    }
}
