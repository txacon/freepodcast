package com.freepodcast.data.remote.directory

import com.freepodcast.core.network.BoundedInputStream
import com.freepodcast.core.network.OkHttpFactory
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.decodeFromStream
import java.io.InputStream
import java.util.Locale

/**
 * Streaming JSON projection parser for Internet Archive `metadata/{identifier}` responses.
 *
 * Uses [AudioFilesFilteringListSerializer] with `kotlinx.serialization.json.decodeFromStream`
 * so non-audio entries (`.png`, `.xml`, `.torrent`, `.afpk`, `.sqlite`, etc.) are discarded
 * immediately as `files[]` streams in, rather than accumulating in memory.
 */
object ArchiveMetadataStreamParser {

    const val DEFAULT_MAX_BYTES: Long = 4L * 1024L * 1024L

    @OptIn(ExperimentalSerializationApi::class)
    fun parseMetadataStream(
        inputStream: InputStream,
        maxBytes: Long = DEFAULT_MAX_BYTES,
    ): ArchiveMetadataResponse {
        val projected = OkHttpFactory.json.decodeFromStream(
            ArchiveMetadataStreamProjection.serializer(),
            BoundedInputStream(inputStream, maxBytes),
        )
        return ArchiveMetadataResponse(
            metadata = projected.metadata,
            files = projected.files,
        )
    }
}

@Serializable
private data class ArchiveMetadataStreamProjection(
    val metadata: ArchiveItemMetadata = ArchiveItemMetadata(),
    @Serializable(with = AudioFilesFilteringListSerializer::class)
    val files: List<ArchiveFileDto> = emptyList(),
)

internal object AudioFilesFilteringListSerializer : KSerializer<List<ArchiveFileDto>> {
    private val elementSerializer = ArchiveFileDto.serializer()
    private val listSerializer = ListSerializer(elementSerializer)

    override val descriptor: SerialDescriptor = listSerializer.descriptor

    override fun serialize(encoder: Encoder, value: List<ArchiveFileDto>) {
        listSerializer.serialize(encoder, value)
    }

    @OptIn(ExperimentalSerializationApi::class)
    override fun deserialize(decoder: Decoder): List<ArchiveFileDto> {
        val composite = decoder.beginStructure(descriptor)
        val retained = ArrayList<ArchiveFileDto>()
        if (composite.decodeSequentially()) {
            val size = composite.decodeCollectionSize(descriptor)
            for (index in 0 until size) {
                val file = composite.decodeSerializableElement(descriptor, index, elementSerializer)
                if (isRetainedAudioFile(file)) {
                    retained.add(file)
                }
            }
        } else {
            while (true) {
                val index = composite.decodeElementIndex(descriptor)
                if (index == CompositeDecoder.DECODE_DONE) break
                val file = composite.decodeSerializableElement(descriptor, index, elementSerializer)
                if (isRetainedAudioFile(file)) {
                    retained.add(file)
                }
            }
        }
        composite.endStructure(descriptor)
        return retained
    }

    private fun isRetainedAudioFile(file: ArchiveFileDto): Boolean {
        val name = file.name.trim()
        if (name.isEmpty()) return false
        val fileNameOnly = name.substringAfterLast('/')
        if (fileNameOnly.startsWith("._") || name.startsWith("__MACOSX/", ignoreCase = true)) {
            return false
        }
        val lower = name.lowercase(Locale.ROOT)
        return lower.endsWith(".mp3") || lower.endsWith(".m4b") || lower.endsWith(".ogg")
    }
}
