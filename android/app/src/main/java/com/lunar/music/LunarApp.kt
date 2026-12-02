package com.lunar.music

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.lunar.music.service.LunarPlayerCoordinator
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
            .build()
        return ImageLoader.Builder(this)
            .okHttpClient(okHttp)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("lunar_cover_cache"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .crossfade(160)
            .respectCacheHeaders(false)
            .build()
    }

    override fun onTerminate() {
        coordinator.engine.shutdown()
        super.onTerminate()
    }
}
