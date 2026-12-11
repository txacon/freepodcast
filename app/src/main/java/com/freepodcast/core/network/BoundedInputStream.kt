package com.freepodcast.core.network

import java.io.IOException
import java.io.InputStream

/**
 * Thrown when reading from [BoundedInputStream] exceeds its configured [maxBytes] limit.
 */
class StreamSizeLimitExceededException(
    val maxBytes: Long,
) : IOException("Stream exceeded limit of $maxBytes bytes")

/**
 * Lightweight [InputStream] wrapper that tracks [bytesRead] and throws
 * [StreamSizeLimitExceededException] if more than [maxBytes] bytes are read.
 */
class BoundedInputStream(
    private val delegate: InputStream,
    val maxBytes: Long,
) : InputStream() {

    init {
        require(maxBytes >= 0L) { "maxBytes must be non-negative: $maxBytes" }
    }

    var bytesRead: Long = 0L
        private set

    override fun read(): Int {
        if (bytesRead > maxBytes) {
            throw StreamSizeLimitExceededException(maxBytes)
        }
        val b = delegate.read()
        if (b != -1) {
            bytesRead++
            if (bytesRead > maxBytes) {
                throw StreamSizeLimitExceededException(maxBytes)
            }
        }
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (off < 0 || len < 0 || len > b.size - off) {
            throw IndexOutOfBoundsException("Invalid offset/length: off=$off, len=$len, size=${b.size}")
        }
        if (len == 0) return 0
        if (bytesRead > maxBytes) {
            throw StreamSizeLimitExceededException(maxBytes)
        }
        val remaining = maxBytes - bytesRead
        val cappedLen = if (remaining >= len.toLong()) {
            len
        } else {
            (remaining + 1L).coerceAtMost(len.toLong()).toInt()
        }
        val count = delegate.read(b, off, cappedLen)
        if (count > 0) {
            bytesRead += count
            if (bytesRead > maxBytes) {
                throw StreamSizeLimitExceededException(maxBytes)
            }
        }
        return count
    }

    override fun skip(n: Long): Long {
        if (n <= 0L) return 0L
        if (bytesRead > maxBytes) {
            throw StreamSizeLimitExceededException(maxBytes)
        }
        val remaining = maxBytes - bytesRead
        val cappedSkip = if (remaining >= n) n else remaining + 1L
        val skipped = delegate.skip(cappedSkip)
        if (skipped > 0L) {
            bytesRead += skipped
            if (bytesRead > maxBytes) {
                throw StreamSizeLimitExceededException(maxBytes)
            }
        }
        return skipped
    }

    override fun available(): Int = delegate.available()

    override fun close() {
        delegate.close()
    }
}
