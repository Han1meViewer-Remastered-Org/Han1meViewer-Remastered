package com.yenaly.han1meviewer.logic.network

import android.util.Log
import com.yenaly.han1meviewer.HanimeConstants.HANIME_HOSTNAME
import com.yenaly.han1meviewer.Preferences
import okhttp3.Dns
import okhttp3.dnsoverhttps.DnsOverHttps
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * @project Han1meViewer
 * @author Yenaly Liew
 * @time 2024/03/10 010 17:01
 */
class HDns : Dns {

    private data class DohRuntimeConfig(
        val url: String,
        val bootstrapIps: List<String>,
        val timeoutSeconds: Int,
    )

    @Volatile
    private var cachedDohConfig: DohRuntimeConfig? = null

    @Volatile
    private var cachedDohDns: Dns? = null

    companion object {

        private val cloudFlareIps = listOf(
            "172.64.229.154", "162.159.0.1", "108.162.192.1", "172.64.33.1", "104.19.0.1",
            "2606:4700:3035::ac43:bb8d", "2606:4700:3030::6815:746", "2606:4700:3030::6815:714"
        )

        /** 这组地址只钉主站。javchu.com 不在同一组边缘上，没有自定义 IP 时走正常解析。 */
        private val pinnedHostnames = setOf("hanime1.me", "hanime1.com", "hanimeone.me")

        private val getchuIps = listOf("210.155.150.166", "210.155.150.145")

        private const val GETCHU_HOSTNAME = "www.getchu.com"

        private val echExecutor = Executors.newFixedThreadPool(4)

        private const val ECH_ADDRESS_CACHE_MS = 5 * 60 * 1000L

        private data class EchAddressCache(
            val ips: List<String>,
            val savedAtMs: Long,
        )

        private val echAddressCache = ConcurrentHashMap<String, EchAddressCache>()

        /** 移动网络的系统 DNS 会污染这些域名，ECH 必须先拿到真实的 Cloudflare 地址。 */
        private val echFallbackIps = mapOf(
            "hanime1.me" to listOf("104.26.8.104", "104.26.9.104", "172.67.74.156"),
            "hanimeone.me" to listOf("104.21.43.14", "172.67.215.214"),
            "javchu.com" to listOf("104.21.7.70", "172.67.187.141"),
        )

        /**
         * 解析自定义 IP 列表，逗号分隔
         */
        fun parseCustomIps(raw: String): List<String> {
            return raw.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }

        /**
         * 验证自定义 IP 列表格式是否有效
         * @return 无效 IP 的错误信息列表，为空表示全部有效
         */
        fun validateCustomHosts(raw: String): List<String> {
            val errors = mutableListOf<String>()
            if (raw.isBlank()) return errors
            val ips = parseCustomIps(raw)
            if (ips.isEmpty()) {
                errors.add("No IP addresses entered")
                return errors
            }
            ips.forEach { ip ->
                if (!isValidIpAddress(ip)) {
                    errors.add("Invalid IP address: \"$ip\"")
                }
            }
            return errors
        }

        private fun isValidIpAddress(ip: String): Boolean {
            return runCatching {
                val addr = InetAddress.getByName(ip)
                addr.hostAddress == ip || addr.hostAddress == ip.removePrefix("[")
                    .removeSuffix("]")
            }.getOrDefault(false)
        }
    }

    override fun newCall(request: Dns.Request): Dns.Call {
        if (!shouldUseJavchuEch(request.hostname)) {
            return super.newCall(request)
        }
        return JavchuEchDnsCall(request)
    }

    override fun lookup(hostname: String): List<InetAddress> {
        if (hostname == GETCHU_HOSTNAME) {
            return getchuIps.map {
                InetAddress.getByAddress(hostname, InetAddress.getByName(it).address)
            }
        }

        if (shouldUseJavchuEch(hostname)) {
            return lookupEchHost(hostname)
        }

        if (Preferences.useBuiltInHosts && HANIME_HOSTNAME.contains(hostname)) {
            val customIps = resolveCustomIps()
            if (!customIps.isNullOrEmpty()) {
                return addressesFor(hostname, customIps)
            }
            if (hostname in pinnedHostnames) {
                return addressesFor(hostname, cloudFlareIps)
            }
        }

        val dohUrl = DohConfig.resolveUrl()
        if (!dohUrl.isNullOrBlank()) {
            return runCatching { lookupByDoH(dohUrl, hostname) }
                .getOrElse {
                    Log.w("DOH", "lookup failed for $hostname: ${it.message}")
                    Dns.SYSTEM.lookup(hostname)
                }
        }

        return Dns.SYSTEM.lookup(hostname)
    }

    private fun lookupEchHost(hostname: String): List<InetAddress> {
        if (Preferences.useBuiltInHosts) {
            val customIps = resolveCustomIps()
            if (!customIps.isNullOrEmpty()) {
                return addressesFor(hostname, customIps)
            }
        }
        val key = hostname.lowercase()
        val now = System.currentTimeMillis()
        val cached = echAddressCache[key]
        if (cached != null && now - cached.savedAtMs < ECH_ADDRESS_CACHE_MS) {
            return addressesFor(hostname, cached.ips)
        }
        val resolved = runCatching { EchDohClient.queryIpv4(hostname) }
            .onFailure { Log.w("HDns", "ECH DoH failed for $hostname: ${it.message}") }
            .getOrNull()
        if (!resolved.isNullOrEmpty()) {
            echAddressCache[key] = EchAddressCache(resolved, now)
            Log.i("HDns", "ECH DNS $hostname -> ${resolved.joinToString()}")
            return addressesFor(hostname, resolved)
        }
        val fallback = echFallbackIps[key] ?: throw UnknownHostException(hostname)
        Log.w("HDns", "ECH DNS fallback for $hostname")
        return addressesFor(hostname, fallback)
    }

