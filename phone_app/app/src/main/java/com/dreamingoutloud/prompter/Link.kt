package com.dreamingoutloud.prompter

import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.URL
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.CountDownLatch
import javax.net.ssl.*
import kotlin.concurrent.thread

/** The computer said no. `offset` says where a video has to go on. */
class Refused(val code: Int, why: String, val offset: Long?) : IOException(why)

/** The one computer this phone talks to. It is known by its certificate, so nobody else can answer in its place. */
class Paired(private val hosts: List<String>, private val port: Int, private val print: String, private val key: String, val name: String) {
    @Volatile private var good = 0
    @Volatile private var open: HttpsURLConnection? = null
    @Volatile private var giving: HttpsURLConnection? = null
    private val tls by lazy {
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(c: Array<X509Certificate>, a: String) = throw CertificateException()
                override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {
                    val p = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(c[0].encoded))
                    if (p != print) throw CertificateException("This isn't the paired computer")
                }
                override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
            }), null)
        }.socketFactory
    }
    fun json(): String = JSONObject().put("h", JSONArray(hosts)).put("p", port).put("f", print).put("k", key).put("n", name).toString()

    private fun connect(method: String, path: String, seconds: Int, length: Long?): HttpsURLConnection {
        var bad: IOException? = null
        for (i in hosts.indices) {
            val at = (good + i) % hosts.size
            val c = URL("https://${hosts[at]}:$port$path").openConnection(java.net.Proxy.NO_PROXY) as HttpsURLConnection
            try {
                c.sslSocketFactory = tls; c.hostnameVerifier = HostnameVerifier { _, _ -> true } // the certificate itself was checked above
                c.requestMethod = method; c.connectTimeout = 4000; c.readTimeout = seconds * 1000; c.instanceFollowRedirects = false; c.useCaches = false
                if (key.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $key")
                if (length != null) { c.doOutput = true; c.setFixedLengthStreamingMode(length); c.setRequestProperty("Content-Type", "application/octet-stream") }
                c.connect(); good = at; return c
            } catch (e: IOException) { if (bad == null) bad = e; c.disconnect() } // the address comes first, so its trouble says the most
        }
        throw bad ?: IOException("No address")
    }
    private fun answer(c: HttpsURLConnection): JSONObject {
        val code = c.responseCode
        val t = (if (code < 400) c.inputStream else c.errorStream)?.use { String(it.readBytes()) } ?: ""
        val o = try { JSONObject(t) } catch (_: Exception) { JSONObject() }
        if (code >= 400) throw Refused(code, o.optString("error").ifEmpty { "The computer answered $code" }, if (o.has("offset")) o.getLong("offset") else null)
        return o
    }
    fun ask(method: String, path: String, body: JSONObject? = null, seconds: Int = 20, waiting: Boolean = false): JSONObject {
        val b = body?.toString()?.toByteArray(); val c = connect(method, path, seconds, b?.size?.toLong())
        if (waiting) open = c
        try { b?.let { c.outputStream.use { o -> o.write(it) } }; return answer(c) } finally { if (waiting) open = null }
    }
    fun put(path: String, n: Long, write: (OutputStream) -> Unit): JSONObject {
        val c = connect("PUT", path, 30, n); giving = c
        try { c.outputStream.use(write); return answer(c) } catch (e: Throwable) { if (e !is Refused) c.disconnect(); throw e } finally { giving = null }
    }
    /** Ends a waiting question and a running copy at once, so that the computer doesn't wait for the rest. */
    fun hangUp() { listOfNotNull(open, giving).forEach { c -> thread { try { c.disconnect() } catch (_: Exception) {} } } }

    companion object {
        fun read(s: String): Paired = JSONObject(s).let { o -> Paired(o.getJSONArray("h").let { a -> List(a.length()) { a.getString(it) } }, o.getInt("p"), o.getString("f"), o.getString("k"), o.getString("n")) }
        /** Swaps the code on the computer's screen for a lasting key. */
        fun pair(code: String, phone: String): Paired {
            val t = code.trim(); require(t.startsWith("teleprompter://pair?")) { "This isn't a Teleprompter code" }
            val q = t.substringAfter('?').split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
            val hosts = q["h"].orEmpty().split(',').filter { Regex("[\\w.\\-]+").matches(it) }; val port = q["p"]?.toIntOrNull()
            require(hosts.isNotEmpty() && port != null && !q["f"].isNullOrEmpty() && !q["c"].isNullOrEmpty()) { "This code isn't complete" }
            val r = Paired(hosts, port!!, q["f"]!!, "", "").ask("POST", "/pair", JSONObject().put("code", q["c"]).put("phone", phone))
            return Paired(hosts, port, q["f"]!!, r.getString("key"), r.getString("computer"))
        }
    }
}

