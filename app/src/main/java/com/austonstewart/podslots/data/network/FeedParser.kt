package com.austonstewart.podslots.data.network

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.Reader
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Hand-rolled RSS/Atom podcast feed parser (PRD §2). Understands the common podcast
 * namespaces: RSS 2.0 + itunes:*, with limited Atom/dc: tolerance.
 */
class FeedParser {

    fun parse(reader: Reader): ParsedFeed {
        var show: ParsedShow? = null
        val episodes = ArrayList<ParsedEpisode>()

        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            parser.setInput(reader)
            while (parser.eventType != XmlPullParser.END_DOCUMENT && show == null) {
                if (parser.eventType == XmlPullParser.START_TAG) {
                    when (parser.name?.lowercase()) {
                        "channel", "feed" -> show = parseChannel(parser, episodes)
                        "item", "entry" -> parseItem(parser)?.let { episodes.add(it) }
                    }
                }
                if (show == null) parser.next()
            }
        } catch (e: NotPodcastFeedException) {
            throw e
        } catch (e: Exception) {
            throw FeedFetchException("Could not parse feed", e)
        }

        if (show == null) throw FeedFetchException("No channel element found")
        if (episodes.isEmpty()) {
            throw NotPodcastFeedException("Feed has no episodes with audio enclosures")
        }
        return ParsedFeed(show, episodes)
    }

    /** Parses a <channel>/<feed> block (including its items); consumes through its end tag. */
    private fun parseChannel(parser: XmlPullParser, episodes: MutableList<ParsedEpisode>): ParsedShow {
        var title: String? = null
        var author: String? = null
        var description: String? = null
        var artworkUrl: String? = null
        var websiteUrl: String? = null
        var category: String? = null

        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name ?: ""
                    val ns = parser.namespace ?: ""
                    when {
                        tag == "title" -> title = parser.safeText()
                        tag == "author" && (ns.contains("itunes", ignoreCase = true) || ns.contains("purl.org/dc")) ->
                            author = parser.safeText() ?: author
                        tag == "author" -> author = parseAtomAuthor(parser) ?: author
                        tag in setOf("description", "summary", "subtitle") -> {
                            if (description == null) description = parser.safeText()
                        }
                        tag == "image" -> {
                            val href = parser.getAttributeValue(null, "href")
                            if (href != null) {
                                if (artworkUrl == null) artworkUrl = href
                            } else if (artworkUrl == null) {
                                artworkUrl = parseImageChild(parser)
                            }
                        }
                        tag == "link" -> {
                            val rel = parser.getAttributeValue(null, "rel")
                            val href = parser.getAttributeValue(null, "href")
                            if (href != null && (rel == null || rel == "alternate")) {
                                if (websiteUrl == null) websiteUrl = href
                            } else if (href == null && websiteUrl == null) {
                                websiteUrl = parser.safeText() ?: websiteUrl
                            }
                        }
                        tag == "category" -> {
                            if (category == null) {
                                category = (parser.getAttributeValue(null, "text")
                                    ?: parser.getAttributeValue(null, "label")
                                    ?: parser.safeText())?.takeIf { it.isNotBlank() }
                            }
                        }
                        tag == "item" || tag == "entry" -> parseItem(parser)?.let { episodes.add(it) }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name?.lowercase() in setOf("channel", "feed")) break
                }
            }
        }

        return ParsedShow(
            title = title?.takeIf { it.isNotBlank() } ?: "Untitled podcast",
            author = author.orEmpty(),
            description = description.orEmpty(),
            artworkUrl = artworkUrl,
            websiteUrl = websiteUrl,
            category = category,
        )
    }

    private fun parseAtomAuthor(parser: XmlPullParser): String? {
        var name: String? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> if (parser.name == "name") name = parser.safeText()
                XmlPullParser.END_TAG -> if (parser.name == "author") return name
            }
        }
        return name
    }

    private fun parseImageChild(parser: XmlPullParser): String? {
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> if (parser.name == "url") return parser.safeText()
                XmlPullParser.END_TAG -> if (parser.name == "image") return null
            }
        }
        return null
    }

    /** Parses an <item>/<entry> block; consumes through its end tag. Returns null for
     *  episodes without an audio enclosure — skipped, not fatal (some feeds mix in
     *  non-episode items). */
    private fun parseItem(parser: XmlPullParser): ParsedEpisode? {
        var guid: String? = null
        var title: String? = null
        var pubDateMs = 0L
        var durationSec = 0L
        var enclosureUrl: String? = null
        var artworkUrl: String? = null

        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name ?: ""
                    val ns = parser.namespace ?: ""
                    when {
                        tag == "guid" -> guid = parser.safeText() ?: guid
                        tag == "title" -> title = parser.safeText()
                        tag == "pubDate" -> pubDateMs = parser.safeText()?.parseRfc822() ?: 0L
                        tag in setOf("published", "updated", "date") -> {
                            if (pubDateMs == 0L) pubDateMs = parser.safeText()?.parseIso() ?: 0L
                        }
                        tag == "duration" && ns.contains("itunes", ignoreCase = true) ->
                            durationSec = parser.safeText()?.parseDuration() ?: 0L
                        tag == "enclosure" -> {
                            if (enclosureUrl == null) {
                                val url = parser.getAttributeValue(null, "url")
                                val type = parser.getAttributeValue(null, "type") ?: "audio"
                                if (url != null && (type.isEmpty() || type.startsWith("audio") || type.startsWith("video"))) {
                                    enclosureUrl = url
                                }
                            }
                        }
                        tag == "image" -> {
                            val href = parser.getAttributeValue(null, "href")
                            if (href != null && artworkUrl == null) artworkUrl = href
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name?.lowercase() in setOf("item", "entry")) break
                }
            }
        }

        if (enclosureUrl == null) {
            return null // skip: not an audio episode
        }
        return ParsedEpisode(
            guid = guid ?: enclosureUrl,
            title = title?.takeIf { it.isNotBlank() } ?: "Untitled episode",
            pubDateMs = pubDateMs,
            durationSec = durationSec,
            enclosureUrl = enclosureUrl,
            artworkUrl = artworkUrl,
        )
    }

    private fun XmlPullParser.safeText(): String? {
        var text = ""
        while (next() == XmlPullParser.TEXT) text += getText() ?: ""
        return text.ifBlank { null }
    }

    private fun String.parseRfc822(): Long {
        val cleaned = trim()
        for (pattern in arrayOf("EEE, dd MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss Z")) {
            try {
                val fmt = DateTimeFormatter.ofPattern(pattern, Locale.US)
                return ZonedDateTime.parse(cleaned, fmt).toInstant().toEpochMilli()
            } catch (_: DateTimeParseException) {
            }
        }
        return parseIso()
    }

    private fun String.parseIso(): Long = try {
        OffsetDateTime.parse(trim(), DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant().toEpochMilli()
    } catch (_: DateTimeParseException) {
        0L
    }

    /** itunes:duration may be plain seconds ("5400") or "HH:MM:SS" / "MM:SS". */
    private fun String.parseDuration(): Long {
        val trimmed = trim()
        if (trimmed.isEmpty()) return 0L
        trimmed.toLongOrNull()?.let { return it }
        val parts = trimmed.split(":")
        return try {
            when (parts.size) {
                3 -> parts[0].toLong() * 3600 + parts[1].toLong() * 60 + parts[2].toLong()
                2 -> parts[0].toLong() * 60 + parts[1].toLong()
                else -> 0L
            }
        } catch (_: NumberFormatException) {
            0L
        }
    }
}
