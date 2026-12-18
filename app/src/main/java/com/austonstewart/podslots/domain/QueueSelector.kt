package com.austonstewart.podslots.domain

import kotlin.math.abs

/**
 * Minimal episode view the selection engine operates on. Pure Kotlin — unit-testable
 * without Android (PRD §5.3).
 */
data class SelectableEpisode(
    val id: Long,
    val durationSec: Long,
    val pubDate: Long,
)

/**
 * Bounded, deterministic duration-budgeted queue selection (PRD §5.3).
 *
 * Step 1  pool → universe of the newest [CANDIDATE_UNIVERSE] episodes (PG-1, PG-2).
 * Step 2  depth-first search over include/exclude branches in newest-first index order,
 *         recording every nonempty subset in DFS preorder (PG-3), pruning branches whose
 *         cumulative duration exceeds 120% of target (PG-4), stopping after
 *         [MAX_CANDIDATES] recorded combinations (PG-5).
 * Step 3  Pass 1: first candidate within [100%, 120%] of target (PG-7).
 *         Pass 2: candidate closest to target with PG-9 tie-breaks.
 *         Fallback: if no candidate exists, the newest single episode (PG-10).
 */
object QueueSelector {

    const val CANDIDATE_UNIVERSE = 50
    const val MAX_CANDIDATES = 500

    /**
     * Selects the queue. Input must already be sorted newest-first by publication date
     * (PG-1). Returns the selected episodes in display order (newest-first).
     */
    fun selectQueue(pool: List<SelectableEpisode>, targetDurationSec: Long): List<SelectableEpisode> {
        if (pool.isEmpty()) return emptyList() // PG-1 / SL-4

        val universe = pool.take(CANDIDATE_UNIVERSE)
        val durations = LongArray(universe.size) { universe[it].durationSec }
        val candidates = ArrayList<List<Int>>()

        fun dfs(i: Int, cum: Long, chosen: ArrayList<Int>) {
            if (candidates.size >= MAX_CANDIDATES) return // PG-5
            if (chosen.isNotEmpty()) candidates.add(chosen.toList()) // preorder record
            if (i == universe.size) return
            // Include branch; prune beyond 120% overshoot (durations > 0 ⇒ monotone, PG-4).
            if (cum * 5 + durations[i] * 5 <= targetDurationSec * 6) {
                chosen.add(i)
                dfs(i + 1, cum + durations[i], chosen)
                chosen.removeAt(chosen.size - 1)
            }
            dfs(i + 1, cum, chosen) // Exclude branch
        }
        dfs(0, 0, ArrayList())

        // PG-10 fallback: every eligible episode individually exceeds 120% of target.
        if (candidates.isEmpty()) return listOf(universe.first())

        // PG-7: first generated candidate inside the acceptance band [100%, 120%].
        for (candidate in candidates) {
            val total = totalDuration(candidate, durations)
            if (total >= targetDurationSec && total * 5 <= targetDurationSec * 6) {
                return candidate.map { universe[it] }
            }
        }

        // PG-8 / PG-9: closest to target, then recency, then undershoot preference.
        var best: List<Int>? = null
        var bestTotal = 0L
        for (candidate in candidates) {
            val total = totalDuration(candidate, durations)
            val currentBest = best
            if (currentBest == null || isBetter(candidate, total, currentBest, bestTotal, targetDurationSec)) {
                best = candidate
                bestTotal = total
            }
        }
        return best!!.map { universe[it] }
    }

    private fun totalDuration(indices: List<Int>, durations: LongArray): Long {
        var sum = 0L
        for (i in indices) sum += durations[i]
        return sum
    }

    private fun isBetter(
        candidate: List<Int>,
        candidateTotal: Long,
        best: List<Int>,
        bestTotal: Long,
        targetDurationSec: Long,
    ): Boolean {
        val dCandidate = abs(candidateTotal - targetDurationSec)
        val dBest = abs(bestTotal - targetDurationSec)
        if (dCandidate != dBest) return dCandidate < dBest // PG-9.1 closest
        if (!candidate.indicesEqual(best)) return candidate.isLexicographicallySmaller(best) // PG-9.2 newer tuple
        return candidateTotal <= targetDurationSec && bestTotal > targetDurationSec // PG-9.3
    }

    /** Lexicographic comparison of universe-index tuples (PG-9.2): earlier (newer) wins. */
    private fun List<Int>.isLexicographicallySmaller(other: List<Int>): Boolean {
        val n = minOf(size, other.size)
        for (i in 0 until n) {
            if (this[i] != other[i]) return this[i] < other[i]
        }
        return size < other.size
    }

    private fun List<Int>.indicesEqual(other: List<Int>): Boolean =
        size == other.size && indices.all { this[it] == other[it] }
}
