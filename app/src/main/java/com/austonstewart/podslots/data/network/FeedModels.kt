package com.austonstewart.podslots.data.network

/** Parsed feed data before it is persisted. */
data class ParsedFeed(
    val show: ParsedShow,
    val episodes: List<ParsedEpisode>,
)

data class ParsedShow(
    val title: String,
    val author: String,
    val description: String,
    val artworkUrl: String?,
    val websiteUrl: String?,
    val category: String?,
)

data class ParsedEpisode(
    val guid: String,
    val title: String,
    val pubDateMs: Long,
    val durationSec: Long,
    val enclosureUrl: String,
    val artworkUrl: String?,
)

/** The URL was reachable but is not a usable podcast feed (AD-1). */
class NotPodcastFeedException(message: String) : Exception(message)

/** The feed could not be fetched (unreachable, bad status, malformed XML) (AD-1). */
class FeedFetchException(message: String, cause: Throwable? = null) : Exception(message, cause)
