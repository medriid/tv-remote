package com.mediumdev.tvremote.atv

import java.io.Closeable
import java.io.IOException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLSocket

/**
 * Pairing with a TV (port 6467). [start] makes the TV show a six-character code, [finish] sends
 * back what the person typed. Everything blocks: call it off the main thread.
 */
class Pairing(private val identity: Identity, private val host: String, private val port: Int = PORT) : Closeable {
    private var socket: SSLSocket? = null

    val certificate: X509Certificate get() = socket!!.session.peerCertificates[0] as X509Certificate

    /** Opens the pairing; the TV now shows its code. [clientName] is what the TV calls this phone. */
    fun start(clientName: String) {
        val s = identity.connect(host, port, null)
        socket = s
        s.soTimeout = ANSWER_TIMEOUT
        send { message(10) { string(1, "atvremote"); string(2, clientName) } }
        expect(11)
        send { message(20) { message(1) { int(1, HEXADECIMAL); int(2, CODE_LENGTH) }; int(3, INPUT) } }
        expect(20)
        send { message(30) { message(1) { int(1, HEXADECIMAL); int(2, CODE_LENGTH) }; int(2, INPUT) } }
        expect(31)
    }

    /** False when the code has a typing mistake: it can be tried again. */
    fun finish(code: String): Boolean {
        val secret = Identity.secret(identity.certificate, certificate, code) ?: return false
        send { message(40) { bytes(1, secret) } }
        expect(41)
        return true
    }

    override fun close() { runCatching { socket?.close() } }

    private fun send(build: ProtoWriter.() -> Unit) {
        val out = socket!!.outputStream
        out.write(ProtoWriter().int(1, 2).int(2, OK).apply(build).framed())
        out.flush()
    }

    private fun expect(field: Int): ProtoMessage {
        val message = ProtoMessage.read(socket!!.inputStream)
        val status = message.int(2)
        if (status != OK) throw IOException("The TV answered $status")
        if (field !in message) throw IOException("Unexpected answer")
        return message
    }

    companion object {
        const val PORT = 6467
        const val CODE_LENGTH = 6
        private const val ANSWER_TIMEOUT = 10_000
        private const val OK = 200
        private const val HEXADECIMAL = 3
        private const val INPUT = 1
    }
}