/**
 * Keeps the paired computer up to date while the app is open, does what Claude asks there, and sends videos.
 * It knows three jobs: a new script, a changed script, a copy of a video. Nothing that comes from the computer can delete anything.
 */
class Link(private val lib: Library, private val get: (String) -> String?, private val put: (String, String?) -> Unit, private val main: (() -> Unit) -> Unit, private val file: (Clip) -> FileInputStream) {
    enum class State { OFF, LOOKING, ON }
    @Volatile var state = State.OFF; private set
    @Volatile var problem: String? = null; private set
    /** True while filming: then nothing is sent and nothing changes. */
    @Volatile var busy = false
    /** Says why a script can't be changed right now. */
    var hold: (Text) -> String? = { null }
    /** Something to show changed; true if it is in the scripts. */
    @Volatile var changed: (Boolean) -> Unit = {}
    @Volatile var tell: (String) -> Unit = {}
    @Volatile var paired: Paired? = get("pc")?.let { try { Paired.read(it) } catch (_: Exception) { null } }; private set
    var on: Boolean get() = get("pcOn") == "1"
        set(v) { put("pcOn", if (v) "1" else null); if (v) start() else { stop(); synchronized(lock) { fetches.clear() }; changed(false) } }
    var folder: String? get() = get("pcFolder"); set(v) = put("pcFolder", v)
    val log: List<Pair<Long, String>> get() = get("pcLog").orEmpty().lines().filter { '\t' in it }.map { it.substringBefore('\t').toLong() to it.substringAfter('\t') }
    private fun note(t: String) { synchronized(this) { put("pcLog", (listOf("${System.currentTimeMillis()}\t${t.replace('\n', ' ')}") + get("pcLog").orEmpty().lines()).take(20).joinToString("\n")) }; tell(t) }

    private class Fetch(val job: String, val clip: Clip, val folder: String)
    private val fetches = ArrayList<Fetch>(); private val cancelled = HashSet<String>()
    private val lock = Object()
    @Volatile private var turn = 0; @Volatile private var open = false
    @Volatile private var now: Clip? = null
    private val sums = HashMap<String, String>()
    /** Keep the screen on: there is something to send, and the computer is there or was a moment ago. */
    val sending get() = open && on && queue().isNotEmpty() && (state == State.ON || System.nanoTime() - lastOn < 120_000_000_000)
    @Volatile private var lastOn = System.nanoTime()

    // What the screen says about the copy that is running.
    private enum class Step { CHECK, SEND, END, AGAIN }
    @Volatile private var step = Step.CHECK; @Volatile private var at = 0L; @Volatile private var size = 0L
    @Volatile private var speed = 0.0; private var seenAt = 0L; private var seen = 0L; private var shown = 0L; @Volatile private var lastMove = 0L
    /** How the copies of this round ended. Stays until the person has seen it. */
    @Volatile var ended: List<String> = emptyList(); private set
    fun seen() { ended = emptyList(); changed(false) }
    private fun step(s: Step) { step = s; lastMove = System.nanoTime(); if (s != Step.SEND) { speed = 0.0; seenAt = 0 }; changed(false) }
    private fun moved(to: Long) {
        at = to; val t = System.nanoTime(); lastMove = t
        if (seenAt == 0L) { seenAt = t; seen = to }
        else if (t - seenAt >= 1_000_000_000) { val v = (to - seen) * 1e9 / (t - seenAt); speed = if (speed == 0.0) v else speed * .7 + v * .3; seenAt = t; seen = to }
        if (t - shown > 300_000_000) { shown = t; changed(false) }
    }
    /** Videos that still have to go, in their order: first the running one, then Claude's, then the person's. */
    private fun queue(): List<Clip> {
        val asked = synchronized(lock) { fetches.map { it.clip } }; val own = synchronized(lib) { lib.all().filter { it.want.isNotEmpty() }.reversed() }
        val l = (asked + own).distinct(); val n = now
        return if (n != null && n in l) listOf(n) + (l - n) else l
    }

