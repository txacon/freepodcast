package com.freepodcast.core.diagnostics

import android.content.Context
import androidx.annotation.StringRes
import androidx.media3.common.PlaybackException
import com.freepodcast.R
import org.xmlpull.v1.XmlPullParserException
import retrofit2.HttpException
import java.io.EOFException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import javax.net.ssl.SSLException

class EmptyFeedException(
    message: String = "Feed has no playable episodes",
) : IllegalStateException(message)

enum class UserErrorKind {
    NO_INTERNET,
    TIMEOUT,
    AUTH_REQUIRED,
    NOT_FOUND,
    SERVER_ERROR,
    SSL_ERROR,
    STORAGE_FULL,
    UNSUPPORTED_FORMAT,
    INVALID_FEED,
    EMPTY_FEED,
    STREAM_UNAVAILABLE,
    UNKNOWN,
}

/**
 * Pure JVM-testable mapper from network/parser/storage exceptions and Media3 playback error
 * codes to user-friendly error categories and safe, URL-free diagnostic codes.
 */
object UserErrorMapper {

    private const val MAX_CAUSE_DEPTH = 16

    private val HTTP_STATUS_IN_MESSAGE_REGEX =
        Regex("""(?i)(?:^|\b(?:http(?:\s+status)?(?:\s+code)?|status(?:\s+code)?|response(?:\s+code)?|code|error)\D{0,10})(401|403|404|408|410|429|5\d{2})\b""")

    fun classifyThrowable(throwable: Throwable): UserErrorKind {
        for (current in causeChain(throwable)) {
            val classified = classifySingleThrowable(current)
            if (classified != UserErrorKind.UNKNOWN) {
                return classified
            }
        }
        return UserErrorKind.UNKNOWN
    }

    fun classifyPlaybackError(errorCode: Int): UserErrorKind {
        return when (errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_DISCONNECTED,
            -> UserErrorKind.NO_INTERNET

            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_TIMEOUT,
            -> UserErrorKind.TIMEOUT

            PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            PlaybackException.ERROR_CODE_PERMISSION_DENIED,
            PlaybackException.ERROR_CODE_AUTHENTICATION_EXPIRED,
            PlaybackException.ERROR_CODE_PREMIUM_ACCOUNT_REQUIRED,
            PlaybackException.ERROR_CODE_PARENTAL_CONTROL_RESTRICTED,
            PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
            PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED,
            PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION,
            -> UserErrorKind.AUTH_REQUIRED

            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            -> UserErrorKind.NOT_FOUND

            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
            PlaybackException.ERROR_CODE_NOT_AVAILABLE_IN_REGION,
            PlaybackException.ERROR_CODE_CONCURRENT_STREAM_LIMIT,
            PlaybackException.ERROR_CODE_REMOTE_ERROR,
            -> UserErrorKind.STREAM_UNAVAILABLE

            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
            PlaybackException.ERROR_CODE_NOT_SUPPORTED,
            PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED,
            -> UserErrorKind.UNSUPPORTED_FORMAT

            else -> UserErrorKind.UNKNOWN
        }
    }

    fun shortDiagnosticCode(throwable: Throwable): String {
        for (current in causeChain(throwable)) {
            val code = diagnosticCodeForSingle(current)
            if (code != null) {
                return code
            }
        }
        val simpleName = throwable.javaClass.simpleName
            .uppercase(Locale.US)
            .replace(Regex("""[^A-Z0-9_]"""), "_")
            .ifBlank { "UNKNOWN" }
        return "ERR_$simpleName"
    }

    @StringRes
    fun messageRes(kind: UserErrorKind): Int = when (kind) {
        UserErrorKind.NO_INTERNET -> R.string.err_no_internet
        UserErrorKind.TIMEOUT -> R.string.err_timeout
        UserErrorKind.AUTH_REQUIRED -> R.string.err_auth_required
        UserErrorKind.NOT_FOUND -> R.string.err_not_found
        UserErrorKind.SERVER_ERROR -> R.string.err_server_error
        UserErrorKind.SSL_ERROR -> R.string.err_ssl_error
        UserErrorKind.STORAGE_FULL -> R.string.err_storage_full
        UserErrorKind.UNSUPPORTED_FORMAT -> R.string.err_unsupported_format
        UserErrorKind.INVALID_FEED -> R.string.err_invalid_feed
        UserErrorKind.EMPTY_FEED -> R.string.err_empty_feed
        UserErrorKind.STREAM_UNAVAILABLE -> R.string.err_stream_unavailable
        UserErrorKind.UNKNOWN -> R.string.err_unknown
    }

    fun resolveMessage(context: Context, throwable: Throwable): String =
        context.getString(messageRes(classifyThrowable(throwable)))

