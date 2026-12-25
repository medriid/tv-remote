package com.mediumdev.tvremote.atv

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager

/** This phone's own key and certificate: what a TV remembers when it is paired. */
class Identity(val key: PrivateKey, val certificate: X509Certificate) {

    /**
     * A connection to a TV. [pin] is the fingerprint seen when it was paired: any other
     * certificate is refused. Without one (while pairing) the code on the screen proves who it is.
     */
    fun connect(host: String, port: Int, pin: String?, timeout: Int = CONNECT_TIMEOUT): SSLSocket {
        val context = SSLContext.getInstance("TLS")
        context.init(arrayOf(Keys()), arrayOf(Trust(pin)), SecureRandom())
        val plain = Socket()
        try {
            plain.tcpNoDelay = true
            plain.connect(InetSocketAddress(host, port), timeout)
            plain.soTimeout = HANDSHAKE_TIMEOUT
            val socket = context.socketFactory.createSocket(plain, host, port, true) as SSLSocket
            socket.startHandshake()
            return socket
        } catch (e: Exception) {
            runCatching { plain.close() }
            throw e
        }
    }

    private inner class Keys : X509KeyManager {
        override fun chooseClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
        override fun getClientAliases(type: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun getServerAliases(type: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun chooseServerAlias(type: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
        override fun getCertificateChain(alias: String?) = arrayOf(certificate)
        override fun getPrivateKey(alias: String?) = key
    }

    private class Trust(private val pin: String?) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, type: String?) = throw CertificateException()
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, type: String?) {
            val seen = chain?.firstOrNull() ?: throw CertificateException("No certificate")
            if (pin != null && fingerprint(seen) != pin) throw CertificateException(CHANGED)
        }
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    }

    companion object {
        private const val ALIAS = "remote"
        private const val CONNECT_TIMEOUT = 3500
        private const val HANDSHAKE_TIMEOUT = 8000
        const val CHANGED = "Not the TV this phone was paired with"

        fun fingerprint(certificate: X509Certificate): String =
            MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it) }

        fun load(key: ByteArray, certificate: ByteArray) = Identity(
            KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(key)),
            parse(certificate)
        )

        /** A new key with a certificate it signs itself. */
        fun create(name: String = "tvremote"): Identity {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val sha256Rsa = Der.seq(Der.oid(0x2a, 0x86, 0x48, 0x86, 0xf7, 0x0d, 0x01, 0x01, 0x0b), Der.NULL)
            val subject = Der.seq(Der.tag(0x31, Der.seq(Der.oid(0x55, 0x04, 0x03), Der.tag(0x0c, name.toByteArray()))))
            val body = Der.seq(
                Der.tag(0xa0, Der.int(BigInteger.valueOf(2))),
                Der.int(BigInteger(64, SecureRandom()).setBit(62)),
                sha256Rsa,
                subject,
                Der.seq(Der.tag(0x17, "200101000000Z".toByteArray()), Der.tag(0x17, "491231235959Z".toByteArray())),
                subject,
                pair.public.encoded
            )
            val signature = Signature.getInstance("SHA256withRSA").run { initSign(pair.private); update(body); sign() }
            val certificate = Der.seq(body, sha256Rsa, Der.tag(0x03, byteArrayOf(0) + signature))
            return Identity(pair.private, parse(certificate))
        }

        private fun parse(certificate: ByteArray) = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certificate)) as X509Certificate

        /**
         * What proves that the person holding the phone sees the TV: a hash of both certificates
         * and the code. The code's first byte is a check on the rest, so a typing mistake is
         * noticed here (null) without the TV ending the pairing.
         */
        fun secret(client: X509Certificate, server: X509Certificate, code: String): ByteArray? {
            if (!Regex("[0-9a-fA-F]{6}").matches(code)) return null
            val bytes = code.chunked(2).map { it.toInt(16).toByte() }
            val hash = MessageDigest.getInstance("SHA-256").run {
                for (certificate in listOf(client, server)) {
                    val key = certificate.publicKey as RSAPublicKey
                    update(key.modulus.unsigned())
                    update(key.publicExponent.unsigned())
                }
                update(bytes.drop(1).toByteArray())
                digest()
            }
            return hash.takeIf { it[0] == bytes[0] }
        }

        private fun BigInteger.unsigned() = toByteArray().let { if (it[0] == 0.toByte() && it.size > 1) it.copyOfRange(1, it.size) else it }
    }
}

/** Just enough DER to write one certificate. */
private object Der {
    val NULL = byteArrayOf(5, 0)
    fun oid(vararg bytes: Int) = tag(6, ByteArray(bytes.size) { bytes[it].toByte() })
    fun int(value: BigInteger) = tag(2, value.toByteArray())
    fun seq(vararg parts: ByteArray) = tag(0x30, *parts)
    fun tag(tag: Int, vararg parts: ByteArray): ByteArray {
        val size = parts.sumOf { it.size }
        val out = ByteArrayOutputStream()
        out.write(tag)
        when {
            size < 0x80 -> out.write(size)
            size < 0x100 -> { out.write(0x81); out.write(size) }
            else -> { out.write(0x82); out.write(size shr 8); out.write(size and 0xff) }
        }
        parts.forEach { out.write(it) }
        return out.toByteArray()
    }
}
