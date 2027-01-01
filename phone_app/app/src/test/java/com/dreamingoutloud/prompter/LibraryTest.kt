package com.dreamingoutloud.prompter
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LibraryTest {
    private fun file() = File.createTempFile("lib", ".json").also { it.delete() }
    @Test fun survivesARestart() {
        val f = file(); val l = Library(f); assertTrue(l.isNew)
        val a = l.add("Hello everyone, this is a rather long first line of text", 5); val b = l.add("大家好，今天我们来玩一个游戏，AI做的", 5)
        assertEquals("en", a.lang); assertEquals("zh", b.lang); assertNotEquals(a.id, b.id)
        a.lang = "zh"; l.edit(a, "Mine", "你好", 9); l.addClip(a.id, "content://x/1", "one.mp4", 10, 61.5, "d", "zh"); l.addClip(a.id, "content://x/2", "two.mp4", 11, 2.0, "", "en")
        l.addClip(null, "content://x/3", "old.mp4", 1, 3.0, "", "")
        val m = Library(f); assertFalse(m.isNew); val c = m.find(a.id)!!
        assertEquals("Mine", c.title); assertEquals("你好", c.zh); assertTrue(c.en.startsWith("Hello")); assertEquals(listOf("Video 2", "Video 1"), c.clips.map { it.title })
        assertEquals(61.5, c.clips[1].seconds, 0.0); assertEquals(1, m.loose.size); assertEquals(3, m.all().size)
        assertTrue(c.has("EVERYONE") && c.has("你好") && !c.has("zebra"))
    }
    @Test fun deletingAScriptKeepsItsVideos() {
        val l = Library(file()); val a = l.add("First", "x", "", "en", 1); val b = l.add("Second", "y", "", "en", 2)
        val v = l.addClip(a.id, "u/1", "1.mp4", 1, 1.0, "", "en"); val w = l.addClip(a.id, "u/2", "2.mp4", 2, 1.0, "", "en")
        l.remove(a); assertEquals(listOf("First · Video 2", "First · Video 1"), l.loose.map { it.title })
        l.move(v, b); assertEquals(listOf(v), b.clips); l.remove(w); assertEquals(listOf(v), l.all())
        val again = l.addClip(b.id, "u/3", "3.mp4", 3, 1.0, "", "en"); l.remove(again)
        assertEquals("Video 3", l.addClip(b.id, "u/4", "4.mp4", 4, 1.0, "", "en").title) // numbers are never reused
    }
}

class ClaudeTest {
    private fun file() = File.createTempFile("lib", ".json").also { it.delete() }
    @Test fun claudesChangeCanBeUndone() {
        val f = file(); val l = Library(f); val t = l.add("Mine", "Hello", "", "en", 10)
        assertNotNull(l.change(t, 9, null, "x", null, 20)); assertNotNull(l.change(t, 10, null, " ", null, 20)); assertEquals("Hello", t.en)
        assertNull(l.change(t, 10, null, "Hi", "你好", 20)); assertNull(l.change(t, 20, "New", null, null, 30)) // twice in a row
        val m = Library(f); val u = m.find(t.id)!!; assertEquals("Hi", u.en)
        m.undo(u, 40); assertEquals(listOf("Mine", "Hello", ""), listOf(u.title, u.en, u.zh)); assertFalse(u.before!!.mine)
        m.undo(u, 50); assertEquals(listOf("New", "Hi", "你好"), listOf(u.title, u.en, u.zh))
        m.edit(u, "New", "My own words", 60); assertNull(m.change(u, 60, null, "Claude again", null, 70)); assertEquals("My own words", u.before!!.en)
    }
}