    fun resolvePlaybackMessage(context: Context, errorCode: Int): String =
        context.getString(messageRes(classifyPlaybackError(errorCode)))

    private fun classifySingleThrowable(throwable: Throwable): UserErrorKind {
        when (throwable) {
            is EmptyFeedException,
            -> return UserErrorKind.EMPTY_FEED

            is UnknownHostException,
            is ConnectException,
            is NoRouteToHostException,
            -> return UserErrorKind.NO_INTERNET

            is SocketTimeoutException,
            -> return UserErrorKind.TIMEOUT

            is SSLException,
            -> return UserErrorKind.SSL_ERROR

            is HttpException,
            -> {
                val mapped = classifyHttpStatus(throwable.code())
                if (mapped != UserErrorKind.UNKNOWN) return mapped
            }

            is EOFException,
            -> return UserErrorKind.STREAM_UNAVAILABLE

            is XmlPullParserException,
            is IllegalArgumentException,
            -> return UserErrorKind.INVALID_FEED
        }

        val message = throwable.message ?: return UserErrorKind.UNKNOWN
        if (isStorageFullMessage(message)) {
            return UserErrorKind.STORAGE_FULL
        }
        extractHttpStatusCode(message)?.let { statusCode ->
            val mapped = classifyHttpStatus(statusCode)
            if (mapped != UserErrorKind.UNKNOWN) return mapped
        }
        if (isTimeoutMessage(message)) {
            return UserErrorKind.TIMEOUT
        }
        if (isNoInternetMessage(message)) {
            return UserErrorKind.NO_INTERNET
        }
        if (isSslMessage(message)) {
            return UserErrorKind.SSL_ERROR
        }
        return UserErrorKind.UNKNOWN
    }

    private fun diagnosticCodeForSingle(throwable: Throwable): String? {
        when (throwable) {
            is EmptyFeedException -> return "EMPTY_FEED"
            is HttpException -> return "HTTP_${throwable.code()}"
            is UnknownHostException -> return "UNKNOWN_HOST"
            is SocketTimeoutException -> return "IO_TIMEOUT"
            is ConnectException -> return "CONNECT_FAILED"
            is NoRouteToHostException -> return "NO_ROUTE"
            is SSLException -> return "SSL_ERROR"
            is EOFException -> return "STREAM_EOF"
            is XmlPullParserException -> return "INVALID_FEED_XML"
            is IllegalArgumentException -> return "INVALID_ARGUMENT"
        }

        val message = throwable.message ?: return null
        if (isStorageFullMessage(message)) return "STORAGE_FULL"
        extractHttpStatusCode(message)?.let { code -> return "HTTP_$code" }
        if (isTimeoutMessage(message)) return "IO_TIMEOUT"
        if (isNoInternetMessage(message)) return "NO_INTERNET"
        if (isSslMessage(message)) return "SSL_ERROR"
        return null
    }

    private fun classifyHttpStatus(statusCode: Int): UserErrorKind {
        return when (statusCode) {
            401, 403 -> UserErrorKind.AUTH_REQUIRED
            404, 410 -> UserErrorKind.NOT_FOUND
            408 -> UserErrorKind.TIMEOUT
            429, in 500..599 -> UserErrorKind.SERVER_ERROR
            else -> UserErrorKind.UNKNOWN
        }
    }

    private fun extractHttpStatusCode(message: String): Int? {
        val match = HTTP_STATUS_IN_MESSAGE_REGEX.find(message) ?: return null
        return match.groupValues.getOrNull(1)?.toIntOrNull()
    }

    private fun isStorageFullMessage(message: String): Boolean {
        val lower = message.lowercase(Locale.US)
        return "enospc" in lower ||
            "no space left" in lower ||
            "not enough space" in lower ||
            "disk full" in lower ||
            "storage full" in lower
    }

    private fun isTimeoutMessage(message: String): Boolean {
        val lower = message.lowercase(Locale.US)
        return "timed out" in lower || "timeout" in lower
    }

    private fun isNoInternetMessage(message: String): Boolean {
        val lower = message.lowercase(Locale.US)
        return "unable to resolve host" in lower ||
            "network is unreachable" in lower ||
            "no address associated with hostname" in lower ||
            "failed to connect" in lower
    }

    private fun isSslMessage(message: String): Boolean {
        val lower = message.lowercase(Locale.US)
        return "sslhandshake" in lower ||
            "certpathvalidatorexception" in lower ||
            "trust anchor" in lower
    }

    private fun causeChain(root: Throwable): List<Throwable> {
        val chain = ArrayList<Throwable>(4)
        val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var current: Throwable? = root
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH && visited.add(current)) {
            chain.add(current)
            current = current.cause
            depth++
        }
        return chain
    }
}