    private fun lookupByDoH(dohUrl: String, hostname: String): List<InetAddress> {
        val config = DohRuntimeConfig(
            url = dohUrl,
            bootstrapIps = DohConfig.bootstrapIps(),
            timeoutSeconds = DohConfig.timeoutSeconds(),
        )
        val dns = getOrCreateDohDns(config)
        return dns.lookup(hostname)
    }

    fun lookupByDoHOnly(hostname: String): List<InetAddress> {
        val dohUrl = DohConfig.resolveUrl() ?: error("DoH is disabled")
        return lookupByDoH(dohUrl, hostname)
    }

    private fun getOrCreateDohDns(config: DohRuntimeConfig): Dns {
        val currentDns = cachedDohDns
        if (currentDns != null && cachedDohConfig == config) return currentDns

        synchronized(this) {
            val dnsAgain = cachedDohDns
            if (dnsAgain != null && cachedDohConfig == config) return dnsAgain

            val client = OkHttpClient.Builder()
                .connectTimeout(config.timeoutSeconds.toLong(), TimeUnit.SECONDS)
                .readTimeout(config.timeoutSeconds.toLong(), TimeUnit.SECONDS)
                .build()
            val bootstrapHosts = config.bootstrapIps.mapNotNull { ip ->
                runCatching { InetAddress.getByName(ip) }.getOrNull()
            }
            val dnsBuilder = DnsOverHttps.Builder()
                .client(client)
                .url(config.url.toHttpUrl())
                .includeIPv6(true)
                .post(false)
                .resolvePrivateAddresses(true)
                .resolvePublicAddresses(true)
            if (bootstrapHosts.isNotEmpty()) {
                dnsBuilder.bootstrapDnsHosts(bootstrapHosts)
            }
            val dns = dnsBuilder.build()

            cachedDohConfig = config
            cachedDohDns = dns
            return dns
        }
    }

    fun getCDNList(host: String): List<String> {
        return runCatching {
            lookup(host).mapNotNull { it.hostAddress }.distinct()
        }.getOrDefault(emptyList())
    }

    private val addressCache = ConcurrentHashMap<String, List<InetAddress>>()

    /** IPv4 放前面，避免没有 IPv6 的网络先去连那几个 v6 地址。 */
    private fun addressesFor(hostname: String, ips: List<String>): List<InetAddress> {
        val ordered = ips.sortedBy { if (it.contains(':')) 1 else 0 }
        val key = hostname + "\u0000" + ordered.joinToString(",")
        return addressCache.getOrPut(key) {
            ordered.map { ip ->
                InetAddress.getByAddress(hostname, InetAddress.getByName(ip).address)
            }
        }
    }

    @Volatile
    private var cachedCustomIps: List<String>? = null

    @Volatile
    private var cachedCustomIpsRaw: String? = null

    private fun resolveCustomIps(): List<String>? {
        val raw = Preferences.customHostsData
        if (raw.isBlank()) return null
        if (raw == cachedCustomIpsRaw && cachedCustomIps != null) {
            return cachedCustomIps
        }
        val result = parseCustomIps(raw)
        cachedCustomIpsRaw = raw
        cachedCustomIps = result
        return result
    }

    private fun shouldUseJavchuEch(hostname: String): Boolean {
        return Preferences.useJavchuEch &&
            HttpsEchLookup.supportsEch(hostname) &&
            android.os.Build.VERSION.SDK_INT >= 35
    }

    private inner class JavchuEchDnsCall(
        override val request: Dns.Request,
    ) : Dns.Call {
        @Volatile
        private var canceled = false

        override fun enqueue(callback: Dns.Callback) {
            echExecutor.execute {
                if (canceled) return@execute
                try {
                    val addresses = lookup(request.hostname)
                    if (canceled) return@execute
                    val records = mutableListOf<Dns.Record>()
                    addresses.forEach { address ->
                        records += Dns.Record.IpAddress(request.hostname, address)
                    }
                    val ech = HttpsEchLookup.lookupEchConfig(request.hostname)
                    if (ech != null && ech.isNotEmpty()) {
                        records += Dns.Record.ServiceMetadata(
                            hostname = request.hostname,
                            port = request.port,
                            echConfigList = ech.toByteString(),
                        )
                        Log.i("HDns", "${request.hostname} ECH enabled, config ${ech.size} bytes")
                    } else {
                        Log.w("HDns", "${request.hostname} ECH requested but no config available")
                    }
                    if (!canceled) callback.onRecords(this, true, records)
                } catch (e: Exception) {
                    if (!canceled) {
                        callback.onFailure(
                            this,
                            e as? IOException ?: IOException(e.message, e),
                        )
                    }
                }
            }
        }

        override fun cancel() {
            canceled = true
        }

        override fun isCanceled(): Boolean = canceled
    }
}
