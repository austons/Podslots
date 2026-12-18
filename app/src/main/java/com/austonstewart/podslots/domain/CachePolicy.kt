package com.austonstewart.podslots.domain

/**
 * Cache accounting and eviction ordering (PRD §5.9 DC-4/DC-5). Pure Kotlin — unit-testable.
 */
data class CacheEntry(
    val id: Long,
    val fileSizeBytes: Long,
    val downloadedAt: Long,
    /** Completed episodes (≥90% played) — first eviction tier. */
    val completed: Boolean,
    /** Saved playback position; >0 with !completed means partially played. */
    val positionMs: Long,
)

object CachePolicy {

    /** Byte math helpers: MiB limits stay integer-safe. */
    fun bytesFromMiB(mib: Long): Long = mib * 1024L * 1024L

    /**
     * Eviction order (DC-4):
     * 1. completed episodes (≥90% played)
     * 2. partially played episodes (saved position >0, not completed)
     * 3. oldest unplayed
     * Within each tier, oldest-downloaded first.
     */
    fun evictionOrder(entries: List<CacheEntry>): List<Long> {
        data class Keyed(val tier: Int, val downloadedAt: Long, val index: Int, val id: Long)
        return entries
            .mapIndexed { index, entry ->
                val tier = when {
                    entry.completed -> 0
                    entry.positionMs > 0 -> 1
                    else -> 2
                }
                Keyed(tier, entry.downloadedAt, index, entry.id)
            }
            .sortedWith(compareBy({ it.tier }, { it.downloadedAt }))
            .map { it.id }
    }

    /**
     * Which episodes to evict so that the currently downloaded bytes plus [incomingBytes]
     * fit within [limitBytes]. Never returns an entry whose id equals [protectId].
     */
    fun planEviction(
        entries: List<CacheEntry>,
        incomingBytes: Long,
        limitBytes: Long,
        protectId: Long = -1L,
    ): List<Long> {
        var free = limitBytes - entries.sumOf { it.fileSizeBytes }
        if (incomingBytes <= free) return emptyList()
        val toEvict = ArrayList<Long>()
        for (id in evictionOrder(entries)) {
            if (id == protectId) continue
            val entry = entries.first { it.id == id }
            toEvict.add(id)
            free += entry.fileSizeBytes
            if (incomingBytes <= free) break
        }
        return toEvict
    }

    /**
     * DC-5: a single episode that exceeds the entire cache limit can never fit.
     */
    fun isOversized(fileSizeBytes: Long, limitBytes: Long): Boolean = fileSizeBytes > limitBytes

    /**
     * Completed rule (PRD §3): playback reached ≥90% of duration or the natural end.
     * Integer-safe: positionMs ≥ durationSec × 900.
     */
    fun isCompleted(positionMs: Long, durationSec: Long, reachedNaturalEnd: Boolean): Boolean =
        reachedNaturalEnd || (durationSec > 0 && positionMs >= durationSec * 900)
}
