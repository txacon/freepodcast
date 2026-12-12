package com.freepodcast.data.remote.rss

import android.util.Xml
import com.freepodcast.core.network.BoundedInputStream
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.Locale

data class OpmlEntry(
    val title: String,
    val feedUrl: String,
    val websiteUrl: String? = null,
)

/**
 * Lightweight OPML 2.0 importer/exporter backed by Android's native [XmlPullParser] / [Xml.newSerializer].
 */
object OpmlParser {

    private const val STREAM_BUFFER_BYTES = 32 * 1024
    internal const val MAX_OPML_BYTES = 2L * 1024L * 1024L
    internal const val MAX_OPML_ENTRIES = 500

    fun parse(inputStream: InputStream): List<OpmlEntry> {
        val bounded = BoundedInputStream(inputStream, MAX_OPML_BYTES)
        val buffered = BufferedInputStream(bounded, STREAM_BUFFER_BYTES)
        val parser = createPullParser(buffered)
        return parseWithParser(parser)
    }

    internal fun parseWithParser(parser: XmlPullParser): List<OpmlEntry> {
        val entries = ArrayList<OpmlEntry>()
        val seenFeedUrls = HashSet<String>()
        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG && parser.name.equals("outline", ignoreCase = true)) {
                val xmlUrl = parser.getAttributeValue(null, "xmlUrl")?.trim()
                if (!xmlUrl.isNullOrBlank() && seenFeedUrls.add(xmlUrl.lowercase(Locale.ROOT))) {
                    val title = parser.getAttributeValue(null, "title")
                        ?.takeIf { it.isNotBlank() }
                        ?: parser.getAttributeValue(null, "text").orEmpty()
                    val htmlUrl = parser.getAttributeValue(null, "htmlUrl")?.takeIf { it.isNotBlank() }
                    entries.add(
                        OpmlEntry(
                            title = title.trim().ifBlank { xmlUrl },
                            feedUrl = xmlUrl,
                            websiteUrl = htmlUrl,
                        ),
                    )
                    if (entries.size >= MAX_OPML_ENTRIES) {
                        break
                    }
                }
            }
            eventType = parser.next()
        }
        return entries
    }

    private fun createPullParser(inputStream: InputStream): XmlPullParser {
        val parser = try {
            Xml.newPullParser()
        } catch (_: RuntimeException) {
            null
        } ?: XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        parser.setInput(inputStream, null)
        return parser
    }

    fun export(subscriptions: List<SubscriptionEntity>, includePrivate: Boolean = false): String {
        val sb = StringBuilder(256 + subscriptions.size * 140)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<opml version=\"2.0\">\n")
        sb.append("  <head><title>FreePodcast Subscriptions</title></head>\n")
        sb.append("  <body>\n")
        for (sub in subscriptions) {
            if (sub.sourceType != SourceType.PODCAST) continue
            if (!includePrivate && sub.isPrivate) continue
            val escapedTitle = escapeXmlAttr(sub.title)
            sb.append("    <outline type=\"rss\" text=\"").append(escapedTitle)
                .append("\" title=\"").append(escapedTitle)
                .append("\" xmlUrl=\"").append(escapeXmlAttr(sub.feedUrl)).append("\"")
            sub.websiteUrl?.takeIf { it.isNotBlank() }?.let { site ->
                sb.append(" htmlUrl=\"").append(escapeXmlAttr(site)).append("\"")
            }
            sb.append(" />\n")
        }
        sb.append("  </body>\n")
        sb.append("</opml>\n")
        return sb.toString()
    }

    private fun escapeXmlAttr(raw: String): String {
        val out = StringBuilder(raw.length + 8)
        for (ch in raw) {
            when (ch) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '"' -> out.append("&quot;")
                '\'' -> out.append("&apos;")
                else -> out.append(ch)
            }
        }
        return out.toString()
    }
}
