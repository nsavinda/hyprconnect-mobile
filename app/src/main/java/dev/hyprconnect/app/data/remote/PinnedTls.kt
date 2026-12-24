package dev.hyprconnect.app.data.remote

import dev.hyprconnect.app.data.local.CertificateStore
import java.net.InetSocketAddress
import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

/** Accepts exactly the certificates the user verified while pairing. */
class PinnedTrustManager(
    private val pins: () -> Collection<X509Certificate>
) : X509TrustManager {
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("No certificate presented")
        if (pins().none { it.encoded.contentEquals(leaf.encoded) }) {
            throw CertificateException("Certificate does not belong to a paired desktop")
        }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
        throw CertificateException("Not a server")

    override fun getAcceptedIssuers(): Array<X509Certificate> = pins().toTypedArray()
}

/**
 * Accepts any certificate. Only for the pairing connection, where the user
 * verifies the certificate by comparing codes, and which carries nothing but
 * the pairing exchange itself.
 */
private object UnverifiedTrustManager : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
    override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
}

/** Opens TLS 1.3 connections that present this phone's identity certificate. */
class TlsConnector(private val certificateStore: CertificateStore) {

    fun openPinned(host: String, port: Int, pin: X509Certificate, timeoutMs: Int): SSLSocket =
        open(host, port, PinnedTrustManager { listOf(pin) }, timeoutMs)

    fun openForPairing(host: String, port: Int, timeoutMs: Int): SSLSocket =
        open(host, port, UnverifiedTrustManager, timeoutMs)

    private fun open(host: String, port: Int, trust: TrustManager, timeoutMs: Int): SSLSocket {
        val context = SSLContext.getInstance("TLSv1.3")
        context.init(arrayOf(IdentityKeyManager()), arrayOf(trust), SecureRandom())
        val socket = context.socketFactory.createSocket() as SSLSocket
        try {
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            socket.enabledProtocols = arrayOf("TLSv1.3")
            socket.soTimeout = timeoutMs
            socket.startHandshake()
            socket.soTimeout = 0
            socket.keepAlive = true
            return socket
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
    }

    private inner class IdentityKeyManager : X509ExtendedKeyManager() {
        private val alias = certificateStore.getAlias()

        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = alias
        override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = alias
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(alias)
        override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(certificateStore.getSelfCertificate())
        override fun getPrivateKey(alias: String?): PrivateKey = certificateStore.getSelfPrivateKey()
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
        override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?): String? = null
    }
}
