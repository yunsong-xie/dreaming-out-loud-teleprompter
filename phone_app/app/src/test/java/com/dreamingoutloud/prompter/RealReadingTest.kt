package com.dreamingoutloud.prompter
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Replays what the listener heard in two real readings. They are personal, so they stay out of git (private/readings); without them this is skipped. */
class RealReadingTest {
    private val at = File("../../private/readings")
    @org.junit.Before fun there() = assumeTrue(at.exists())
    private val py = Pinyin(File("src/main/assets/pinyin.txt").readText())
    private fun script(n: String) = Script(File(at, "script_$n.txt").readText(), py)

    private fun replay(n: String): List<Triple<Double, Int, Int>> {
        val s = script(n); val f = Follower(s, py); val log = ArrayList<Triple<Double, Int, Int>>()
        val ev = JSONArray(File(at, "${n}_big.json").readText())
        for (i in 0 until ev.length()) {
            val e = ev.getJSONArray(i); val was = f.pos
            if (f.heard(e.getInt(1), e.getString(2))) log += Triple(e.getDouble(0), was, f.pos)
        }
        println("$n units=${s.units.size} end=${f.pos}")
        println(" jumps " + log.filter { it.third - it.second > 8 } + " back " + log.filter { it.second - it.third > 2 })
        println(" still " + log.zipWithNext().filter { (a, b) -> b.first - a.first > 5 }.map { (a, b) -> "${a.first}-${b.first}" })
        assertTrue(f.pos >= s.units.size - 2)
        assertTrue(log.any { it.second - it.third > 2 })
        // never more than about a sentence at a time
        assertTrue(log.all { it.third - it.second <= 20 })
        return log
    }
    @Test fun english() { val l = replay("en"); assertTrue("holds during the ad-lib", l.none { it.first in 142.0..165.0 }) }
    @Test fun chinese() { val l = replay("zh"); assertTrue("holds during the ad-lib", l.none { it.first in 100.0..109.0 }) }

    @Test fun noBackwardHoldsTheScreen() {
        val s = script("en"); val f = Follower(s, py).apply { backward = false }; var top = 0
        val ev = JSONArray(File(at, "en_big.json").readText())
        for (i in 0 until ev.length()) { val e = ev.getJSONArray(i); f.heard(e.getInt(1), e.getString(2)); assertTrue(f.shown >= top); top = f.shown }
        assertTrue(f.shown >= s.units.size - 2)
    }
}
