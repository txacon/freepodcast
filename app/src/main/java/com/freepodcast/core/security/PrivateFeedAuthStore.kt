package com.freepodcast.core.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class FeedAuthType {
    NONE,
    BASIC,
    BEARER,
}

data class FeedAuthCredential(
    val type: FeedAuthType,
    val username: String = "",
    val secret: String = "",
)

@Serializable
private data class StoredFeedCredential(
    val type: String,
    val username: String = "",
    val secret: String = "",
)

/**
 * Stores HTTP Basic and Bearer credentials for private podcast feeds encrypted at rest via
 * Android Keystore (`AES/GCM/NoPadding`), failing closed if Keystore encryption is unavailable.
 *
 * Maintains volatile in-memory scoped lookup entries governed by [AuthHeaderScopePolicy] so
 * OkHttp request interception has an O(1) fast-path when no authenticated feeds are configured
 * and strictly enforces HTTPS origin and directory path-prefix scoping.
 */
class PrivateFeedAuthStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val credentialsByUrl = HashMap<String, FeedAuthCredential>()

    private val loadLatch = CountDownLatch(1)

    @Volatile
    private var cachedKey: SecretKey? = null

    @Volatile
    private var headersByUrl = ConcurrentHashMap<String, String>()

    @Volatile
    private var cachedScopedEntries: List<AuthHeaderScopePolicy.ScopedAuthEntry> = emptyList()

    init {
        Thread(
            {
                try {
                    loadFromPrefs()
                } finally {
                    loadLatch.countDown()
                }
            },
            "FreePodcast-AuthInit",
        ).apply {
            isDaemon = true
            start()
        }
    }

    private fun ensureLoaded() {
        if (loadLatch.count == 0L) return
        var interrupted = false
        while (true) {
            try {
                loadLatch.await()
                break
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt()
        }
    }

    fun saveCredential(feedUrl: String, credential: FeedAuthCredential) {
        val normalizedUrl = normalizeFeedUrl(feedUrl) ?: return
        val header = buildAuthorizationHeader(credential)
        if (credential.type == FeedAuthType.NONE || header == null) {
            removeCredential(normalizedUrl)
            return
        }

        ensureLoaded()
        synchronized(lock) {
            val previous = credentialsByUrl[normalizedUrl]
            credentialsByUrl[normalizedUrl] = credential
            try {
                persistToPrefs()
            } catch (t: Throwable) {
                if (previous != null) {
                    credentialsByUrl[normalizedUrl] = previous
                } else {
                    credentialsByUrl.remove(normalizedUrl)
                }
                throw t
            }
            rebuildCachesLocked(credentialsByUrl)
        }
    }

    fun removeCredential(feedUrl: String) {
        val normalizedUrl = normalizeFeedUrl(feedUrl) ?: return
        ensureLoaded()
        synchronized(lock) {
            val previous = credentialsByUrl.remove(normalizedUrl)
            if (previous != null) {
                try {
                    persistToPrefs()
                } catch (t: Throwable) {
                    credentialsByUrl[normalizedUrl] = previous
                    throw t
                }
                rebuildCachesLocked(credentialsByUrl)
            }
        }
    }

    fun clearAll() {
        ensureLoaded()
        synchronized(lock) {
            credentialsByUrl.clear()
            prefs.edit()
                .remove(KEY_AUTH_ENTRIES)
                .remove(KEY_FALLBACK_SECRET)
                .apply()
            rebuildCachesLocked(credentialsByUrl)
        }
    }

    fun hasCredential(feedUrl: String): Boolean {
        ensureLoaded()
        if (headersByUrl.isEmpty()) return false
        val normalizedUrl = normalizeFeedUrl(feedUrl) ?: return false
        return headersByUrl.containsKey(normalizedUrl)
    }

    fun getAuthorizationHeader(url: String): String? {
        ensureLoaded()
        val entries = cachedScopedEntries
        if (entries.isEmpty()) return null
        return AuthHeaderScopePolicy.resolveHeaderForUrl(url, entries)
    }

    fun getAuthorizationHeaderForFeed(feedUrl: String): String? {
        ensureLoaded()
        val entries = cachedScopedEntries
        if (entries.isEmpty()) return null
        val canonicalKey = AuthHeaderScopePolicy.canonicalUrlKey(feedUrl) ?: return null
        return entries.firstOrNull { it.canonicalUrl == canonicalKey }?.header
    }

    private fun loadFromPrefs() {
        synchronized(lock) {
            credentialsByUrl.clear()
            val encodedPayload = prefs.getString(KEY_AUTH_ENTRIES, null)
            var needsLegacyMigration = false
            if (!encodedPayload.isNullOrBlank()) {
                needsLegacyMigration = encodedPayload.startsWith(LEGACY_PREFIX_RAW) ||
                    encodedPayload.startsWith(LEGACY_PREFIX_FALLBACK_V1)
                val decryptedJson = decryptPayload(encodedPayload)
                if (!decryptedJson.isNullOrBlank()) {
                    runCatching {
                        json.decodeFromString(storedMapSerializer, decryptedJson)
                    }.getOrNull()?.forEach { (url, stored) ->
                        val type = runCatching { FeedAuthType.valueOf(stored.type) }.getOrNull()
                            ?: return@forEach
                        val normalizedUrl = normalizeFeedUrl(url) ?: return@forEach
                        val cred = FeedAuthCredential(
                            type = type,
                            username = stored.username,
                            secret = stored.secret,
                        )
                        if (type != FeedAuthType.NONE && buildAuthorizationHeader(cred) != null) {
                            credentialsByUrl[normalizedUrl] = cred
                        }
                    }
                }
            }
            rebuildCachesLocked(credentialsByUrl)
            if (needsLegacyMigration) {
                runCatching {
                    persistToPrefs()
                    prefs.edit().remove(KEY_FALLBACK_SECRET).apply()
                }
            }
        }
    }

    private fun persistToPrefs() {
        if (credentialsByUrl.isEmpty()) {
            prefs.edit().remove(KEY_AUTH_ENTRIES).apply()
            return
        }
        val serializable = credentialsByUrl.mapValues { (_, cred) ->
            StoredFeedCredential(
                type = cred.type.name,
                username = cred.username,
                secret = cred.secret,
            )
        }
        val rawJson = json.encodeToString(storedMapSerializer, serializable)
        val encrypted = encryptPayload(rawJson)
        prefs.edit().putString(KEY_AUTH_ENTRIES, encrypted).apply()
    }

    private fun rebuildCachesLocked(map: Map<String, FeedAuthCredential> = credentialsByUrl) {
        val nextByUrl = ConcurrentHashMap<String, String>(map.size)
        val nextScoped = ArrayList<AuthHeaderScopePolicy.ScopedAuthEntry>(map.size)
        map.forEach { (feedUrl, cred) ->
            val header = buildAuthorizationHeader(cred) ?: return@forEach
            nextByUrl[feedUrl] = header
            val (isHttps, origin, path) = AuthHeaderScopePolicy.normalizeOriginAndPath(feedUrl)
                ?: return@forEach
            nextScoped.add(
                AuthHeaderScopePolicy.ScopedAuthEntry(
                    canonicalUrl = "$origin$path",
                    origin = origin,
                    pathPrefix = if (isHttps) AuthHeaderScopePolicy.directoryPathPrefix(path) else "",
                    header = header,
                    isHttps = isHttps,
                ),
            )
        }
        headersByUrl = nextByUrl
        cachedScopedEntries = nextScoped
    }

    private fun encryptPayload(plaintext: String): String {
        val plaintextBytes = plaintext.toByteArray(Charsets.UTF_8)
        val keystoreKey = getOrCreateKeystoreKey()
            ?: throw IllegalStateException("Secure storage unavailable")
        return encryptAesGcm(PREFIX_KEYSTORE_V1, keystoreKey, plaintextBytes)
            ?: throw IllegalStateException("Secure storage unavailable")
    }

    private fun decryptPayload(payload: String): String? {
        return when {
            payload.startsWith(PREFIX_KEYSTORE_V1) -> {
                val key = getOrCreateKeystoreKey() ?: return null
                decryptAesGcm(payload.removePrefix(PREFIX_KEYSTORE_V1), key)
            }
            payload.startsWith(LEGACY_PREFIX_FALLBACK_V1) -> {
                val key = readExistingFallbackKey() ?: return null
                decryptAesGcm(payload.removePrefix(LEGACY_PREFIX_FALLBACK_V1), key)
            }
            payload.startsWith(LEGACY_PREFIX_RAW) -> {
                runCatching {
                    val bytes = Base64.getDecoder().decode(payload.removePrefix(LEGACY_PREFIX_RAW))
                    String(bytes, Charsets.UTF_8)
                }.getOrNull()
            }
            else -> null
        }
    }

    private fun encryptAesGcm(prefix: String, key: SecretKey, plaintext: ByteArray): String? {
        return runCatching {
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext)
            val encoder = Base64.getEncoder()
            "$prefix${encoder.encodeToString(iv)}:${encoder.encodeToString(ciphertext)}"
        }.getOrNull()
    }

    private fun decryptAesGcm(encoded: String, key: SecretKey): String? {
        return runCatching {
            val sep = encoded.indexOf(':')
            if (sep <= 0) return null
            val decoder = Base64.getDecoder()
            val iv = decoder.decode(encoded.substring(0, sep))
            val ciphertext = decoder.decode(encoded.substring(sep + 1))
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun getOrCreateKeystoreKey(): SecretKey? {
        cachedKey?.let { return it }
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) {
                cachedKey = existing
                return existing
            }

            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE,
            )
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(AES_KEY_BITS)
                .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey().also { cachedKey = it }
        }.getOrNull()
    }

    private fun readExistingFallbackKey(): SecretKey? {
        return runCatching {
            val existing = prefs.getString(KEY_FALLBACK_SECRET, null)
            if (existing.isNullOrBlank()) return null
            val raw = Base64.getDecoder().decode(existing)
            SecretKeySpec(raw, "AES")
        }.getOrNull()
    }

    companion object {
        private const val PREFS_NAME = "freepodcast_private_auth"
        private const val KEY_ALIAS = "freepodcast_feed_auth_v1"
        private const val KEY_AUTH_ENTRIES = "auth_entries_v1"
        private const val KEY_FALLBACK_SECRET = "fallback_aes_key_v1"

        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val AES_KEY_BITS = 256
        private const val GCM_TAG_BITS = 128

        private const val PREFIX_KEYSTORE_V1 = "v1:"
        private const val LEGACY_PREFIX_FALLBACK_V1 = "f1:"
        private const val LEGACY_PREFIX_RAW = "r1:"

        private val PRIVATE_QUERY_PARAM_REGEX =
            Regex("(?:[?&])(auth|token|key|pass)=", RegexOption.IGNORE_CASE)

        private val PRIVATE_HOST_PATH_MARKERS = listOf(
            "patreon.com/rss/",
            "substack.com/feed/podcast",
            "memberful",
            "supercast",
            "supportingcast",
            "transistor.fm",
        )

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private val storedMapSerializer =
            MapSerializer(String.serializer(), StoredFeedCredential.serializer())

        @Volatile
        private var instance: PrivateFeedAuthStore? = null

        fun getInstance(context: Context): PrivateFeedAuthStore {
            return instance ?: synchronized(this) {
                instance ?: PrivateFeedAuthStore(context.applicationContext).also { instance = it }
            }
        }

        fun isLikelyPrivateFeedUrl(url: String): Boolean {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return false
            if (extractEmbeddedBasicAuth(trimmed).second != null) return true
            if (PRIVATE_QUERY_PARAM_REGEX.containsMatchIn(trimmed)) return true
            val lower = trimmed.lowercase(Locale.ROOT)
            return PRIVATE_HOST_PATH_MARKERS.any { lower.contains(it) }
        }

        fun extractEmbeddedBasicAuth(rawUrl: String): Pair<String, FeedAuthCredential?> {
            val trimmed = rawUrl.trim()
            val schemeSep = trimmed.indexOf("://")
            if (schemeSep <= 0) return trimmed to null

            val authorityStart = schemeSep + 3
            val authorityEnd = findAuthorityEnd(trimmed, authorityStart)
            val authority = trimmed.substring(authorityStart, authorityEnd)
            val atIndex = authority.lastIndexOf('@')
            if (atIndex <= 0) return trimmed to null

            val userInfo = authority.substring(0, atIndex)
            val hostPort = authority.substring(atIndex + 1)
            if (hostPort.isBlank()) return trimmed to null

            val colonIndex = userInfo.indexOf(':')
            if (colonIndex < 0) return trimmed to null

            val username = percentDecodeUtf8(userInfo.substring(0, colonIndex))
            val secret = percentDecodeUtf8(userInfo.substring(colonIndex + 1))
            if (username.isEmpty() && secret.isEmpty()) return trimmed to null

            val cleanUrl = buildString(trimmed.length) {
                append(trimmed, 0, authorityStart)
                append(hostPort)
                append(trimmed, authorityEnd, trimmed.length)
            }
            return cleanUrl to FeedAuthCredential(
                type = FeedAuthType.BASIC,
                username = username,
                secret = secret,
            )
        }

        fun buildAuthorizationHeader(credential: FeedAuthCredential): String? {
            return when (credential.type) {
                FeedAuthType.NONE -> null
                FeedAuthType.BASIC -> {
                    if (credential.username.isEmpty() && credential.secret.isEmpty()) {
                        null
                    } else {
                        val raw = "${credential.username}:${credential.secret}"
                        val encoded = Base64.getEncoder()
                            .encodeToString(raw.toByteArray(Charsets.UTF_8))
                        "Basic $encoded"
                    }
                }
                FeedAuthType.BEARER -> {
                    val token = credential.secret.trim()
                    if (token.isEmpty()) null else "Bearer $token"
                }
            }
        }

        internal fun normalizeFeedUrl(rawUrl: String): String? {
            val stripped = extractEmbeddedBasicAuth(rawUrl).first.trim()
            if (stripped.isEmpty()) return null
            val fragmentIdx = stripped.indexOf('#')
            val withoutFragment = if (fragmentIdx >= 0) stripped.substring(0, fragmentIdx) else stripped

            val schemeSep = withoutFragment.indexOf("://")
            if (schemeSep <= 0) return null

            val scheme = withoutFragment.substring(0, schemeSep).lowercase(Locale.ROOT)
            val authorityStart = schemeSep + 3
            val authorityEnd = findAuthorityEnd(withoutFragment, authorityStart)
            val authority = withoutFragment.substring(authorityStart, authorityEnd)
                .lowercase(Locale.ROOT)
            if (authority.isBlank()) return null

            return buildString(withoutFragment.length) {
                append(scheme)
                append("://")
                append(authority)
                append(withoutFragment, authorityEnd, withoutFragment.length)
            }
        }

        internal fun extractHost(rawUrl: String): String? {
            val stripped = extractEmbeddedBasicAuth(rawUrl).first.trim()
            val schemeSep = stripped.indexOf("://")
            if (schemeSep <= 0) return null
            val authorityStart = schemeSep + 3
            val authorityEnd = findAuthorityEnd(stripped, authorityStart)
            val authority = stripped.substring(authorityStart, authorityEnd)
            if (authority.isBlank()) return null

            val hostOnly = if (authority.startsWith("[")) {
                val closeBracket = authority.indexOf(']')
                if (closeBracket > 0) authority.substring(0, closeBracket + 1) else authority
            } else {
                val colon = authority.indexOf(':')
                if (colon >= 0) authority.substring(0, colon) else authority
            }
            return hostOnly.lowercase(Locale.ROOT).takeIf { it.isNotBlank() }
        }

        private fun findAuthorityEnd(url: String, startIndex: Int): Int {
            for (i in startIndex until url.length) {
                val c = url[i]
                if (c == '/' || c == '?' || c == '#') return i
            }
            return url.length
        }

        private fun percentDecodeUtf8(value: String): String {
            if (!value.contains('%')) return value
            val out = ByteArrayOutputStream(value.length)
            var i = 0
            while (i < value.length) {
                val c = value[i]
                if (c == '%' && i + 2 < value.length) {
                    val hi = Character.digit(value[i + 1], 16)
                    val lo = Character.digit(value[i + 2], 16)
                    if (hi >= 0 && lo >= 0) {
                        out.write((hi shl 4) or lo)
                        i += 3
                        continue
                    }
                }
                val charBytes = value.substring(i, i + 1).toByteArray(Charsets.UTF_8)
                out.write(charBytes)
                i += 1
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        }
    }
}