    /** `percent` is null while there is nothing to measure. */
    class Progress(val clip: Clip, val title: String, val line: String, val percent: Int?, val moving: Boolean, val more: Int)
    fun progress(): Progress? {
        val l = queue(); val c = l.firstOrNull() ?: return null; val pc = paired?.name ?: "your computer"; val running = c === now
        val part = if (running && size > 0) (at * 100 / size).toInt() else null; val mb = { b: Long -> (b + 500_000) / 1_000_000 }
        val stuck = step == Step.SEND && System.nanoTime() - lastMove > 5_000_000_000
        val moving = running && !busy && step != Step.AGAIN && !stuck
        val line = when {
            !on -> "Waiting. The connection to your computer is off."
            busy -> "Paused while you film"
            !moving && state != State.ON -> "Paused. " + (problem ?: "Connecting to $pc…")
            !running -> "Starting…"
            step == Step.CHECK -> "Getting it ready…"
            step == Step.END -> "Checking the copy on $pc…"
            step == Step.AGAIN -> "Paused${part?.let { " at $it%" } ?: ""}. The connection dropped. Trying again…"
            stuck -> "Paused at $part%. Waiting for the Wi-Fi…"
            else -> listOfNotNull("$part%", "${mb(at)} of ${mb(size)} MB", left()).joinToString(" · ")
        }
        return Progress(c, c.title, line, part, moving, l.size - 1)
    }
    private fun left(): String? { if (speed < 1000) return null; val s = ((size - at) / speed).toInt(); return if (s < 60) "less than a minute left" else "about ${(s + 30) / 60} min left" }

    init { lib.saved = { dirty = true; synchronized(lock) { lock.notifyAll() } } }
    @Volatile private var dirty = false; private var pushed = ""

    fun pair(code: String, phone: String) { val p = Paired.pair(code, phone); stop(); synchronized(lock) { fetches.clear() }; paired = p; put("pc", p.json()); pushed = ""; note("Paired with ${p.name}"); if (on) start() }
    fun forget() { stop(); paired = null; put("pc", null); put("pcFolder", null); synchronized(lock) { fetches.clear() }; lib.all().forEach { it.want = "" }; lib.save(); changed(false) }

    /** The app is on the screen. */
    @Volatile var visible = false; private set
    /** Something (Carry) keeps the app alive, so a running copy may go on off the screen. */
    @Volatile var carried = false
    fun show() { visible = true; open = true; start() }
    fun hide() { visible = false; rest() }
    /** Off the screen the connection lasts only as long as there is a video to send. */
    fun rest() { if (!visible && !(carried && sending)) { open = false; stop() } }
    fun cancelAll() = queue().forEach(::cancel)
    private fun start() {
        val p = paired; if (!open || !on || p == null || state != State.OFF) return
        val my = ++turn; state = State.LOOKING; problem = null; changed(false)
        thread(name = "link") { work(my, p) }; thread(name = "send") { send(my, p) }
        thread(name = "copy") { while (my == turn) { synchronized(lock) { if (!dirty) lock.wait(2000) }; if (my == turn && dirty && !busy && state == State.ON) { Thread.sleep(700); try { push(p) } catch (_: IOException) { Thread.sleep(2000) } } } }
    }
    private fun stop() { turn++; state = State.OFF; problem = null; paired?.hangUp(); now = null; synchronized(lock) { lock.notifyAll() }; changed(false) }

    private val pushing = Any()
    /** Gives the computer the scripts as they are now, if they changed. */
    private fun push(p: Paired): Unit = synchronized(pushing) {
        dirty = false; val o = lib.copy(); val s = o.toString(); if (s == pushed) return
        try { p.ask("POST", "/scripts", o, 30) } catch (e: IOException) { dirty = true; throw e }
        pushed = s
    }

    private fun work(my: Int, p: Paired) {
        var fails = 0
        while (my == turn) try {
            if (busy) { Thread.sleep(500); continue }
            if (state != State.ON) pushed = "" // the computer may have been set up again
            push(p)
            if (my != turn) return
            if (state != State.ON) { state = State.ON; lastOn = System.nanoTime(); problem = null; changed(false) }
            val skip = synchronized(lock) { fetches.joinToString(",") { it.job } }
            val l = p.ask("GET", "/jobs?wait=20&busy=$skip", null, 30, true).getJSONArray("jobs"); fails = 0
            for (i in 0 until l.length()) { if (my != turn || busy) break; job(p, l.getJSONObject(i)) }
        } catch (e: Exception) {
            if (my != turn) return
            if (state == State.ON) lastOn = System.nanoTime()
            state = State.LOOKING
            problem = if ((e as? Refused)?.code == 401) "${p.name} doesn't know this phone any more. Forget it and scan a new code." else if (e is Refused) e.message else "Can't reach ${p.name}. Is this phone on the home Wi-Fi, and is the receiver on?"
            changed(false); pause(my, minOf(3000L * ++fails, 30_000))
        }
    }
    private fun pause(my: Int, ms: Long) { val end = System.nanoTime() + ms * 1_000_000; while (my == turn && System.nanoTime() < end) Thread.sleep(200) }

