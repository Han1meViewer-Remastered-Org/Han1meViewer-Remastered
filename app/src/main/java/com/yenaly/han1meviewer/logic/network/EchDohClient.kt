package com.yenaly.han1meviewer.logic.network

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

/**
 * ECH 站点专用的 DoH 客户端。复用连接，并走应用自己的代理选择。
 */
internal object EchDohClient {

    private const val DOH_URL = "https://doh.pub/dns-query"
    private val bootstrapIps = listOf("1.12.12.12", "120.53.53.53")
    private val dnsMessage = "application/dns-message".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .proxySelector(HProxySelector())
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    if (hostname == "doh.pub") {
                        return bootstrapIps.map { InetAddress.getByName(it) }
                    }
                    return Dns.SYSTEM.lookup(hostname)
                }
            })
            .build()
    }

    fun queryIpv4(hostname: String): List<String> {
        val url = "$DOH_URL?name=$hostname&type=A".toHttpUrl()
        val request = Request.Builder()
            .url(url)
            .header("accept", "application/dns-json")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("DoH HTTP ${response.code}")
            val body = response.body.string()
            val json = org.json.JSONObject(body)
            if (json.optInt("Status", -1) != 0) throw IOException("DoH status ${json.optInt("Status")}")
            val answers = json.optJSONArray("Answer") ?: throw IOException("DoH answer missing")
            val ips = buildList {
                for (index in 0 until answers.length()) {
                    val item = answers.getJSONObject(index)
                    if (item.optInt("type") != 1) continue
                    val ip = item.optString("data")
                    if (isIpv4(ip)) add(ip)
                }
            }
            if (ips.isEmpty()) throw IOException("DoH returned no IPv4 address")
            return ips
        }
    }

    fun queryEchConfig(hostname: String): ByteArray? {
        val query = buildHttpsQuery(hostname)
        val request = Request.Builder()
            .url(DOH_URL)
            .header("accept", "application/dns-message")
            .post(query.toRequestBody(dnsMessage))
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body.bytes()
            return parseEch(body)
        }
    }

    private fun isIpv4(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        return parts.all { part -> part.toIntOrNull() in 0..255 }
    }

    private fun buildHttpsQuery(hostname: String): ByteArray {
        val name = encodeName(hostname)
        val out = ByteArray(12 + name.size + 4)
        val buf = ByteBuffer.wrap(out)
        buf.putShort(0x4543)
        buf.putShort(0x0100)
        buf.putShort(1)
        buf.putShort(0)
        buf.putShort(0)
        buf.putShort(0)
        buf.put(name)
        buf.putShort(65)
        buf.putShort(1)
        return out
    }

    private fun encodeName(hostname: String): ByteArray {
        val labels = hostname.trim('.').split('.')
        val size = labels.sumOf { it.length + 1 } + 1
        val out = ByteArray(size)
        var offset = 0
        for (label in labels) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out[offset++] = bytes.size.toByte()
            bytes.copyInto(out, offset)
            offset += bytes.size
        }
        out[offset] = 0
        return out
    }

    private fun parseEch(message: ByteArray): ByteArray? {
        if (message.size < 12) return null
        val id = ((message[0].toInt() and 0xff) shl 8) or (message[1].toInt() and 0xff)
        val flags = ((message[2].toInt() and 0xff) shl 8) or (message[3].toInt() and 0xff)
        if (id != 0x4543 || flags and 0x8000 == 0 || flags and 0x000f != 0) return null
        val buf = ByteBuffer.wrap(message)
        buf.position(4)
        val questions = buf.short.toInt() and 0xffff
        val answers = buf.short.toInt() and 0xffff
        buf.position(12)
        repeat(questions) {
            skipName(message, buf)
            buf.short
            buf.short
        }
        repeat(answers) {
            skipName(message, buf)
            val type = buf.short.toInt() and 0xffff
            buf.short
            buf.int
            val rdLength = buf.short.toInt() and 0xffff
            val start = buf.position()
            if (type == 65) {
                val ech = parseHttpsEch(message, start, rdLength)
                if (ech != null) return ech
            }
            buf.position(start + rdLength)
        }
        return null
    }

    private fun parseHttpsEch(message: ByteArray, start: Int, rdLength: Int): ByteArray? {
        val buf = ByteBuffer.wrap(message, start, rdLength)
        buf.short
        skipName(message, buf)
        val end = start + rdLength
        while (buf.position() + 4 <= end) {
            val key = buf.short.toInt() and 0xffff
            val len = buf.short.toInt() and 0xffff
            if (buf.position() + len > end) return null
            if (key == 5) {
                val value = ByteArray(len)
                buf.get(value)
                return value
            }
            buf.position(buf.position() + len)
        }
        return null
    }

    private fun skipName(message: ByteArray, buf: ByteBuffer) {
        while (buf.hasRemaining()) {
            val len = buf.get().toInt() and 0xff
            if (len == 0) return
            if (len and 0xc0 == 0xc0) {
                buf.get()
                return
            }
            buf.position(buf.position() + len)
        }
    }
}
