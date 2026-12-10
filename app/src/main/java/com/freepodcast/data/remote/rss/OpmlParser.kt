package com.freepodcast.data.remote.rss

import android.util.Xml
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.StringWriter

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

    fun parse(inputStream: InputStream): List<OpmlEntry> {
        val buffered = inputStream as? BufferedInputStream
            ?: BufferedInputStream(inputStream, STREAM_BUFFER_BYTES)
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(buffered, null)
        }

        val entries = ArrayList<OpmlEntry>()
        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG && parser.name.equals("outline", ignoreCase = true)) {
                val xmlUrl = parser.getAttributeValue(null, "xmlUrl")?.trim()
                if (!xmlUrl.isNullOrBlank()) {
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
                }
            }
            eventType = parser.next()
        }
        return entries.distinctBy { it.feedUrl.lowercase() }
    }

    fun export(subscriptions: List<SubscriptionEntity>): String {
        val writer = StringWriter()
        val serializer = Xml.newSerializer()
        serializer.setOutput(writer)
        serializer.startDocument("UTF-8", true)
        serializer.startTag(null, "opml")
        serializer.attribute(null, "version", "2.0")

        serializer.startTag(null, "head")
        serializer.startTag(null, "title")
        serializer.text("FreePodcast Subscriptions")
        serializer.endTag(null, "head")

        serializer.startTag(null, "body")
        for (sub in subscriptions) {
            if (sub.sourceType != SourceType.PODCAST) continue
            serializer.startTag(null, "outline")
            serializer.attribute(null, "type", "rss")
            serializer.attribute(null, "text", sub.title)
            serializer.attribute(null, "title", sub.title)
            serializer.attribute(null, "xmlUrl", sub.feedUrl)
            sub.websiteUrl?.let { serializer.attribute(null, "htmlUrl", it) }
            serializer.endTag(null, "outline")
        }
        serializer.endTag(null, "body")
        serializer.endTag(null, "opml")
        serializer.endDocument()
        return writer.toString()
    }
}
