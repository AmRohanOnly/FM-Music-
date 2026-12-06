package com.fmmusic.client.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Shared thread-safe HTTP client pool and bounded LRU/TTL memory cache utilities.
 */
object SharedNetworkClient {
    private val connectionPool = ConnectionPool(8, 5, TimeUnit.MINUTES)

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(connectionPool)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val httpClient: HttpClient by lazy {
        HttpClient(OkHttp) {
            engine {
                preconfigured = okHttpClient
            }
        }
    }

    fun createJsonHttpClient(jsonConfig: Json): HttpClient {
        return HttpClient(OkHttp) {
            engine {
                preconfigured = okHttpClient
            }
            install(ContentNegotiation) {
                json(jsonConfig)
            }
        }
    }

    fun close() {
        runCatching { httpClient.close() }
        runCatching { connectionPool.evictAll() }
        runCatching { okHttpClient.dispatcher.executorService.shutdown() }
    }
}

internal class BoundedMemoryCache<K : Any, V : Any>(
    private val maxEntries: Int,
    private val ttlMs: Long = 0L
) {
    private data class CacheEntry<V>(
        val value: V,
        val insertedAtMs: Long
    )

    private val lock = Any()
    private val map = object : LinkedHashMap<K, CacheEntry<V>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, CacheEntry<V>>?): Boolean {
            return size > maxEntries
        }
    }

    operator fun get(key: K): V? {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val entry = map[key] ?: return null
            if (ttlMs > 0L && now - entry.insertedAtMs > ttlMs) {
                map.remove(key)
                return null
            }
            return entry.value
        }
    }

    operator fun set(key: K, value: V) {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            map[key] = CacheEntry(value = value, insertedAtMs = now)
        }
    }

    fun remove(key: K) {
        synchronized(lock) {
            map.remove(key)
        }
    }

    fun clear() {
        synchronized(lock) {
            map.clear()
        }
    }
}
