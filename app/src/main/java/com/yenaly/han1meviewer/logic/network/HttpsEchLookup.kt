package com.yenaly.han1meviewer.logic.network

import android.util.Base64
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * 为 ECH 站点提供配置。国内系统 DNS 可能污染 HTTPS 记录，
 * 所以握手先用缓存或内置的 Cloudflare 配置，再在后台用 DoH 刷新。
 */
internal object HttpsEchLookup {

    private const val TAG = "HttpsEchLookup"
    private const val CACHE_MS = 10 * 60 * 1000L

    /**
     * Cloudflare 当前公共 ECH 配置。hanime1.me 的 HTTPS 记录不带 ech，
     * 但握手时接受这份配置。
     */
    private const val CLOUDFLARE_FALLBACK_ECH =
        "AEX+DQBB2QAgACDDgpRE/Ajxrj6N8xM7fzztl7arSYPlUNYfojAfxHYCbwAEAAEAAQASY2xvdWRmbGFyZS1lY2guY29tAAA="

    private val fallbackConfig: ByteArray by lazy {
        Base64.decode(CLOUDFLARE_FALLBACK_ECH, Base64.DEFAULT)
    }

    private data class CacheEntry(
        val config: ByteArray,
        val savedAtMs: Long,
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val refreshing = ConcurrentHashMap.newKeySet<String>()
    private val refreshExecutor = Executors.newSingleThreadExecutor()

    fun supportsEch(hostname: String): Boolean {
        return hostname.equals("hanime1.me", ignoreCase = true) ||
            hostname.equals("hanimeone.me", ignoreCase = true) ||
            hostname.equals("javchu.com", ignoreCase = true)
    }

    fun lookupEchConfig(hostname: String): ByteArray? {
        if (!supportsEch(hostname)) return null
        val key = hostname.lowercase()
        val now = System.currentTimeMillis()
        val cached = cache[key]
        if (cached != null && now - cached.savedAtMs < CACHE_MS) {
            return cached.config
        }
        cache[key] = CacheEntry(fallbackConfig, now)
        refreshInBackground(key)
        Log.i(TAG, "using bundled Cloudflare ECH config for $hostname")
        return fallbackConfig
    }

    private fun refreshInBackground(hostname: String) {
        if (!refreshing.add(hostname)) return
        refreshExecutor.execute {
            try {
                val live = EchDohClient.queryEchConfig(hostname)
                if (live != null && live.isNotEmpty()) {
                    cache[hostname] = CacheEntry(live, System.currentTimeMillis())
                    Log.i(TAG, "refreshed ECH config for $hostname, ${live.size} bytes")
                }
            } catch (e: Exception) {
                Log.w(TAG, "ECH config refresh failed for $hostname: ${e.message}")
            } finally {
                refreshing.remove(hostname)
            }
        }
    }
}
