package com.dreamingoutloud.prompter

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One recording. The file itself lives in the phone's gallery. */
class Clip(val uri: String, val file: String, var title: String, val made: Long, val seconds: Double, var checked: Boolean = false, val details: String = "", val lang: String = "") {
    /** Where it is on the computer, and the folder there it still has to go to. */
    @Volatile var sent = ""; @Volatile var want = ""
}

/** The other version of a script: the one from before Claude's change, or Claude's after an undo. */
class Before(val title: String, val en: String, val zh: String, val mine: Boolean, val at: Long)

/** One script. It can hold an English and a Chinese version; `lang` says which one is showing. */
class Text(val id: String, var title: String, var en: String, var zh: String, var lang: String, var changed: Long, var checked: Boolean = false, val clips: MutableList<Clip> = ArrayList(), var made: Int = 0) {
    var before: Before? = null
    var body: String get() = if (lang == "zh") zh else en
        set(v) { if (lang == "zh") zh = v else en = v }
    fun has(q: String) = listOf(title, en, zh).any { it.contains(q, ignoreCase = true) }
}

/** Every script and the videos that belong to it, in one small file. */
class Library(private val file: File) {
    val scripts = ArrayList<Text>()
    /** Videos whose script was deleted, or that were made before scripts were kept. */
    val loose = ArrayList<Clip>()
    val isNew = !file.exists()
    var saved: () -> Unit = {}

    init { if (!isNew) read(JSONObject(file.readText())) }

    @Synchronized fun find(id: String) = scripts.firstOrNull { it.id == id }
    @Synchronized fun add(title: String, en: String, zh: String, lang: String, now: Long): Text {
        var id = now; while (find(id.toString()) != null) id++
        return Text(id.toString(), title.ifBlank { titleFrom(if (lang == "zh") zh else en) }, en, zh, lang, now).also { scripts.add(0, it); save() }
    }
    fun add(body: String, now: Long) = language(body).let { add("", if (it == "en") body else "", if (it == "zh") body else "", it, now) }
    @Synchronized fun edit(t: Text, title: String, body: String, now: Long) {
        val name = title.ifBlank { titleFrom(body) }
        if (name == t.title && body == t.body) return
        t.title = name; t.body = body; t.changed = now; save()
    }
    @Synchronized fun rename(t: Text, title: String, now: Long) { t.title = title; t.changed = now; save() }
    /** Claude's change. Says why not, or null. The text from before stays, so nothing is ever lost. */
    @Synchronized fun change(t: Text, base: Long, title: String?, en: String?, zh: String?, now: Long): String? {
        if (t.changed != base) return "the script was changed on the phone in the meantime, read it again"
        if (en?.isBlank() == true && t.en.isNotBlank() || zh?.isBlank() == true && t.zh.isNotBlank() || title?.isBlank() == true) return "a text can't be emptied"
        val b = t.before; val at = maxOf(now, base + 1)
        // Several changes in a row by Claude: keep the person's own version.
        t.before = if (b != null && b.mine && b.at == t.changed) Before(b.title, b.en, b.zh, true, at) else Before(t.title, t.en, t.zh, true, at)
        if (title != null) t.title = title; if (en != null) t.en = en; if (zh != null) t.zh = zh
        if (t.body.isBlank()) t.lang = if (t.en.isBlank()) "zh" else "en"
        t.changed = at; save(); return null
    }
    /** Swaps the two versions. */
    @Synchronized fun undo(t: Text, now: Long) { val b = t.before ?: return; t.before = Before(t.title, t.en, t.zh, !b.mine, now); t.title = b.title; t.en = b.en; t.zh = b.zh; if (t.body.isBlank()) t.lang = if (t.en.isBlank()) "zh" else "en"; t.changed = now; save() }
    /** What the computer may see: texts, and facts about the videos. */
    @Synchronized fun copy(): JSONObject {
        fun v(l: List<Clip>) = JSONArray(l.map { JSONObject().put("id", it.file).put("title", it.title).put("lang", it.lang).put("seconds", it.seconds).put("made", it.made).put("details", it.details) })
        return JSONObject().put("scripts", JSONArray(scripts.map { JSONObject().put("id", it.id).put("title", it.title).put("lang", it.lang).put("en", it.en).put("zh", it.zh).put("changed", it.changed).put("videos", v(it.clips)) })).put("loose", v(loose))
    }
    @Synchronized fun addClip(id: String?, uri: String, name: String, now: Long, seconds: Double, details: String, lang: String): Clip {
        val t = id?.let { find(it) }
        val n = if (t != null) ++t.made else loose.size + 1
        return Clip(uri, name, "Video $n", now, seconds, false, details, lang).also { (t?.clips ?: loose).add(0, it); save() }
    }
    @Synchronized fun remove(c: Clip) { home(c)?.remove(c); save() }
    @Synchronized fun move(c: Clip, to: Text) { if (to.clips.contains(c)) return; home(c)?.remove(c); to.made++; c.title = c.title.replace(Regex("^Video \\d+$"), "Video ${to.made}"); to.clips.add(c); to.clips.sortByDescending { it.made }; save() }
    /** The videos stay, without a script. */
    @Synchronized fun remove(t: Text) {
        t.clips.forEach { if (Regex("Video \\d+").matches(it.title)) it.title = "${t.title} · ${it.title}" }
        loose.addAll(t.clips); loose.sortByDescending { it.made }; scripts.remove(t); save()
    }
    @Synchronized fun all(): List<Clip> = scripts.flatMap { it.clips } + loose
    private fun home(c: Clip) = (scripts.map { it.clips } + listOf(loose)).firstOrNull { c in it }

