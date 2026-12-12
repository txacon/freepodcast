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
    const val APP_USER_AGENT = "FreePodcast/1.0 (Android; +https://freepodcast.local)"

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
            .addInterceptor { chain ->
                val original = chain.request()
                val request = if (original.isHttps && original.header("Authorization") == null) {
                    val authHeader = authStore.getAuthorizationHeader(original.url.toString())
                    if (authHeader != null) {
                        original.newBuilder()
                            .header("Authorization", authHeader)
                            .build()
                    } else {
                        original
                    }
                } else {
                    original
                }
                chain.proceed(request)
            }
            .build()
    }
}
