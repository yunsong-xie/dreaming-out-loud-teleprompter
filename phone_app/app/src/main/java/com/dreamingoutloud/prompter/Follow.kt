package com.dreamingoutloud.prompter

import kotlin.math.max
import kotlin.math.min

/** One spoken unit: an English word, a digit, or the sound of one Chinese character. */
class Unit2(val sound: String, val at: Int)

private val SPELLED = Regex("\\b[A-Z](?:[ -][A-Z]\\b)+")

fun unitsOf(text: String, pinyin: (Char) -> String): List<Unit2> {
    // "P-A-R-T-Y" and "A I" are said as one word. Padding keeps the positions right.
    val t = SPELLED.replace(text) { m ->
        val w = m.value.filter { it.isLetter() }; w + " ".repeat(m.value.length - w.length)
    }.replace(Regex("(?<=[A-Za-z])['’](?=[a-z])"), "\u0001")
    // An apostrophe is dropped without splitting the word: don't -> dont
    val out = ArrayList<Unit2>()
    val word = Regex("[\\u4e00-\\u9fff]|[A-Za-z\\u0001]+|\\d")
    for (m in word.findAll(t)) {
        val c = m.value[0]
        out += Unit2(if (c in '\u4e00'..'\u9fff') pinyin(c) else m.value.replace("\u0001", "").lowercase(), m.range.first)
    }
    return out
}

/** The sound of each Chinese character, without tones, from a small table. */
class Pinyin(table: String) : (Char) -> String {
    private val sounds = arrayOfNulls<String>(0x5200)
    init { table.lineSequence().forEach { l -> val k = l.substringBefore(' '); l.substringAfter(' ').forEach { sounds[it - '\u4e00'] = k } } }
    override fun invoke(c: Char) = sounds.getOrNull(c - '\u4e00') ?: c.toString()
}

private val STOP = Regex("[\\n。！？!?…]|\\.(?=\\s|[\"”)])")

/** Phrases for hands-free use. `said` holds their sounds. */
class Command(val does: Int, val about: String, val en: String, val zh: String, vararg sounds: String) { val said = sounds.map { it.split(" ") } }
val COMMANDS = listOf(
    Command(0, "Start of script", "start of script", "回到开头", "start of script", "hui dao kai tou"),
    Command(1, "End of script", "end of script", "跳到结尾", "end of script", "tiao dao jie wei"),
    Command(2, "Next paragraph", "next paragraph", "下一段", "next paragraph", "xia yi duan"),
    Command(3, "Previous paragraph", "previous paragraph", "上一段", "previous paragraph", "shang yi duan"),
    Command(4, "Next sentence", "next sentence", "下一句", "next sentence", "xia yi ju"),
    Command(5, "Previous sentence", "previous sentence", "上一句", "previous sentence", "shang yi ju"),
    Command(6, "Start recording", "start recording", "开始录制", "start recording", "kai shi lu zhi", "kai shi lu xiang"),
    Command(7, "Stop recording", "stop recording", "停止录制", "stop recording", "ting zhi lu zhi", "ting zhi lu xiang"))

/** The script exactly as written. Blank lines divide it into parts. */
class Script(val text: String, pinyin: (Char) -> String) {
    val units = unitsOf(text, pinyin)
    val partOf = IntArray(units.size)
    /** The first word of every paragraph. */
    val starts = units.indices.filter { it == 0 || text.substring(units[it - 1].at, units[it].at).contains('\n') }
    val sentences = units.indices.filter { it == 0 || STOP.containsMatchIn(text.substring(units[it - 1].at, units[it].at)) }

    init {
        val breaks = Regex("\\n[ \\t\\r\\u3000]*\\n").findAll(text).map { it.range.last }.toList()
        var part = 0; var b = 0; var used = false
        for (i in units.indices) {
            var crossed = false
            while (b < breaks.size && units[i].at > breaks[b]) { crossed = true; b++ }
            if (crossed && used) part++
            partOf[i] = part; used = true
        }
    }

    /** Where the unread text starts once `pos` units have been said. */
    fun charAt(pos: Int) = if (pos <= 0) 0 else if (pos < units.size) units[pos].at else text.length

    /** How many units come before the word at this character. */
    fun unitAt(char: Int) = units.indexOfLast { it.at <= char }.coerceAtLeast(0)
}

