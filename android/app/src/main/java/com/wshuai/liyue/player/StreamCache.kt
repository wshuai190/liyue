package com.wshuai.liyue.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * Keeps streamed audio on the phone after it was played, so hearing a song again or seeking
 * back needs neither a new address lookup nor the network. Bounded: the least recently played
 * audio is dropped first. Only one instance may exist per process.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal object StreamCache {
    const val MAX_BYTES = 512L * 1024 * 1024
    @Volatile private var cache: SimpleCache? = null

    fun get(ctx: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(
            File(ctx.applicationContext.cacheDir, "stream-audio"),
            LeastRecentlyUsedCacheEvictor(MAX_BYTES),
            StandaloneDatabaseProvider(ctx.applicationContext),
        ).also { cache = it }
    }

    /** Bytes currently held. */
    fun used(ctx: Context): Long = runCatching { get(ctx).cacheSpace }.getOrDefault(0L)

    /** Drops everything that is cached; what is playing is simply read from the network again. */
    fun clear(ctx: Context) {
        val c = get(ctx)
        runCatching { c.keys.toList().forEach(c::removeResource) }
    }

    /**
     * Streamed items are read through the cache, with [upstream] (the resolver) only asked for
     * what is missing; everything else (local files) is read by [local] as before.
     */
    fun factory(ctx: Context, local: DataSource.Factory, upstream: DataSource.Factory): DataSource.Factory {
        val cached = CacheDataSource.Factory().setCache(get(ctx)).setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DataSource.Factory { Routing(local.createDataSource(), cached.createDataSource()) }
    }

    /** Sends each request to the cache or straight to the local reader, by its address. */
    private class Routing(private val local: DataSource, private val cached: DataSource) : DataSource {
        private var active: DataSource? = null
        override fun addTransferListener(listener: TransferListener) {
            local.addTransferListener(listener); cached.addTransferListener(listener)
        }
        override fun open(dataSpec: DataSpec): Long {
            val pick = if (isStreamUri(dataSpec.uri)) cached else local
            active = pick
            return pick.open(dataSpec)
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            checkNotNull(active).read(buffer, offset, length)
        override fun getUri(): Uri? = active?.uri
        override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders ?: emptyMap()
        override fun close() { try { active?.close() } finally { active = null } }
    }
}
