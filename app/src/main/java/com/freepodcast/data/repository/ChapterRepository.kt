package com.freepodcast.data.repository

import android.content.Context
import com.freepodcast.core.network.OkHttpFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.InputStream

@Serializable
data class EpisodeChapter(
    val startMs: Long,
    val title: String,
    val url: String? = null,
)

@Serializable
private data class PodcastChaptersDocument(
    val chapters: List<RawChapter> = emptyList(),
)

@Serializable
private data class RawChapter(
    val startTime: Double = 0.0,
    val title: String = "",
    val url: String? = null,
    val toc: Boolean? = null,
)

/**
 * Fetches and caches Podcasting 2.0 JSON chapters (`<podcast:chapters>`) and provides
 * decoding for embedded ID3 `CHAP` frames serialized in player state.
 */
class ChapterRepository(context: Context) {

    private val httpClient = OkHttpFactory.getClient(context.applicationContext)

    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, List<EpisodeChapter>>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, List<EpisodeChapter>>?,
        ): Boolean = size > MAX_CACHE_ENTRIES
    }

    suspend fun fetchChapters(chaptersUrl: String): List<EpisodeChapter> {
        val cleanUrl = chaptersUrl.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            return emptyList()
        }

        synchronized(cacheLock) {
            cache[cleanUrl]?.let { return it }
        }

        return withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(cleanUrl).build()
                val chapters = httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext emptyList()
                    }
                    val body = response.body ?: return@withContext emptyList()
                    if (body.contentLength() > MAX_RESPONSE_BYTES) {
                        return@withContext emptyList()
                    }
                    val rawJson = body.byteStream().use { stream ->
                        readUtf8WithLimit(stream, MAX_RESPONSE_BYTES)
                    } ?: return@withContext emptyList()

                    val doc = OkHttpFactory.json.decodeFromString(
                        PodcastChaptersDocument.serializer(),
                        rawJson,
                    )
                    doc.chapters
                        .asSequence()
                        .filter { it.toc != false && it.title.isNotBlank() }
                        .map { raw ->
                            val startMs = (raw.startTime * 1000.0)
                                .takeIf { it.isFinite() }
                                ?.toLong()
                                ?.coerceAtLeast(0L)
                                ?: 0L
                            EpisodeChapter(
                                startMs = startMs,
                                title = raw.title.trim(),
                                url = raw.url?.trim()?.takeIf { it.isNotEmpty() },
                            )
                        }
                        .sortedBy { it.startMs }
                        .toList()
                }
                synchronized(cacheLock) {
                    cache[cleanUrl] = chapters
                }
                chapters
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    private fun readUtf8WithLimit(inputStream: InputStream, maxBytes: Int): String? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(READ_BUFFER_BYTES)
        var total = 0
        while (true) {
            val bytesRead = inputStream.read(buffer)
            if (bytesRead == -1) break
            total += bytesRead
            if (total > maxBytes) {
                return null
            }
            output.write(buffer, 0, bytesRead)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 12
        private const val MAX_RESPONSE_BYTES = 512 * 1024
        private const val READ_BUFFER_BYTES = 16 * 1024

        fun parseId3ChaptersJson(rawJson: String): List<EpisodeChapter> {
            if (rawJson.isBlank()) return emptyList()
            return try {
                OkHttpFactory.json
                    .decodeFromString(ListSerializer(EpisodeChapter.serializer()), rawJson)
                    .asSequence()
                    .filter { it.title.isNotBlank() }
                    .map { chapter ->
                        chapter.copy(
                            startMs = chapter.startMs.coerceAtLeast(0L),
                            title = chapter.title.trim(),
                            url = chapter.url?.trim()?.takeIf { it.isNotEmpty() },
                        )
                    }
                    .sortedBy { it.startMs }
                    .toList()
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
