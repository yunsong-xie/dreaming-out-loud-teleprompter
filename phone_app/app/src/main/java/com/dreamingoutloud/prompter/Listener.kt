package com.dreamingoutloud.prompter

import android.content.Context
import android.content.res.AssetManager
import android.os.Process
import com.k2fsa.sherpa.onnx.*
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Turns sound into text on its own thread. It may skip sound; it never makes the recording wait. */
class Listener(private val model: OnlineRecognizer, private val onText: (seg: Int, text: String, soundEnd: Long) -> Unit) {
    private class Chunk(val s: ShortArray, val end: Long)
    private val queue = LinkedBlockingQueue<Chunk>()
    private val waiting = AtomicInteger()        // samples not yet handled
    @Volatile private var running = true
    @Volatile var paused = false
    @Volatile var error: String? = null
    @Volatile var worstBehind = 0.0; private set
    @Volatile var skipped = 0.0; private set
    @Volatile var workSeconds = 0.0; private set
    @Volatile var heardSeconds = 0.0; private set
    val behind get() = waiting.get() / RATE.toDouble()

    /** Called from the microphone thread; returns at once. */
    fun feed(s: ShortArray, end: Long) {
        if (!running || paused || error != null) return
        if (behind > MAX_BEHIND) { skipped += s.size / RATE.toDouble(); return }
        waiting.addAndGet(s.size)
        queue += Chunk(s, end)
        if (behind > worstBehind) worstBehind = behind
    }

    private val worker = thread(name = "listener") {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT)
        try {
            val stream = model.createStream("")
            var seg = 0; var last = ""
            while (running) {
                val c = queue.take()
                if (!running) break
                val t0 = System.nanoTime()
                stream.acceptWaveform(FloatArray(c.s.size) { c.s[it] / 32768f }, RATE)
                while (model.isReady(stream)) model.decode(stream)
                val text = model.getResult(stream).text
                if (text != last && text.isNotBlank()) { last = text; onText(seg, text, c.end) }
                if (model.isEndpoint(stream)) { model.reset(stream); seg++; last = "" }
                workSeconds += (System.nanoTime() - t0) / 1e9
                heardSeconds += c.s.size / RATE.toDouble()
                waiting.addAndGet(-c.s.size)
            }
            stream.release()
        } catch (e: Throwable) { error = e.toString() }
    }

    fun stop() { running = false; queue += Chunk(ShortArray(0), 0); worker.join(2000) }

    companion object {
        const val RATE = 48000
        const val MAX_BEHIND = 6.0

        fun load(ctx: Context): OnlineRecognizer {
            // Test builds leave the big model out of the app and read it from the app's own folder.
            val test = File(ctx.filesDir, "model").takeIf { BuildConfig.DEBUG && it.isDirectory }
            check(test != null || !BuildConfig.DEBUG) { "no listening model in this test build" }
            return open(if (test == null) ctx.assets else null, test?.path ?: "model")
        }

        fun open(assets: AssetManager?, dir: String) = OnlineRecognizer(assets, config(dir))

        private fun config(d: String) = OnlineRecognizerConfig(
            featConfig = FeatureConfig(16000, 80, 0f),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig("$d/encoder.int8.onnx", "$d/decoder.onnx", "$d/joiner.int8.onnx"),
                tokens = "$d/tokens.txt", numThreads = 2, provider = "cpu"),
            enableEndpoint = true)
    }
}
