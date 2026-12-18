package com.austonstewart.podslots.data.network

import com.austonstewart.podslots.data.db.entity.DownloadStatus
import com.austonstewart.podslots.data.db.entity.Episode
import com.austonstewart.podslots.data.db.entity.Subscription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Shared OkHttp client with generous timeouts for large audio downloads. */
object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    const val USER_AGENT = "Podslots/1.0 (Android podcast player)"
}

/**
 * Lightweight iTunes Search API client for podcast discovery (PRD §5.7 AD-2, A-2).
 * Public API, no key; degrades gracefully when offline.
 */
class ITunesSearchApi(private val client: OkHttpClient = Http.client) {

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    data class SearchResponse(
        val resultCount: Int = 0,
        val results: List<SearchResult> = emptyList(),
    )

    @Serializable
    data class SearchResult(
        @SerialName("collectionId") val collectionId: Long? = null,
        @SerialName("collectionName") val collectionName: String? = null,
        @SerialName("artistName") val artistName: String? = null,
        @SerialName("artworkUrl100") val artworkUrl100: String? = null,
        @SerialName("artworkUrl600") val artworkUrl600: String? = null,
        @SerialName("feedUrl") val feedUrl: String? = null,
        @SerialName("primaryGenreName") val primaryGenreName: String? = null,
    ) {
        val displayName: String get() = collectionName.orEmpty()
        val displayAuthor: String get() = artistName.orEmpty()
        val artwork: String? get() = artworkUrl600 ?: artworkUrl100?.upscaleArtwork()
    }

    /** @throws IOException on network failure or non-2xx response (AD-2 offline path). */
    fun search(term: String, limit: Int = 25): List<SearchResult> {
        val url = "https://itunes.apple.com/search" +
            "?term=" + java.net.URLEncoder.encode(term, "UTF-8") +
            "&media=podcast&entity=podcast&limit=$limit"
        val response = client.newCall(
            Request.Builder()
                .url(url)
                .header("User-Agent", Http.USER_AGENT)
                .build(),
        ).execute()
        response.use {
            if (!it.isSuccessful) throw IOException("iTunes search failed: HTTP ${it.code}")
            val body = it.body?.string() ?: throw IOException("Empty iTunes response")
            return json.decodeFromString<SearchResponse>(body).results
                .filter { r -> !r.feedUrl.isNullOrBlank() }
        }
    }
}

/** iTunes returns 100x100 artwork; request a larger square for grid quality. */
fun String.upscaleArtwork(): String = replace("100x100bb", "600x600bb")

/** Convenience: fetch + parse a podcast feed. */
fun fetchAndParseFeed(feedUrl: String): ParsedFeed {
    val response = Http.client.newCall(
        Request.Builder()
            .url(feedUrl)
            .header("User-Agent", Http.USER_AGENT)
            .build(),
    ).execute()
    response.use {
        if (!it.isSuccessful) throw FeedFetchException("Feed request failed: HTTP ${it.code}")
        val body = it.body ?: throw FeedFetchException("Empty feed response")
        return FeedParser().parse(body.charStream())
    }
}

/** Persists a parsed feed as a new or updated subscription with its episodes. */
fun ParsedFeed.toShow(subscription: Subscription? = null): Subscription =
    Subscription(
        id = subscription?.id ?: 0,
        feedUrl = subscription?.feedUrl ?: "",
        title = show.title,
        author = show.author,
        description = show.description,
        artworkUrl = show.artworkUrl,
        websiteUrl = show.websiteUrl,
        category = show.category,
        subscribedAt = subscription?.subscribedAt ?: 0L,
        lastFetchedAt = subscription?.lastFetchedAt,
    )

fun ParsedEpisode.toEpisode(subscriptionId: Long, existing: Episode? = null): Episode =
    Episode(
        id = existing?.id ?: 0,
        subscriptionId = subscriptionId,
        guid = guid,
        title = title,
        pubDate = pubDateMs,
        durationSec = durationSec,
        enclosureUrl = enclosureUrl,
        artworkUrl = artworkUrl ?: existing?.artworkUrl,
        downloadStatus = existing?.downloadStatus ?: DownloadStatus.NOT_DOWNLOADED,
        downloadedAt = existing?.downloadedAt,
        positionMs = existing?.positionMs ?: 0,
        completed = existing?.completed ?: false,
        fileSizeBytes = existing?.fileSizeBytes ?: 0,
    )
