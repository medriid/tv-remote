package com.mediumdev.tvremote

import com.mediumdev.tvremote.atv.Identity
import com.mediumdev.tvremote.atv.ProtoMessage
import com.mediumdev.tvremote.atv.ProtoWriter
import java.net.Socket
import java.security.MessageDigest
import java.security.Principal
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

/** A TV that speaks just enough of the remote protocol to test against, on a port of its own. */
class FakeTv(val identity: Identity = Identity.create("fake"), private val talk: FakeTv.(SSLSocket) -> Unit) : AutoCloseable {
    private val server: SSLServerSocket
    val port get() = server.localPort
    /** What the phone sent. */
    val heard = LinkedBlockingQueue<ProtoMessage>()
    @Volatile var phone: X509Certificate? = null
    @Volatile var trouble: Throwable? = null

    init {
        val keys = object : X509KeyManager {
            override fun chooseClientAlias(t: Array<out String>?, i: Array<out Principal>?, s: Socket?) = null
            override fun getClientAliases(t: String?, i: Array<out Principal>?): Array<String>? = null
            override fun getServerAliases(t: String?, i: Array<out Principal>?) = arrayOf("tv")
            override fun chooseServerAlias(t: String?, i: Array<out Principal>?, s: Socket?) = "tv".takeIf { t == "RSA" }
            override fun getCertificateChain(a: String?) = arrayOf(identity.certificate)
            override fun getPrivateKey(a: String?) = identity.key
        }
        val trust = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>, type: String?) { phone = chain[0] }
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, type: String?) = error("not a client")
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        val context = SSLContext.getInstance("TLS").apply { init(arrayOf(keys), arrayOf(trust), null) }
        server = context.serverSocketFactory.createServerSocket(0) as SSLServerSocket
        server.needClientAuth = true
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() as SSLSocket }.getOrNull() ?: break
                try { socket.startHandshake(); talk(socket) } catch (e: Throwable) { trouble = e }
            }
        }
    }

    fun say(socket: SSLSocket, build: ProtoWriter.() -> Unit) { socket.outputStream.write(ProtoWriter().apply(build).framed()); socket.outputStream.flush() }
    fun hear(socket: SSLSocket): ProtoMessage = ProtoMessage.read(socket.inputStream).also(heard::add)
    fun next(): ProtoMessage = heard.poll(3, TimeUnit.SECONDS) ?: error("The phone sent nothing (${trouble ?: "no error"})")

    /** The code this TV would show, whose first byte checks the rest. */
    fun code(phone: X509Certificate, rest: ByteArray = byteArrayOf(0x3c, 0x7f)): String =
        (byteArrayOf(hash(phone, rest)[0]) + rest).joinToString("") { "%02X".format(it) }

    fun hash(phone: X509Certificate, rest: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run {
        fun number(n: java.math.BigInteger) = n.toString(16).let { if (it.length % 2 == 1) "0$it" else it }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        for (c in listOf(phone, identity.certificate)) (c.publicKey as RSAPublicKey).let { update(number(it.modulus)); update(number(it.publicExponent)) }
        digest(rest)
    }

    override fun close() = server.close()
}