    private fun job(p: Paired, j: JSONObject) {
        val id = j.getString("id"); val kind = j.getString("kind")
        if (kind == "fetch") {
            val c = synchronized(lib) { lib.all().firstOrNull { it.file == j.getString("script") } }
            if (synchronized(lock) { id in cancelled }) done(p, id, false, "stopped on the phone") // the first answer got lost
            else if (c == null) done(p, id, false, "that video isn't on the phone any more")
            else { synchronized(lock) { if (fetches.none { it.job == id }) fetches += Fetch(id, c, j.getString("folder")); lock.notifyAll() }; changed(false) }
            return
        }
        // The answer may have got lost last time: don't do a job twice.
        val old = get("pcJobs").orEmpty().lines().firstOrNull { it.startsWith("$id ") }
        val bad = if (old != null) old.substringAfter(' ') else {
            var r = ""; val latch = CountDownLatch(1)
            main { try { r = apply(kind, j) ?: "" } catch (e: Exception) { r = e.toString() } finally { put("pcJobs", (listOf("$id $r") + get("pcJobs").orEmpty().lines()).take(50).joinToString("\n")); latch.countDown() } }
            latch.await(); r
        }
        push(p); done(p, id, bad.isEmpty(), bad)
    }
    private fun done(p: Paired, id: String, ok: Boolean, why: String) { p.ask("POST", "/jobs/$id", JSONObject().put("ok", ok).put("note", why)) }

    /** On the main thread, like every change to the scripts. Returns why not, or null. */
    private fun apply(kind: String, j: JSONObject): String? {
        val t = System.currentTimeMillis(); val part = { k: String -> if (j.has(k)) j.getString(k) else null }
        when (kind) {
            "new" -> { val en = part("en") ?: ""; val zh = part("zh") ?: ""; if (en.isBlank() && zh.isBlank()) return "the script is empty"
                val x = lib.add(part("title") ?: "", en, zh, if (en.isBlank()) "zh" else if (zh.isBlank()) "en" else get("lang") ?: "en", t); note("Claude added “${x.title}”") }
            "edit" -> { val x = lib.find(j.getString("script")) ?: return "that script isn't on the phone any more"
                hold(x)?.let { return it }
                lib.change(x, j.getLong("base"), part("title"), part("en"), part("zh"), t)?.let { return it }; note("Claude changed “${x.title}”") }
            else -> return "this app doesn't know “$kind”"
        }
        changed(true); return null
    }

    // ---------- videos ----------
    fun folders(at: String): List<String> = ask("GET", "/folders" + if (at.isEmpty()) "" else "?in=" + java.net.URLEncoder.encode(at, "UTF-8")).getJSONArray("folders").let { a -> List(a.length()) { a.getString(it) } }
    fun newFolder(at: String, name: String): String = ask("POST", "/folders", JSONObject().put("in", at).put("name", name)).getString("folder")
    private fun ask(m: String, path: String, b: JSONObject? = null) = (paired ?: throw IOException("No computer is paired")).ask(m, path, b)

    /** Videos go into the input folder of a video's folder; the original there is never touched again. */
    fun send(c: Clip, folder: String) { c.want = if (folder.startsWith("Video/") && folder.count { it == '/' } == 1) "$folder/input" else folder; lib.save(); synchronized(lock) { lock.notifyAll() }; changed(false) }
    fun cancel(c: Clip) { c.want = ""; lib.save(); val p = paired; val l = synchronized(lock) { fetches.filter { it.clip === c }.also { fetches.removeAll(it.toSet()); it.forEach { f -> cancelled += f.job } } }; if (p != null) thread { l.forEach { try { done(p, it.job, false, "stopped on the phone") } catch (_: IOException) {} } }; changed(false) }
    private fun waiting() = synchronized(lib) { lib.all().lastOrNull { it.want.isNotEmpty() } }
    /** What to say about a video, or null. */
    fun about(c: Clip): String? = when {
        isSending(c) -> { val p = progress(); if (p?.clip === c && p.moving) "Sending" + (p.percent?.let { " $it%" } ?: "") else if (c === now) "Paused" else "Waiting to send" }
        c.sent.isNotEmpty() -> "On your computer"
        else -> null
    }
    fun isSending(c: Clip) = c === now || c.want.isNotEmpty() || synchronized(lock) { fetches.any { it.clip === c } }

