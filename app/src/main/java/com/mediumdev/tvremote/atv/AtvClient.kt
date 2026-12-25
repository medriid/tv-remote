package com.mediumdev.tvremote.atv

import java.io.Closeable
import java.util.concurrent.LinkedBlockingQueue
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

enum class Press(val code: Int) { Down(1), Up(2), Short(3) }

/** The text field that is open on the TV. */
data class TvField(val label: String, val value: String, val counter: Int)

/**
 * One connection to a TV's remote service (port 6466), after pairing. [run] reads until the
 * connection ends; everything sent goes out in order from its own thread, so no caller waits.
 */
class AtvClient(
    private val identity: Identity,
    private val host: String,
    private val pin: String?,
    private val listener: Listener,
    private val port: Int = PORT
) : Closeable {

    interface Listener {
        fun onReady() {}
        fun onPower(on: Boolean) {}
        fun onVolume(level: Int, max: Int, muted: Boolean) {}
        fun onApp(packageName: String) {}
        /** A text field took the focus, changed, or (null) let it go. */
        fun onField(field: TvField?) {}
        /** The TV listens: speech can be sent for this session. */
        fun onVoice(session: Int) {}
    }

    private val queue = LinkedBlockingQueue<ByteArray>()
    @Volatile private var socket: SSLSocket? = null
    @Volatile private var closed = false
    @Volatile private var ready = false
    private var features = WANTED
    private var imeCounter = 0
    private var fieldCounter = 0

    val canTalk get() = features and VOICE != 0

    /** Connects and stays until the connection ends, which is always an exception. */
    fun run() {
        val s = identity.connect(host, port, pin)
        socket = s
        if (closed) { s.close(); return }
        // The TV asks for a sign of life every five seconds.
        s.soTimeout = SILENCE
        val writer = thread(name = "tv-send", isDaemon = true) {
            try {
                val out = s.outputStream
                while (true) {
                    val next = queue.take()
                    if (next === END) break
                    out.write(next)
                    out.flush()
                }
            } catch (_: Exception) {
                runCatching { s.close() }
            }
        }
        try {
            while (true) handle(ProtoMessage.read(s.inputStream))
        } finally {
            queue.clear()
            queue.put(END)
            runCatching { s.close() }
            writer.join(500)
        }
    }

    override fun close() {
        closed = true
        // (Closing waits for a write in progress: not on the caller's thread.)
        socket?.let { s -> thread(isDaemon = true) { runCatching { s.close() } } }
    }

    fun key(code: Int, press: Press = Press.Short) = send { message(10) { int(1, code); int(2, press.code) } }

    /** Opens a link, or an app by "market://launch?id=package". */
    fun open(link: String) = send { message(90) { string(1, link) } }

    /** Types at the cursor of the field that is open on the TV. */
    fun type(text: String) = send {
        message(21) {
            int(1, imeCounter)
            int(2, fieldCounter)
            message(3) {
                int(1, 1)
                message(2) { int(1, text.length); int(2, text.length); string(3, text) }
            }
        }
    }

    fun beginVoice(session: Int) = send { message(30) { int(1, session) } }
    fun voice(session: Int, samples: ByteArray) = send { message(31) { int(1, session); bytes(2, samples) } }
    fun endVoice(session: Int) = send { message(32) { int(1, session) } }

    /** Everything queued so far has left, or [millis] have passed. */
    fun flush(millis: Long) {
        val until = System.nanoTime() + millis * 1_000_000
        while (queue.isNotEmpty() && System.nanoTime() < until) Thread.sleep(10)
        Thread.sleep(120)
    }

    private fun send(build: ProtoWriter.() -> Unit) { if (!closed) queue.offer(ProtoWriter().apply(build).framed()) }

    private fun handle(m: ProtoMessage) {
        when {
            8 in m -> send { message(9) { int(1, m.message(8)?.int(1) ?: 0) } }
            1 in m -> {
                features = WANTED and (m.message(1)?.int(1) ?: WANTED)
                send { message(1) { int(1, features); message(2) { int(3, 1); string(4, "1"); string(5, "atvremote"); string(6, "1.0.0") } } }
            }
            2 in m -> send { message(2) { int(1, features) } }
            40 in m -> {
                if (!ready) { ready = true; listener.onReady() }
                listener.onPower(m.message(40)?.bool(1) == true)
            }
            50 in m -> m.message(50)?.let { listener.onVolume(it.int(7), it.int(6), it.bool(8)) }
            20 in m -> m.message(20)?.let { inject ->
                inject.message(1)?.let { app ->
                    imeCounter = app.int(1)
                    val name = app.string(12)
                    if (name.isNotEmpty()) listener.onApp(name)
                }
                val field = inject.message(2)
                field?.let { fieldCounter = it.int(1) }
                listener.onField(field?.let(::fieldOf))
            }
            22 in m -> m.message(22)?.message(2)?.let { fieldCounter = it.int(1); listener.onField(fieldOf(it)) }
            21 in m -> m.message(21)?.let {
                if (imeCounter == 0) imeCounter = it.int(1)
                if (fieldCounter == 0) fieldCounter = it.int(2)
            }
            30 in m -> listener.onVoice(m.message(30)?.int(1) ?: 0)
        }
    }

    private fun fieldOf(m: ProtoMessage) = TvField(m.string(6), m.string(2), m.int(1))

    companion object {
        const val PORT = 6466
        private const val SILENCE = 16_000
        private const val VOICE = 1 shl 3
        // Pings, keys, typing, voice, power, volume and links.
        private const val WANTED = (1 shl 0) or (1 shl 1) or (1 shl 2) or VOICE or (1 shl 5) or (1 shl 6) or (1 shl 9)
        private val END = ByteArray(0)
    }
}
