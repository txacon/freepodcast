package com.freepodcast

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowRgb565
import coil3.request.crossfade
import com.freepodcast.core.device.DeviceMemoryProfile
import com.freepodcast.core.network.OkHttpFactory
import com.freepodcast.data.worker.AutoBackupWorker
import com.freepodcast.data.worker.FeedSyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath
import java.io.File

class FreePodcastApp : Application(), SingletonImageLoader.Factory {

    private val appInitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Enqueue battery-aware periodic sync (Wi-Fi + battery not low, every 12h) off the main
        // thread so WorkManager SQLite initialization never blocks cold-start Frame 1.
        // No analytics, crash reporters, or background polling services are initialized.
        appInitScope.launch {
            FeedSyncWorker.schedulePeriodicSync(this@FreePodcastApp)
            AutoBackupWorker.schedulePeriodicBackup(this@FreePodcastApp)
        }
    }

    /**
     * Forces Coil 3 to reuse the shared [OkHttpFactory] client and HTTP cache instead of
     * spawning a second OkHttpClient, ConnectionPool, and dispatcher thread pool, while sizing
     * the bitmap memory cache and pixel format to match [DeviceMemoryProfile].
     */
    override fun newImageLoader(context: Context): ImageLoader {
        val (_, budget) = DeviceMemoryProfile.detect(context)
        return ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, budget.coilMemoryPercent)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(context.cacheDir, "image_cache").toOkioPath())
                    .maxSizeBytes(budget.coilDiskCacheBytes)
                    .build()
            }
            .allowRgb565(budget.useRgb565Images)
            .crossfade(false)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { OkHttpFactory.getClient(context) },
                    ),
                )
            }
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            OkHttpFactory.evictIdleConnections()
            SingletonImageLoader.get(this).memoryCache?.clear()
        }
    }
}
