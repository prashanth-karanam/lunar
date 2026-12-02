package com.lunar.music

import android.app.Application
import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.imageLoader
import coil.memory.MemoryCache
import com.lunar.music.service.LunarPlayerCoordinator
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class LunarApp : Application(), ImageLoaderFactory {
    lateinit var coordinator: LunarPlayerCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        coordinator = LunarPlayerCoordinator(this)
    }

    override fun newImageLoader(): ImageLoader {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            // Cover art comes from a handful of CDNs; a small shared pool is enough.
            .connectionPool(ConnectionPool(4, 5, TimeUnit.MINUTES))
            .build()
        return ImageLoader.Builder(this)
            .okHttpClient(okHttp)
            .memoryCache {
                MemoryCache.Builder(this)
                    // 12% of the app heap instead of Coil's 25% default. Every byte dropped
                    // here is a bitmap that can be re-decoded from the 64 MB disk cache.
                    .maxSizePercent(0.12)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("lunar_cover_cache"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            // Covers are opaque, so RGB_565 halves the decoded bitmap footprint with no
            // visible difference at the sizes Lunar draws them.
            .bitmapConfig(Bitmap.Config.RGB_565)
            .crossfade(160)
            .respectCacheHeaders(false)
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::coordinator.isInitialized) {
            coordinator.onMemoryPressure(level)
        }
        val cache = imageLoader.memoryCache
        if (level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE) {
            cache?.clear()
        } else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            cache?.trimMemory(level)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (::coordinator.isInitialized) {
            coordinator.onMemoryPressure(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        }
        imageLoader.memoryCache?.clear()
    }

    override fun onTerminate() {
        coordinator.engine.shutdown()
        super.onTerminate()
    }
}
