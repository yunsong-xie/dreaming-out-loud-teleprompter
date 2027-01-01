package com.dreamingoutloud.prompter
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Made-up readings of the sample scripts, with the mistakes that real ones have. */
class FollowTest {
    private val py = Pinyin(File("src/main/assets/pinyin.txt").readText())
    private fun script(n: String) = Script(File("src/main/assets/script_$n.txt").readText(), py)
    private val adlib = mapOf("en" to "sorry the dog just walked in and now he wants his breakfast", "zh" to "等 一 下 我 家 的 狗 跑 进 来 了")

    /** Reads sentence by sentence: every ninth word is misheard, the third sentence is started twice, and something else is said after the fourth. */
    private fun read(n: String, s: Script, f: Follower, step: (String) -> Unit = {}) {
        var seg = 0
        fun say(words: List<String>, what: String) { for (i in 1..words.size) { f.heard(seg, words.take(i).joinToString(" ")); step(what) }; seg++ }
        s.sentences.forEachIndexed { i, from ->
            val to = s.sentences.getOrElse(i + 1) { s.units.size }
            val words = (from until to).map { k -> val at = s.units[k].at; if (k % 9 == 8) "um" else if (s.text[at] in '\u4e00'..'\u9fff') s.text[at].toString() else Regex("[A-Za-z'’]+|\\d").find(s.text, at)!!.value }
            if (i == 2) say(words.take(words.size * 2 / 3), "first try")
            say(words, "reading")
            if (i == 3) say(adlib[n]!!.split(" "), "ad-lib")
        }
    }
    private fun follows(n: String) {
        val s = script(n); val f = Follower(s, py); var was = 0; var back = false
        read(n, s, f) { what ->
            if (what == "ad-lib") assertTrue("holds during the ad-lib", f.pos - was in -3..3)
            assertTrue("never far ahead", f.pos - was <= 20); if (was - f.pos > 2) back = true; was = f.pos
        }
        assertTrue("$n ended at ${f.pos} of ${s.units.size}", f.pos >= s.units.size - 2); assertTrue("steps back", back)
    }
    @Test fun english() = follows("en")
    @Test fun chinese() = follows("zh")

    @Test fun partsAndPlaces() = listOf("en", "zh").forEach { n ->
        val s = script(n)
        assertEquals(s.starts.size, s.partOf.last() + 1); assertEquals(0, s.partOf[0])
        s.partOf.toList().zipWithNext().forEach { (a, b) -> assertTrue(b - a in 0..1) }
        for (p in s.units.indices) assertEquals(p, s.unitAt(s.charAt(p)).let { if (p == 0) 0 else it })
        assertEquals(s.text.length, s.charAt(s.units.size))
    }
    @Test fun skippedEndOfPartIsNotATrap() {
        val s = Script("one apple is red and round.\n\nthe second part talks about seven yellow boats.", py); val f = Follower(s, py)
        f.heard(0, "one apple"); f.heard(0, "one apple um the second part talks about seven yellow")
        assertTrue(f.pos > 6)
    }
    @Test fun tapMovesAndForgets() {
        val s = script("en"); val f = Follower(s, py)
        f.heard(0, "Welcome this is your teleprompter"); f.jumpTo(60)
        f.heard(0, "Welcome this is your teleprompter it"); assertEquals(60, f.pos)
    }
    @Test fun oddText() { Script("你好", py); assertEquals(1, Script("a".repeat(200), py).units.size); assertEquals(3, unitsOf("don't P-A-R-T-Y 洞", py).size) }
    @Test fun noBackwardHoldsTheScreen() {
        val s = script("en"); val f = Follower(s, py).apply { backward = false }; var top = 0
        read("en", s, f) { assertTrue(f.shown >= top); top = f.shown }
        assertTrue(f.shown >= s.units.size - 2)
    }
    @Test fun commands() {
        val t = "one apple is red and round. it is good.\nthe middle talks about seven boats.\n\n第三段讲的是一个很长的故事。它很好。"
        val s = Script(t, py); assertEquals(3, s.starts.size); assertEquals(5, s.sentences.size)
        val f = Follower(s, py).apply { commands = true }; val n = s.units.size
        fun say(i: Int, w: String) { f.heard(i, w) }
        say(0, "one apple is red next"); assertEquals(4, f.pos)
        say(0, "one apple is red next sentence"); assertEquals(6, f.shown)
        say(0, "one apple is red next sentence um"); assertEquals(6, f.shown)
        say(1, "下 一 段"); assertEquals(s.starts[1], f.shown)
        say(2, "next paragraph"); assertEquals(s.starts[2], f.shown)
        say(3, "previous paragraph"); assertEquals(s.starts[1], f.shown)
        say(4, "上 一 句"); assertEquals(6, f.shown)
        say(5, "end of script"); assertEquals(n, f.shown)
        say(6, "回 到 开 头"); assertEquals(0, f.shown)
        say(7, "停 止 录 制"); assertEquals(false, f.asked); assertEquals(0, f.shown)
        say(8, "start recording"); assertEquals(true, f.asked)
        f.commands = false; say(9, "end of script"); assertEquals(0, f.shown)
        // The script's own words are never a command.
        val g = Follower(Script("read the next sentence out loud.\nand rest", py), py).apply { commands = true }
        g.heard(0, "read the next sentence"); assertEquals(4, g.shown)
    }
}
