package com.mediumdev.tvremote.system

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * The phone's microphone for the TV's assistant: 16-bit mono at 8 kHz, as the TV wants it. The
 * microphone opens with the button, before the TV is ready, so the first word is never lost.
 */
class Voice(
    private val send: (Int, ByteArray) -> Unit,
    private val begin: (Int) -> Unit,
    private val end: (Int) -> Unit,
    private val level: (Float) -> Unit
) {
    private class Take { @Volatile var on = true; @Volatile var session = 0 }
    @Volatile private var take: Take? = null

    /** Needs the microphone permission. */
    @SuppressLint("MissingPermission")
    fun prepare() {
        stop()
        val mine = Take()
        take = mine
        thread(name = "tv-voice", isDaemon = true) {
            val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), CHUNK)
            val recorder = runCatching {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size * 2)
            }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED } ?: return@thread
            try {
                recorder.startRecording()
                val chunk = ByteArray(CHUNK)
                val waiting = ArrayDeque<ByteArray>()
                var filled = 0
                val started = System.nanoTime()
                while (mine.on) {
                    val n = recorder.read(chunk, filled, minOf(STEP, CHUNK - filled))
                    if (n <= 0) break
                    level(loudness(chunk, filled, n))
                    filled += n
                    if (filled == CHUNK) { waiting += chunk.copyOf(); filled = 0 }
                    if (mine.session != 0) while (waiting.isNotEmpty()) send(mine.session, waiting.removeFirst())
                    else if (System.nanoTime() - started > GIVE_UP) break
                }
                if (mine.session != 0) {
                    while (waiting.isNotEmpty()) send(mine.session, waiting.removeFirst())
                    // (The TV takes no piece smaller than this: silence fills it up.)
                    if (filled > 0) send(mine.session, chunk.copyOf(filled).copyOf(CHUNK))
                    end(mine.session)
                }
            } finally {
                runCatching { recorder.stop() }
                recorder.release()
            }
        }
    }

    /** The TV has opened its ears. */
    fun begin(session: Int) {
        val mine = take ?: return
        begin.invoke(session)
        if (mine.on) mine.session = session else end(session)
    }

    fun stop() { take?.on = false }

    private fun loudness(data: ByteArray, from: Int, count: Int): Float {
        var sum = 0L
        for (i in from until from + count - 1 step 2) sum += abs((data[i + 1].toInt() shl 8) or (data[i].toInt() and 0xff))
        return (sum / (count / 2f) / 3000f).coerceIn(0f, 1f)
    }

    private companion object {
        const val RATE = 8000
        const val CHUNK = 8 * 1024
        const val STEP = 640
        const val GIVE_UP = 4_000_000_000L
    }
}
