package com.freepodcast.core.network

import android.content.Context
import com.freepodcast.core.security.PrivateFeedAuthStore
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Single shared network and JSON configuration for the entire process:
 * - ExoPlayer streaming (OkHttpDataSource)
 * - RSS / OPML fetching & conditional 304 caching
 * - Multi-source directory APIs (Radio Browser, fyyd, iTunes, Podcast Index)
 * - Coil 3 image loading (via SingletonImageLoader.Factory)
 *
 * Sharing one OkHttpClient prevents duplicate connection pools, TLS handshakes, and
 * background dispatcher threads, letting the network radio return to idle sooner.
 */
object OkHttpFactory {

    private const val HTTP_CACHE_SIZE_BYTES = 16L * 1024L * 1024L // 16 MiB
    const val APP_NAME = "FreePodcast"
    const val APP_VERSION = "1.0"
    const val APP_WEBSITE_URL = "https://github.com/txacon/freepodcast"
    const val PRIVACY_POLICY_URL = "$APP_WEBSITE_URL/blob/main/PRIVACY.md"
    const val APP_USER_AGENT = "$APP_NAME/$APP_VERSION (Android; +$APP_WEBSITE_URL)"

    val json: Json by lazy(LazyThreadSafetyMode.PUBLICATION) {
        Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            isLenient = true
        }
    }

    @Volatile
    private var sharedClient: OkHttpClient? = null

    fun getClient(context: Context): OkHttpClient {
        return sharedClient ?: synchronized(this) {
            sharedClient ?: buildClient(context.applicationContext).also { sharedClient = it }
        }
    }

    fun evictIdleConnections() {
        sharedClient?.connectionPool?.evictAll()
    }

    private fun buildClient(appContext: Context): OkHttpClient {
        val cacheDir = File(appContext.cacheDir, "http_cache")
        val authStore = PrivateFeedAuthStore.getInstance(appContext)
        return OkHttpClient.Builder()
            .cache(Cache(cacheDir, HTTP_CACHE_SIZE_BYTES))
            .connectionPool(ConnectionPool(5, 3, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val request = if (original.header("User-Agent") == null) {
                    original.newBuilder()
                        .header("User-Agent", APP_USER_AGENT)
                        .build()
                } else {
                    original
                }
                chain.proceed(request)
            }
            .addNetworkInterceptor { chain ->
                val req = chain.request()
                val isExternalSignedApi = req.header("X-Auth-Key") != null
                val updatedRequest = if (!isExternalSignedApi) {
                    val scopedAuth = authStore.getAuthorizationHeader(req.url.toString())
                    when {
                        scopedAuth != null && req.header("Authorization") != scopedAuth ->
                            req.newBuilder()
                                .header("Authorization", scopedAuth)
                                .build()
                        scopedAuth == null && req.header("Authorization") != null ->
                            req.newBuilder()
                                .removeHeader("Authorization")
                                .build()
                        else -> req
                    }
                } else {
                    req
                }
                chain.proceed(updatedRequest)
            }
            .build()
    }
}
