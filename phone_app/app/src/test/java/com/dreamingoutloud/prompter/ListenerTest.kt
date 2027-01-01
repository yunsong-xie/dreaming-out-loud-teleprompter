package com.dreamingoutloud.prompter
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.*
import kotlin.concurrent.thread

/** Plays real readings through the app's own listener and follower. Needs LISTEN_LIB, LISTEN_WAVS and private/readings (see phone_app/README.md). */
class ListenerTest {
    @Test fun followsRealReadings() {
        val wavs = System.getenv("LISTEN_WAVS"); assumeTrue(wavs != null && File("../../private/readings").exists() && File("src/release/assets/model/tokens.txt").exists())
        val py = Pinyin(File("src/main/assets/pinyin.txt").readText())
        val failed = java.util.Collections.synchronizedList(ArrayList<String>())
        listOf("en", "zh").map { n -> thread {
            val s = Script(File("../../private/readings/script_$n.txt").readText(), py); val f = Follower(s, py)
            var moves = 0; var last = ""
            val l = Listener(Listener.open(null, "src/release/assets/model")) { seg, t, _ ->
                last = t; if (f.heard(seg, t)) moves++ }
            val b = ByteBuffer.wrap(File(wavs, "$n.pcm").readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            while (b.hasRemaining() && l.error == null) {
                if (l.behind > 1) { Thread.sleep(2); continue }
                l.feed(ShortArray(minOf(4800, b.remaining())).also { b.get(it) }, 0)
            }
            while (l.behind > 0 && l.error == null) Thread.sleep(5)
            l.stop()
            println("$n heard ${l.heardSeconds} s, work ${l.workSeconds / l.heardSeconds} a second, skipped ${l.skipped}, word ${f.pos} of ${s.units.size}, moves $moves, error ${l.error}, last: $last")
            if (l.error != null || l.skipped > 0 || f.pos < s.units.size - 2) failed += "$n stopped at ${f.pos} of ${s.units.size}: ${l.error}"
        } }.forEach { it.join() }
        assertEquals(emptyList<String>(), failed)
    }
}
