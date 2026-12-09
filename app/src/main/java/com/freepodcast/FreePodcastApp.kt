package com.freepodcast

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.freepodcast.core.network.OkHttpFactory
import com.freepodcast.data.worker.FeedSyncWorker

class FreePodcastApp : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        // Enqueue battery-aware periodic sync (Wi-Fi + battery not low, every 12h).
        // No analytics, crash reporters, or background polling services are initialized.
        FeedSyncWorker.schedulePeriodicSync(this)
    }

    /**
     * Forces Coil 3 to reuse the shared [OkHttpFactory] client and HTTP cache instead of
     * spawning a second OkHttpClient, ConnectionPool, and dispatcher thread pool.
     */
    override fun newImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { OkHttpFactory.getClient(context) },
                    ),
                )
            }
            .build()
    }
}