    private class Stopped : Exception()
    private fun send(my: Int, p: Paired) {
        var fails = 0
        while (my == turn) {
            val f = synchronized(lock) { fetches.firstOrNull() }; val c = f?.clip ?: waiting()
            if (now != null && now !== c) { now = null; changed(false) } // it was stopped while it waited for another try
            if (c == null || busy || state != State.ON) { synchronized(lock) { lock.wait(1000) }; continue }
            val to = f?.folder ?: c.want
            fun end(ok: Boolean, why: String) { if (f == null) { if (c.want == to) c.want = "" } else { done(p, f.job, ok, why); synchronized(lock) { fetches.remove(f) } } }
            try {
                if (now !== c) { now = c; at = 0; size = 0 }; step(Step.CHECK)
                val path = upload(p, c, to) { my == turn && if (f == null) c.want == to else synchronized(lock) { f in fetches } }
                c.sent = path; val good = "“${c.title}” is on ${p.name}"; ended = ended - good + good; end(true, path); main { lib.save() }; note(good); fails = 0
            } catch (_: Stopped) {
            } catch (e: Exception) {
                // Lost connections are tried again; what the computer has already is kept there.
                if (my == turn) { if (e is Refused || e !is IOException || e is FileNotFoundException) try { val bad = "Couldn't send “${c.title}”: ${e.message}"; ended = ended - bad + bad; end(false, e.message ?: "$e"); main { lib.save() }; note(bad) } catch (_: IOException) { pause(my, 3000) } else { step(Step.AGAIN); pause(my, minOf(2000L * ++fails, 15_000)); continue } }
            }
            if (my == turn) { now = null; changed(false) }
        }
    }
    private fun upload(p: Paired, c: Clip, to: String, go: () -> Boolean): String = file(c).use { f ->
        val ch = f.channel; val size = ch.size()
        val sum = sums[c.file + size] ?: MessageDigest.getInstance("SHA-256").let { d ->
            val b = ByteBuffer.allocate(1 shl 20); ch.position(0)
            while (true) { b.clear(); if (ch.read(b) < 0) break; b.flip(); d.update(b); while (busy && go()) Thread.sleep(500); if (!go()) throw Stopped() }
            d.digest().joinToString("") { "%02x".format(it) }.also { sums[c.file + size] = it }
        }
        val home = synchronized(lib) { lib.scripts.firstOrNull { c in it.clips } }
        val r = p.ask("POST", "/videos", JSONObject().put("clip", c.file).put("name", c.file).put("size", size).put("sha256", sum).put("folder", to).put("script", home?.title ?: "").put("lang", c.lang).put("title", c.title).put("report", c.details), 60)
        if (r.getBoolean("done")) return r.getString("path")
        val id = r.getString("id"); var at = r.getLong("offset"); var again = true
        while (true) {
            while (at < size) {
                while (busy && go()) Thread.sleep(500)
                if (!go()) throw Stopped()
                this.at = at; this.size = size; if (step != Step.SEND) step(Step.SEND)
                val n = minOf(CHUNK, size - at)
                at = try { p.put("/videos/$id?offset=$at", n) { o ->
                    val b = ByteArray(1 shl 16); var left = n; ch.position(at)
                    while (left > 0) { val k = ch.read(ByteBuffer.wrap(b, 0, minOf(left, b.size.toLong()).toInt())); if (k < 0) throw FileNotFoundException("the video changed while it was sent"); o.write(b, 0, k); left -= k; if (!go()) throw Stopped(); moved(at + n - left) }
                }.getLong("offset") } catch (e: Refused) { e.offset ?: throw e }
            }
            this.at = size; step(Step.END)
            try { return p.ask("POST", "/finish/$id", JSONObject(), 120).getString("path") } catch (e: Refused) { if (e.offset == null || !again) throw e; at = e.offset; again = false }
        }
        @Suppress("UNREACHABLE_CODE") ""
    }
    companion object { const val CHUNK = 8L shl 20 }
}