    @Synchronized fun save() {
        val o = JSONObject().put("scripts", JSONArray(scripts.map { t ->
            JSONObject().put("id", t.id).put("title", t.title).put("en", t.en).put("zh", t.zh).put("lang", t.lang).put("changed", t.changed).put("checked", t.checked).put("made", t.made).put("clips", JSONArray(t.clips.map(::out))).also { o -> t.before?.let { b -> o.put("before", JSONObject().put("title", b.title).put("en", b.en).put("zh", b.zh).put("mine", b.mine).put("at", b.at)) } }
        })).put("loose", JSONArray(loose.map(::out)))
        // Write next to it, then swap: a crash can't leave half a file.
        val tmp = File(file.path + ".new"); tmp.outputStream().use { it.write(o.toString().toByteArray()); it.fd.sync() }
        check(tmp.renameTo(file)) { "Couldn't save the scripts" }
        saved()
    }
    private fun out(c: Clip) = JSONObject().put("uri", c.uri).put("file", c.file).put("title", c.title).put("made", c.made).put("seconds", c.seconds).put("checked", c.checked).put("details", c.details).put("lang", c.lang).put("sent", c.sent).put("want", c.want)
    private fun clips(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }.map { Clip(it.getString("uri"), it.getString("file"), it.getString("title"), it.getLong("made"), it.getDouble("seconds"), it.getBoolean("checked"), it.getString("details"), it.getString("lang")).apply { sent = it.optString("sent"); want = it.optString("want") } }
    private fun read(o: JSONObject) {
        val a = o.getJSONArray("scripts")
        for (i in 0 until a.length()) a.getJSONObject(i).let { scripts += Text(it.getString("id"), it.getString("title"), it.getString("en"), it.getString("zh"), it.getString("lang"), it.getLong("changed"), it.getBoolean("checked"), clips(it.getJSONArray("clips")).toMutableList(), it.getInt("made")).apply { it.optJSONObject("before")?.let { b -> before = Before(b.getString("title"), b.getString("en"), b.getString("zh"), b.getBoolean("mine"), b.getLong("at")) } } }
        loose += clips(o.getJSONArray("loose"))
    }
    companion object {
        fun titleFrom(body: String): String {
            val l = body.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return "Untitled"
            val max = if (l.any { it.code > 0x2e00 }) 14 else 30
            return if (l.length <= max) l else l.take(max).trimEnd() + "…"
        }
        fun language(body: String) = if (body.count { it in '\u4e00'..'\u9fff' } > Regex("[A-Za-z]+").findAll(body).count()) "zh" else "en"
    }
}