/** Finds the place in the script that best matches the last few things heard. */
class Follower(private val script: Script, private val pinyin: (Char) -> String) {
    var pos = 0; private set
    /** The place on the screen. It only goes back when that is allowed. */
    var shown = 0; private set
    @Volatile var backward = true
    @Volatile var commands = false
    private val said = ArrayList<String>()   // finished segments
    private var current: List<String> = emptyList()
    private var segment = 0
    private val cache = HashMap<Pair<String, String>, Float>()

    /** The person tapped or dragged: start again from there. */
    @Synchronized fun jumpTo(p: Int) { pos = p.coerceIn(0, script.units.size); shown = pos; said.clear(); ignore = current.size }
    private var ignore = 0

    /** text = everything heard so far in this segment. Returns true if the place moved. */
    @Synchronized fun heard(seg: Int, text: String): Boolean {
        if (seg != segment) {
            said += current.drop(ignore); ignore = 0
            while (said.size > TAIL) said.removeAt(0)
            segment = seg
        }
        current = unitsOf(text, pinyin).map { it.sound }
        if (commands && command(current.drop(ignore))) return true
        val tail = (said + current.drop(ignore)).takeLast(TAIL)
        if (tail.size < 2) return false
        val p = best(tail)
        if (p < 0 || p == pos) return false
        pos = p
        if (p == shown || (p < shown && !backward)) return false
        shown = p
        return true
    }

    /** "Start recording" and "stop recording", for the screen to act on. */
    @Volatile var asked: Boolean? = null

    /** A spoken command, unless the script itself says those words here. */
    private fun command(new: List<String>): Boolean {
        val end = new.takeLast(6)
        val soon = script.units.subList(max(0, pos - 4), min(script.units.size, pos + 12)).map { it.sound }
        val c = COMMANDS.firstOrNull { it.said.any { w -> w in end.windowed(w.size) && w !in soon.windowed(w.size) } } ?: return false
        val n = script.units.size
        val to = when (c.does) {
            0 -> 0
            1 -> n
            2 -> script.starts.firstOrNull { it > pos } ?: n
            3 -> script.starts.lastOrNull { it < pos - 3 } ?: 0
            4 -> script.sentences.firstOrNull { it > pos } ?: n
            5 -> script.sentences.lastOrNull { it < pos - 2 } ?: 0
            else -> { asked = c.does == 6; pos }
        }
        jumpTo(to)
        return true
    }

    private fun best(tail: List<String>): Int {
        val n = script.units.size
        val lo = max(0, pos - BACK); val hi = min(n, pos + AHEAD)
        val here = script.partOf[min(pos, n - 1)]
        val partEnd = script.partOf.indexOfLast { it == here } + 1
        var prev = FloatArray(hi - lo + 1)
        for (w in tail) {
            val cur = FloatArray(prev.size)
            for (j in 1 until cur.size)
                cur[j] = maxOf(0f, prev[j - 1] + alike(w, script.units[lo + j - 1].sound), max(prev[j], cur[j - 1]) - .5f)
            prev = cur
        }
        var top = -9f; var at = -1
        for (j in 1 until prev.size) {
            val p = lo + j; val d = p - pos
            // Another part: only just past the end of this one, or on a strong match.
            val part = script.partOf[p - 1]
            if (part < here || part > here + 1) continue
            val need = if (part == here || partEnd - pos <= 3) NEED else NEED_OTHER_PART
            if (prev[j] < need) continue
            val s = prev[j] - if (d >= 0) .03f * d else .4f - .03f * d
            if (s >= NEED && s > top) { top = s; at = p }
        }
        return at
    }

    private fun alike(a: String, b: String): Float {
        if (a == b) return 1f
        if (a.length < 3 || b.length < 3) return -.6f
        return cache.getOrPut(a to b) { if (2f * common(a, b) / (a.length + b.length) >= .7f) .6f else -.6f }
    }

    /** Length of the longest common subsequence. */
    private fun common(a: String, b: String): Int {
        val row = IntArray(b.length + 1)
        for (x in a) { var diag = 0; for (j in b.indices) { val t = row[j + 1]; row[j + 1] = if (x == b[j]) diag + 1 else max(row[j], t); diag = t } }
        return row[b.length]
    }

    private companion object {
        const val TAIL = 9; const val BACK = 45; const val AHEAD = 30
        const val NEED = 2.6f; const val NEED_OTHER_PART = 4.5f
    }
}
