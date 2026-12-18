package com.austonstewart.podslots.data.repo

import com.austonstewart.podslots.data.db.dao.EpisodeDao
import com.austonstewart.podslots.data.db.dao.SubscriptionDao
import com.austonstewart.podslots.data.db.entity.DownloadStatus
import com.austonstewart.podslots.data.db.entity.Episode
import com.austonstewart.podslots.data.db.entity.Subscription
import com.austonstewart.podslots.data.download.CacheManager
import com.austonstewart.podslots.data.network.FeedFetchException
import com.austonstewart.podslots.data.network.ITunesSearchApi
import com.austonstewart.podslots.data.network.NotPodcastFeedException
import com.austonstewart.podslots.data.network.ParsedEpisode
import com.austonstewart.podslots.data.network.fetchAndParseFeed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** Raised when the subscription cap (SB-3) blocks an add. */
class SubscriptionCapReachedException : Exception("Subscription limit of 100 reached")

/**
 * Subscription management: add by URL / search, refresh, unsubscribe (PRD §5.7, §5.8, §5.10).
 */
class SubscriptionRepository(
    private val subscriptionDao: SubscriptionDao,
    private val episodeDao: EpisodeDao,
    private val cacheManager: CacheManager,
) {

    val subscriptions: Flow<List<Subscription>> = subscriptionDao.observeAll()

    fun observeById(id: Long): Flow<Subscription?> = subscriptionDao.observeById(id)

    // ---------- Adding (§5.7) ----------

    /**
     * AD-1: paste a feed URL; validate reachable + parseable with episode enclosures.
     * @throws FeedFetchException unreachable/bad response
     * @throws NotPodcastFeedException not a podcast feed
     * @throws SubscriptionCapReachedException at the 100 cap
     */
    suspend fun addByUrl(rawUrl: String): Subscription = withContext(Dispatchers.IO) {
        val url = normalizeUrl(rawUrl)
        requireCapAvailable()
        val parsed = try {
            fetchAndParseFeed(url)
        } catch (e: FeedFetchException) {
            throw e
        } catch (e: NotPodcastFeedException) {
            throw e
        } catch (e: Exception) {
            throw FeedFetchException("Could not reach the feed URL", e)
        }
        if (subscriptionDao.findByFeedUrl(url) != null) {
            throw FeedFetchException("You are already subscribed to this podcast")
        }
        createSubscription(url, parsed)
    }

    /**
     * AD-2: subscribe from an iTunes search result via its feed URL.
     */
    suspend fun addFromSearch(result: ITunesSearchApi.SearchResult): Subscription =
        addByUrl(requireNotNull(result.feedUrl))

    private suspend fun requireCapAvailable() {
        if (subscriptionDao.count() >= MAX_SUBSCRIPTIONS) {
            throw SubscriptionCapReachedException()
        }
    }

    private suspend fun createSubscription(
        feedUrl: String,
        parsed: com.austonstewart.podslots.data.network.ParsedFeed,
    ): Subscription {
        val now = System.currentTimeMillis()
        val id = subscriptionDao.insert(
            Subscription(
                feedUrl = feedUrl,
                title = parsed.show.title,
                author = parsed.show.author,
                description = parsed.show.description,
                artworkUrl = parsed.show.artworkUrl,
                websiteUrl = parsed.show.websiteUrl,
                category = parsed.show.category,
                subscribedAt = now,
                lastFetchedAt = now,
            ),
        )
        persistEpisodes(id, parsed.episodes, existingByGuid = emptyMap())
        return requireNotNull(subscriptionDao.getById(id))
    }

    // ---------- Search (AD-2) ----------

    /** @throws IOException offline / API failure — surfaced as a non-blocking message. */
    fun search(term: String): List<ITunesSearchApi.SearchResult> =
        ITunesSearchApi().search(term)

    // ---------- Refresh (RF-1, RF-5) ----------

    data class RefreshResult(val succeeded: Int, val failed: Int)

    /**
     * Fetches every subscription feed, updates metadata and episode lists. Individual
     * show failures are skipped and retried at the next run (RF-5).
     */
    suspend fun refreshAll(): RefreshResult {
        val subs = subscriptionDao.getAll()
        var succeeded = 0
        var failed = 0
        for (sub in subs) {
            if (refreshOne(sub)) succeeded++ else failed++
        }
        return RefreshResult(succeeded, failed)
    }

    /** @return true on success. */
    suspend fun refreshOne(sub: Subscription): Boolean = withContext(Dispatchers.IO) {
        try {
            val parsed = fetchAndParseFeed(sub.feedUrl)
            val existing = episodeDao.getBySubscription(sub.id).associateBy { it.guid }
            subscriptionDao.update(
                sub.copy(
                    title = parsed.show.title,
                    author = parsed.show.author,
                    description = parsed.show.description,
                    artworkUrl = parsed.show.artworkUrl ?: sub.artworkUrl,
                    websiteUrl = parsed.show.websiteUrl ?: sub.websiteUrl,
                    category = parsed.show.category ?: sub.category,
                    lastFetchedAt = System.currentTimeMillis(),
                ),
            )
            persistEpisodes(sub.id, parsed.episodes, existingByGuid = existing)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Upserts parsed episodes keyed by GUID, preserving playback/download state of
     * existing rows.
     */
    private suspend fun persistEpisodes(
        subscriptionId: Long,
        parsed: List<ParsedEpisode>,
        existingByGuid: Map<String, Episode>,
    ) {
        val toInsert = ArrayList<Episode>()
        val toUpdate = ArrayList<Episode>()
        val seenGuids = HashSet<String>()
        for (p in parsed) {
            val existing = existingByGuid[p.guid]
            if (existing == null) {
                // Deduplicate repeated GUIDs within a single feed.
                if (seenGuids.add(p.guid)) {
                    toInsert.add(
                        Episode(
                            subscriptionId = subscriptionId,
                            guid = p.guid,
                            title = p.title,
                            pubDate = p.pubDateMs,
                            durationSec = p.durationSec,
                            enclosureUrl = p.enclosureUrl,
                            artworkUrl = p.artworkUrl,
                        ),
                    )
                }
            } else {
                toUpdate.add(
                    existing.copy(
                        title = p.title,
                        pubDate = p.pubDateMs,
                        durationSec = p.durationSec,
                        enclosureUrl = p.enclosureUrl,
                        artworkUrl = p.artworkUrl ?: existing.artworkUrl,
                    ),
                )
            }
        }
        if (toInsert.isNotEmpty()) episodeDao.insertAll(toInsert)
        if (toUpdate.isNotEmpty()) episodeDao.updateAll(toUpdate)
    }

    // ---------- Unsubscribe (PD-5) ----------

    /** Deletes the subscription, its episodes (cascade) and all cached audio. */
    suspend fun unsubscribe(subscription: Subscription) {
        cacheManager.deleteAudioForSubscription(subscription.id)
        subscriptionDao.delete(subscription)
    }

    companion object {
        const val MAX_SUBSCRIPTIONS = 100

        fun normalizeUrl(raw: String): String {
            val trimmed = raw.trim()
            require(trimmed.isNotEmpty()) { "URL is empty" }
            val withScheme = if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
                "https://$trimmed"
            } else {
                trimmed
            }
            require(withScheme.length <= 2048) { "URL too long" }
            return withScheme
        }
    }
}
