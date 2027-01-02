package com.yenaly.han1meviewer.logic.network

import android.os.Build
import android.util.Log
import com.yenaly.han1meviewer.Preferences
import okhttp3.OkHttpClient
import org.conscrypt.Conscrypt
import org.conscrypt.DomainEncryptionMode
import org.conscrypt.NetworkSecurityPolicy
import org.conscrypt.metrics.CertificateTransparencyVerificationReason
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

/**
 * Android 15 和 16 的系统 TLS 没有 ECH。这两档系统在打开开关后，
 * 只让 hanime1.me、hanimeone.me 和 javchu.com 改走应用内置的 Conscrypt，并写入 ECH 配置。
 * Android 17 及以上继续使用系统 ECH。
 */
internal object JavchuEchTls {

    private const val TAG = "JavchuEchTls"

    fun apply(builder: OkHttpClient.Builder) {
        if (!Preferences.useJavchuEch) return
        if (!needsBundledConscrypt()) return
        if (!Conscrypt.isAvailable()) {
            Log.w(TAG, "bundled Conscrypt is unavailable")
            return
        }
        val trustManager = EchTrustManager(defaultTrustManager())
        builder.sslSocketFactory(EchSocketFactory(trustManager), trustManager)
    }

    private fun needsBundledConscrypt(): Boolean {
        return Build.VERSION.SDK_INT in 35..36
    }

    private fun defaultTrustManager(): X509TrustManager {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        return factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    private class EchSocketFactory(
        trustManager: X509TrustManager,
    ) : SSLSocketFactory() {
        private val platform: SSLSocketFactory =
            SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }.socketFactory

        private val conscrypt: SSLSocketFactory by lazy {
            val context = SSLContext.getInstance("TLS", Conscrypt.newProvider())
            context.init(null, arrayOf(trustManager), null)
            context.socketFactory
        }

        override fun getDefaultCipherSuites(): Array<String> = platform.defaultCipherSuites

        override fun getSupportedCipherSuites(): Array<String> = platform.supportedCipherSuites

        override fun createSocket(socket: Socket, host: String, port: Int, autoClose: Boolean): Socket {
            if (!shouldEncrypt(host)) {
                return platform.createSocket(socket, host, port, autoClose)
            }
            val sslSocket = conscrypt.createSocket(socket, host, port, autoClose) as SSLSocket
            val config = HttpsEchLookup.lookupEchConfig(host)
                ?: throw javax.net.ssl.SSLHandshakeException("$host ECH config unavailable")
            Conscrypt.setEchConfigList(sslSocket, config)
            Log.i(TAG, "$host ECH applied via Conscrypt, config ${config.size} bytes")
            return sslSocket
        }

        override fun createSocket(host: String, port: Int): Socket {
            val address = HDns().lookup(host).first()
            return createSocket(Socket(address, port), host, port, true)
        }

        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket {
            val address = HDns().lookup(host).first()
            return createSocket(Socket(address, port, localHost, localPort), host, port, true)
        }

        override fun createSocket(host: InetAddress, port: Int): Socket {
            return platform.createSocket(host, port)
        }

        override fun createSocket(
            address: InetAddress,
            port: Int,
            localAddress: InetAddress,
            localPort: Int,
        ): Socket {
            return platform.createSocket(address, port, localAddress, localPort)
        }

        private fun shouldEncrypt(host: String): Boolean {
            return Preferences.useJavchuEch && HttpsEchLookup.supportsEch(host)
        }
    }

    /**
     * Conscrypt 只有在信任管理器给出 ENABLED 策略时才会真正写入 ECH。
     * Android 16 的系统策略仍是关闭，所以这里单独打开。
     * 方法名必须保持 getNetworkSecurityPolicy，Conscrypt 会按这个名字反射调用。
     */
    private class EchTrustManager(
        private val delegate: X509TrustManager,
    ) : X509ExtendedTrustManager() {
        @Suppress("unused")
        fun getNetworkSecurityPolicy(): NetworkSecurityPolicy = EchEnabledPolicy

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
            delegate.checkClientTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            delegate.checkServerTrusted(chain, authType)
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) {
            extended()?.checkClientTrusted(chain, authType, socket) ?: delegate.checkClientTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) {
            extended()?.checkServerTrusted(chain, authType, socket) ?: delegate.checkServerTrusted(chain, authType)
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) {
            extended()?.checkClientTrusted(chain, authType, engine) ?: delegate.checkClientTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) {
            extended()?.checkServerTrusted(chain, authType, engine) ?: delegate.checkServerTrusted(chain, authType)
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers

        private fun extended(): X509ExtendedTrustManager? = delegate as? X509ExtendedTrustManager
    }

    private object EchEnabledPolicy : NetworkSecurityPolicy {
        override fun isCertificateTransparencyVerificationRequired(hostname: String): Boolean = false

        override fun getCertificateTransparencyVerificationReason(
            hostname: String,
        ): CertificateTransparencyVerificationReason = CertificateTransparencyVerificationReason.UNKNOWN

        override fun getDomainEncryptionMode(hostname: String): DomainEncryptionMode = DomainEncryptionMode.ENABLED
    }
}
