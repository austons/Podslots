package com.austonstewart.podslots

import com.austonstewart.podslots.domain.CacheEntry
import com.austonstewart.podslots.domain.CachePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for cache eviction ordering and the completion rule (PRD §5.9 DC-4/DC-5, §3). */
class CachePolicyTest {

    private fun entry(
        id: Long,
        sizeBytes: Long = 10 * 1024 * 1024L,
        downloadedAt: Long = 0,
        completed: Boolean = false,
        positionMs: Long = 0,
    ) = CacheEntry(id, sizeBytes, downloadedAt, completed, positionMs)

    @Test
    fun `eviction tiers completed then partially played then unplayed`() {
        val entries = listOf(
            entry(1, downloadedAt = 100), // unplayed
            entry(2, downloadedAt = 200, positionMs = 60_000), // partial
            entry(3, downloadedAt = 300, completed = true), // completed
        )
        assertEquals(listOf(3L, 2L, 1L), CachePolicy.evictionOrder(entries))
    }

    @Test
    fun `within a tier oldest-downloaded evicts first`() {
        val entries = listOf(
            entry(1, downloadedAt = 900),
            entry(2, downloadedAt = 100),
            entry(3, downloadedAt = 500),
        )
        assertEquals(listOf(2L, 3L, 1L), CachePolicy.evictionOrder(entries))
    }

    @Test
    fun `planEviction evicts only what is needed`() {
        // Two 10 MiB entries (20 used), limit 24 MiB, incoming 6 MiB → need to free 2 MiB
        // → evict the highest-tier (completed) one.
        val entries = listOf(
            entry(1, sizeBytes = 10L * 1024 * 1024, downloadedAt = 100),
            entry(2, sizeBytes = 10L * 1024 * 1024, downloadedAt = 200, completed = true),
        )
        val plan = CachePolicy.planEviction(entries, 6L * 1024 * 1024, CachePolicy.bytesFromMiB(24))
        assertEquals(listOf(2L), plan)
    }

    @Test
    fun `planEviction no-op when space is available`() {
        val entries = listOf(entry(1, sizeBytes = 4L * 1024 * 1024))
        val plan = CachePolicy.planEviction(entries, 4L * 1024 * 1024, CachePolicy.bytesFromMiB(16))
        assertTrue(plan.isEmpty())
    }

    @Test
    fun `planEviction protects the episode being downloaded`() {
        val entries = listOf(entry(1, downloadedAt = 100))
        val incoming = 10L * 1024 * 1024
        val plan = CachePolicy.planEviction(
            entries,
            incoming,
            CachePolicy.bytesFromMiB(16),
            protectId = 1L,
        )
        assertTrue(plan.isEmpty())
    }

    @Test
    fun `oversized detection`() {
        assertTrue(CachePolicy.isOversized(CachePolicy.bytesFromMiB(300), CachePolicy.bytesFromMiB(256)))
        assertFalse(CachePolicy.isOversized(CachePolicy.bytesFromMiB(256), CachePolicy.bytesFromMiB(256)))
    }

    @Test
    fun `completion at exactly 90 percent`() {
        // 60 min = 3600 s → 90% = 3240 s = 194_400_000 ms
        assertTrue(CachePolicy.isCompleted(3240_000L, 3600, reachedNaturalEnd = false))
        assertFalse(CachePolicy.isCompleted(3239_999L, 3600, reachedNaturalEnd = false))
        assertTrue(CachePolicy.isCompleted(0, 3600, reachedNaturalEnd = true))
        assertFalse(CachePolicy.isCompleted(0, 0, reachedNaturalEnd = false))
    }
}
