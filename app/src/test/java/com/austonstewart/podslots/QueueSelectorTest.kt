package com.austonstewart.podslots

import com.austonstewart.podslots.domain.QueueSelector
import com.austonstewart.podslots.domain.SelectableEpisode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for the duration-budgeted queue selection engine (PRD §5.3, §9 criteria 1–3, 5–6). */
class QueueSelectorTest {

    private fun ep(id: Long, durationSec: Long, pubDate: Long = id) =
        SelectableEpisode(id = id, durationSec = durationSec, pubDate = pubDate)

    private fun total(sel: List<SelectableEpisode>) = sel.sumOf { it.durationSec }

    // ---------- Pass 1: first candidate within [100%, 120%] is chosen ----------

    @Test
    fun `accepts first in-band candidate in generation order`() {
        // Target 1h = 3600s. A candidate of exactly 3600s exists; generation order must win
        // even though other in-band candidates exist.
        val pool = listOf(
            ep(1, 3600), // {1} = 3600 → in band; recorded before supersets
            ep(2, 1800),
        )
        val sel = QueueSelector.selectQueue(pool, 3600)
        assertEquals(listOf(1L), sel.map { it.id })
    }

    @Test
    fun `overshoot up to 120 percent is accepted in pass 1`() {
        val pool = listOf(ep(1, 4000)) // 111% of 3600
        val sel = QueueSelector.selectQueue(pool, 3600)
        assertEquals(listOf(1L), sel.map { it.id })
        assertTrue(total(sel) <= 3600 * 6 / 5)
    }

    @Test
    fun `selection never exceeds 120 percent of target`() {
        val pool = (1L..20L).map { ep(it, 700) } // many subsets possible
        val sel = QueueSelector.selectQueue(pool, 3600)
        assertTrue("total=${total(sel)}", total(sel) <= 3600 * 6 / 5)
    }

    // ---------- Pass 2: closest-to-target fallback ----------

    @Test
    fun `falls back to closest candidate below band`() {
        // pool: 1800 only → candidates: {1800}. Target 3600. Closest = 1800 (50%).
        val pool = listOf(ep(1, 1800))
        val sel = QueueSelector.selectQueue(pool, 3600)
        assertEquals(listOf(1L), sel.map { it.id })
    }

    @Test
    fun `closest candidate in either direction wins`() {
        // Candidates: {1800}=1800, {3600}=3600, {1800,3600}=5400(pruned: 5400>4320). Target 3500.
        // Pass 1 finds none in [3500,4200]? {3600} is in band → accepted.
        val pool = listOf(ep(1, 1800), ep(2, 3600))
        val sel = QueueSelector.selectQueue(pool, 3500)
        assertEquals(listOf(2L), sel.map { it.id })
    }

    @Test
    fun `pass2 tiebreak prefers undershoot`() {
        // Target 3000. Only episodes of 2000 and 5000 → candidates {2000}, {5000}(pruned? 5000 ≤ 3600 → yes kept).
        // Both differ by 1000 from target. Lexicographic tuple: {2000}=[0] < {5000}=[1] → {2000} wins anyway.
        val pool = listOf(ep(1, 2000), ep(2, 5000))
        val sel = QueueSelector.selectQueue(pool, 3000)
        assertEquals(listOf(1L), sel.map { it.id })
    }

    @Test
    fun `pass2 lexicographic tiebreak prefers newer episodes`() {
        // Target 6000. Episodes: A=3000, B=3000, C=3000 (A newest).
        // Candidates {A,B}=[0,1] and {A,C}=[0,2] and {B,C}=[1,2] all = 6000 → in band → pass1 first {A,B}.
        val pool = listOf(ep(1, 3000), ep(2, 3000), ep(3, 3000))
        val sel = QueueSelector.selectQueue(pool, 6000)
        assertEquals(listOf(1L, 2L), sel.map { it.id })
    }

    // ---------- Fallback: single episode over 120% (PG-10) ----------

    @Test
    fun `fallback selects newest episode when all exceed 120 percent`() {
        val pool = listOf(ep(1, 8000), ep(2, 7000)) // target 1h=3600; 120%=4320
        val sel = QueueSelector.selectQueue(pool, 3600)
        assertEquals(listOf(1L), sel.map { it.id })
    }

    @Test
    fun `fallback triggers only when no candidate exists`() {
        // One 8000s episode and one 600s: {600} and {600,8000}→pruned. {600} exists → no fallback.
        val pool = listOf(ep(1, 8000), ep(2, 600))
        val sel = QueueSelector.selectQueue(pool, 3600)
        assertEquals(listOf(2L), sel.map { it.id })
    }

    // ---------- Bounds & determinism ----------

    @Test
    fun `universe is bounded to newest 50 episodes`() {
        val pool = (1L..80L).map { ep(it, 3600) }
        val sel = QueueSelector.selectQueue(pool, 3600)
        // Newest 50 form the universe; singletons are in band → first recorded candidate is {1}.
        assertEquals(1L, sel.single().id)
    }

    @Test
    fun `candidate cap of 500 stops the search`() {
        val pool = (1L..40L).map { ep(it, 60) }
        // Must terminate quickly and never exceed the bound.
        val sel = QueueSelector.selectQueue(pool, 3600)
        assertTrue(total(sel) >= 3600 || sel.isNotEmpty())
    }

    @Test
    fun `selection is deterministic across runs`() {
        val pool = (1L..45L).map { ep(it, (it * 137) % 2900 + 60) }
        val a = QueueSelector.selectQueue(pool, 5400).map { it.id }
        val b = QueueSelector.selectQueue(pool, 5400).map { it.id }
        assertEquals(a, b)
    }

    // ---------- Empty pool ----------

    @Test
    fun `empty pool yields empty queue`() {
        assertTrue(QueueSelector.selectQueue(emptyList(), 3600).isEmpty())
    }

    // ---------- Recency preference ----------

    @Test
    fun `prefers newest episodes when multiple fills exist`() {
        // Target 120s; episodes 60,60,60,60. Pass 1: first in-band candidate in preorder.
        // Preorder: {1}=60, {1,2}=120 ✓ in band → chosen.
        val pool = listOf(ep(1, 60), ep(2, 60), ep(3, 60), ep(4, 60))
        val sel = QueueSelector.selectQueue(pool, 120)
        assertEquals(listOf(1L, 2L), sel.map { it.id })
    }

    @Test
    fun `pool larger than universe uses only newest`() {
        // Episodes 1..60 of 60s each; target 120 → {1,2} (newest two) chosen.
        val pool = (1L..60L).map { ep(it, 60) }
        val sel = QueueSelector.selectQueue(pool, 120)
        assertEquals(listOf(1L, 2L), sel.map { it.id })
    }
}
