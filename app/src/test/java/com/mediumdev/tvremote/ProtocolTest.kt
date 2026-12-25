package com.mediumdev.tvremote

import com.mediumdev.tvremote.atv.AtvClient
import com.mediumdev.tvremote.atv.Identity
import com.mediumdev.tvremote.atv.Keys
import com.mediumdev.tvremote.atv.Pairing
import com.mediumdev.tvremote.atv.Press
import com.mediumdev.tvremote.atv.ProtoMessage
import com.mediumdev.tvremote.atv.ProtoWriter
import com.mediumdev.tvremote.atv.TvField
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class ProtocolTest {
    private val phone = Identity.create()

    @Test fun messagesSurviveTheWire() {
        val long = "x".repeat(300)
        val sent = ProtoWriter().int(1, 300).int(2, -1).string(12, long).message(3) { bool(1, true); bytes(2, byteArrayOf(0, -1)) }.framed()
        val got = ProtoMessage.read(ByteArrayInputStream(sent))
        assertEquals(300, got.int(1))
        assertEquals(-1, got.int(2))
        assertEquals(long, got.string(12))
        assertTrue(got.message(3)!!.bool(1))
        assertArrayEquals(byteArrayOf(0, -1), got.message(3)!!.bytes(2))
        assertFalse(9 in got)
    }

    @Test fun brokenMessagesAreRefused() {
        assertThrows(IOException::class.java) { ProtoMessage.parse(byteArrayOf(0x0a, 0x7f, 1)) }
        assertThrows(IOException::class.java) { ProtoMessage.read(ByteArrayInputStream(byteArrayOf(-1, -1, -1, -1, 0x0f))) }
        assertThrows(IOException::class.java) { ProtoMessage.read(ByteArrayInputStream(byteArrayOf(5, 1))) }
    }

    @Test fun aSavedIdentityIsTheSame() {
        val again = Identity.load(phone.key.encoded, phone.certificate.encoded)
        assertEquals(phone.certificate, again.certificate)
        phone.certificate.verify(phone.certificate.publicKey)
        assertEquals(64, Identity.fingerprint(again.certificate).length)
    }

    private fun pairingTv() = FakeTv { socket ->
        fun answer(field: Int, inside: ProtoWriter.() -> Unit = {}) = say(socket) { int(1, 2); int(2, 200); message(field, inside) }
        hear(socket); answer(11)
        hear(socket); answer(20) { message(1) { int(1, 3); int(2, 6) } }
        hear(socket); answer(31)
        val secret = hear(socket).message(40)!!.bytes(1)!!
        val right = secret.contentEquals(hash(phone!!, byteArrayOf(0x3c, 0x7f)))
        if (right) answer(41) else say(socket) { int(1, 2); int(2, 402) }
    }

    @Test fun pairsWithTheCodeOnTheScreen() = pairingTv().use { tv ->
        val pairing = Pairing(phone, "127.0.0.1", tv.port)
        pairing.start("Someone's phone")
        assertEquals("Someone's phone", tv.next().message(10)!!.string(2))
        val code = tv.code(phone.certificate)
        // One wrong character is noticed on the phone, and the same pairing goes on.
        assertFalse(pairing.finish(code.dropLast(1) + if (code.last() == '0') '1' else '0'))
        assertFalse(pairing.finish("ZZZZZZ"))
        assertTrue(pairing.finish(code.lowercase()))
        assertEquals(tv.identity.certificate, pairing.certificate)
        pairing.close()
    }

    private class Ears : AtvClient.Listener {
        val events = LinkedBlockingQueue<Any?>()
        override fun onReady() { events += "ready" }
        override fun onPower(on: Boolean) { events += "power $on" }
        override fun onVolume(level: Int, max: Int, muted: Boolean) { events += "volume $level/$max $muted" }
        override fun onApp(packageName: String) { events += packageName }
        override fun onField(field: TvField?) { events += field ?: "no field" }
        override fun onVoice(session: Int) { events += "voice $session" }
        fun next(): Any? = events.poll(3, TimeUnit.SECONDS) ?: error("Nothing came")
    }

    @Test fun talksToATv() = FakeTv { socket ->
        say(socket) { message(1) { int(1, 639); message(2) { string(1, "TV") } } }
        hear(socket)
        say(socket) { message(2) {} }
        hear(socket)
        say(socket) { message(40) { bool(1, true) } }
        say(socket) { message(50) { int(6, 100); int(7, 31); bool(8, false) } }
        say(socket) { message(8) { int(1, 77) } }
        hear(socket)
        say(socket) { message(20) { message(1) { int(1, 4); string(12, "com.example.tv") }; message(2) { int(1, 9); string(2, "abc"); string(6, "Search") } } }
        while (true) hear(socket)
    }.use { tv ->
        val ears = Ears()
        val client = AtvClient(phone, "127.0.0.1", Identity.fingerprint(tv.identity.certificate), ears, tv.port)
        val run = thread { runCatching { client.run() } }
        assertEquals("ready", ears.next())
        assertEquals("power true", ears.next())
        assertEquals("volume 31/100 false", ears.next())
        assertEquals("com.example.tv", ears.next())
        assertEquals(TvField("Search", "abc", 9), ears.next())
        assertTrue(client.canTalk)

        val features = tv.next().message(1)!!.int(1)
        assertEquals("only what both sides can do", features, features and 639)
        assertEquals(features, tv.next().message(2)!!.int(1))
        assertEquals("the ping's own number comes back", 77, tv.next().message(9)!!.int(1))

        client.key(Keys.HOME)
        client.key(Keys.OK, Press.Down)
        client.type("né😀")
        client.open("https://example.com")
        client.voice(5, ByteArray(20_000) { 1 })
        tv.next().message(10)!!.let { assertEquals(3, it.int(1)); assertEquals(3, it.int(2)) }
        tv.next().message(10)!!.let { assertEquals(23, it.int(1)); assertEquals(1, it.int(2)) }
        tv.next().message(21)!!.let {
            assertEquals(4, it.int(1)); assertEquals(9, it.int(2))
            assertEquals("né😀", it.message(3)!!.message(2)!!.string(3))
        }
        assertEquals("https://example.com", tv.next().message(90)!!.string(1))
        assertEquals(20_000, tv.next().message(31)!!.bytes(2)!!.size)
        client.close()
        run.join(3000)
        assertFalse("closing ends it", run.isAlive)
    }

    @Test fun anotherTvAtTheSameAddressIsRefused() = FakeTv { }.use { tv ->
        val other = Identity.fingerprint(Identity.create().certificate)
        val error = assertThrows(Exception::class.java) { AtvClient(phone, "127.0.0.1", other, Ears(), tv.port).run() }
        assertTrue(generateSequence<Throwable>(error) { it.cause }.any { Identity.CHANGED in it.message.orEmpty() })
    }

    @Test fun aSecretNeedsSixHexadecimals() {
        val tv = Identity.create()
        for (code in listOf("", "12345", "1234567", "12 456", "GGGGGG")) assertNull(Identity.secret(phone.certificate, tv.certificate, code))
    }
}
