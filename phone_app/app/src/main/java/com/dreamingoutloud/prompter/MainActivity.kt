package com.dreamingoutloud.prompter

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.MediaStore
import android.text.InputType
import android.util.Size
import java.io.File
import android.os.*
import android.util.TypedValue
import android.view.*
import android.widget.*
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    private val dp by lazy { resources.displayMetrics.density }
    private var film: Film? = null
    private val set by lazy { Settings(prefs) }
    private val lenses by lazy { Lenses(this) }
    private val shape get() = lenses.nearest(Shape(set.lens, set.uhd, set.hdr, set.fps))
    private val pinyin by lazy { Pinyin(assets.open("pinyin.txt").bufferedReader().readText()) }
    private var back: () -> Unit = { finish() }
    private var leaving: () -> Unit = {}

    companion object { // kept while the app lives: loading takes seconds
        @Volatile var model: OnlineRecognizer? = null
        @Volatile var modelError: String? = null
        @Volatile var loadSeconds = 0.0
        @Volatile private var loading = false
        @Volatile private var saving = false
        @Volatile private var kept: Library? = null
        var linked: Link? = null; private set
        private var missed = false // the scripts changed while the app was off the screen
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (model == null && !loading) {
            loading = true
            val app = applicationContext
            thread(name = "load") {
                val t = SystemClock.elapsedRealtime()
                try { model = Listener.load(app); loadSeconds = (SystemClock.elapsedRealtime() - t) / 1000.0 }
                catch (e: Throwable) { modelError = e.toString() }
            }
        }
        val shared = if (b == null) sharedText(intent) else null
        if (shared != null) edit(lib.add(shared, System.currentTimeMillis())) else home()
    }
    override fun onStart() {
        super.onStart()
        if (film == null) mute(false)
        link.hold = { t -> if (t === editing) "the script is open for editing on the phone right now" else null }
        link.changed = { scripts -> ui.post { if (!isDestroyed) { awake(); if (scripts && film == null && !saving) redraw() else showMarks() } } }
        link.tell = { t -> ui.post { if (!isDestroyed && film == null) toast(t) } }
        link.show(); awake(); if (missed) { missed = false; if (film == null && !saving) redraw() }; ui.removeCallbacks(tick); ui.post(tick)
        thread(name = "gallery") { val changed = film == null && !saving && syncGallery(); if (changed) ui.post { if (!isDestroyed && film == null && !saving) redraw() } }
    }
    override fun onStop() { super.onStop(); ui.removeCallbacks(tick); link.changed = { scripts -> if (scripts) missed = true }; link.tell = {}; link.hide() }
    private val link: Link get() = linked ?: applicationContext.let { app ->
        val kept = app.getSharedPreferences("app", MODE_PRIVATE) // not this screen's own: the link outlives it
        Link(lib, { kept.getString(it, null) }, { k, v -> kept.edit().putString(k, v).apply() }, { f -> Handler(Looper.getMainLooper()).post { f() } }) { c ->
            ParcelFileDescriptor.AutoCloseInputStream(app.contentResolver.openFileDescriptor(Uri.parse(c.uri), "r") ?: throw java.io.FileNotFoundException("the video is gone")) }.also { linked = it }
    }
    private var editing: Text? = null
    /** Sending goes on off the screen too (Carry). The screen stays on only if that isn't running. */
    private fun awake() { if (film == null && !saving) {
        if (link.sending && link.visible) { askNotes(); Carry.start(this) }
        window.run { if (link.sending && !link.carried) addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    } }
    private fun askNotes() { if (editing == null && !prefs.getBoolean("askedNotes", false) && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) { prefs.edit().putBoolean("askedNotes", true).apply(); requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3) } }
    /** What is being sent, how far it is, what waits, and why it paused. Empty when there is nothing to say. */
    private fun strip(): View {
        val head = label("", 16f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE }; val line = label("", 14f, gold); val more = label("", 13f, quiet)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progressTintList = android.content.res.ColorStateList.valueOf(gold); progressBackgroundTintList = android.content.res.ColorStateList.valueOf(quiet) }
        val box = column().apply { background = shape(card); setPadding(14.dp(), 10.dp(), 14.dp(), 10.dp()); item(head, 0); item(line, 4); item(bar, 4); item(more, 0) }
        val show = {
            val p = link.progress(); val ended = link.ended; val put = { v: TextView, t: String -> if (v.text.toString() != t) v.text = t; v.visibility = if (t.isEmpty()) View.GONE else View.VISIBLE }
            box.visibility = if (p == null && ended.isEmpty()) View.GONE else View.VISIBLE
            bar.visibility = if (p?.percent == null) View.GONE else View.VISIBLE; p?.percent?.let { bar.progress = it }
            if (p != null) {
                put(head, (if (p.moving) "Sending" else "Waiting to send") + " “${p.title}”"); put(line, p.line)
                put(more, listOfNotNull(if (p.more == 0) null else if (p.more == 1) "1 more video is waiting." else "${p.more} more videos are waiting.", if (!link.on) null else if (link.carried) "You can lock the phone: it goes on." else "Keep this app open and the phone unlocked.").joinToString(" "))
            } else if (ended.isNotEmpty()) { put(head, ended.last()); put(line, if (ended.size > 1) ended.dropLast(1).takeLast(4).reversed().joinToString("\n") else ""); put(more, "Tap to close") }
        }
        box.isClickable = true; box.setOnClickListener { if (link.progress() == null) link.seen() else { tab = 1; query = ""; home() } }
        marks += show; show(); return box
    }
    private val tick = object : Runnable { override fun run() { if (link.progress() != null) showMarks(); ui.postDelayed(this, 1000) } }
    private val marks = ArrayList<() -> Unit>()
    private fun showMarks() = marks.toList().forEach { it() }
    override fun setContentView(v: View) { if (!keepMarks) marks.clear(); keepMarks = false; super.setContentView(v) }
    private var keepMarks = false
    private fun sharedText(i: Intent?) = i?.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.ifEmpty { null }
    private var redraw: () -> Unit = {}

    private val lib: Library get() = kept ?: synchronized(Companion) {
        kept ?: Library(File(filesDir, "scripts.json")).also { l ->
            if (l.isNew) { // first start of this version: keep what was there
                l.add("Welcome", sample("en"), sample("zh"), "en", System.currentTimeMillis() - 1)
                l.save()
            }
            kept = l
        }
    }

    /** The gallery is the truth about which videos exist. */
    private fun syncGallery(): Boolean = try {
        val found = HashMap<String, Clip>()
        val base = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        contentResolver.query(base, arrayOf("_id", "_display_name", "date_added", "duration"), "relative_path = ? AND owner_package_name = ?", arrayOf("Movies/Teleprompter/", packageName), "date_added")?.use {
            while (it.moveToNext()) { val u = ContentUris.withAppendedId(base, it.getLong(0)).toString(); val n = it.getString(1); found[u] = Clip(u, n, "", it.getLong(2) * 1000, it.getLong(3) / 1000.0, lang = if ("-zh-" in n) "zh" else if ("-en-" in n) "en" else "") }
            synchronized(lib) {
                val key = { u: String -> u.substringAfterLast('/') }
                val here = found.values.associateBy { c -> key(c.uri) }; val known = lib.all().associateBy { c -> key(c.uri) }
                val gone = known.filterKeys { k -> k !in here }.values; val extra = here.filterKeys { k -> k !in known }.values.sortedBy { c -> c.made }
                gone.forEach(lib::remove)
                extra.forEach { c -> lib.addClip(lib.scripts.singleOrNull()?.id, c.uri, c.file, c.made, c.seconds, "", c.lang) }
                gone.isNotEmpty() || extra.isNotEmpty()
            }
        } ?: false
    } catch (e: Exception) { android.util.Log.w("prompter", e); false }

    // ---------- small helpers ----------
    private fun Int.dp() = (this * dp).toInt()
    private fun label(t: String, sp: Float = 16f, color: Int = Color.WHITE) = TextView(this).apply { text = t; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_SP, sp) }
    private fun button(t: String, main: Boolean = false, f: () -> Unit) = TextView(this).apply {
        text = t; gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f); setPadding(14.dp(), 0, 14.dp(), 0); minHeight = 52.dp()
        setTextColor(if (main) 0xFF14213D.toInt() else Color.WHITE)
        background = GradientDrawable().apply { cornerRadius = 12 * dp; setColor(if (main) 0xFFFFC531.toInt() else 0xFF2B3A5C.toInt()) }
        isClickable = true; setOnClickListener { f() }
    }
    private fun row(vararg v: View) = LinearLayout(this).apply { v.forEachIndexed { i, x -> addView(x, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = 10.dp() }) } }
    private fun page(vararg v: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF14213D.toInt())
        setPadding(18.dp(), 40.dp(), 18.dp(), 24.dp())
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener { override fun onViewAttachedToWindow(v: View) = v.requestApplyInsets(); override fun onViewDetachedFromWindow(v: View) {} })
        setOnApplyWindowInsetsListener { p, i ->
            val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            p.setPadding(18.dp(), s.top + 14.dp(), 18.dp(), s.bottom + 14.dp()); i
        }
        v.forEach { addView(it, LinearLayout.LayoutParams(-1, if (it.tag == "fill") 0 else -2, if (it.tag == "fill") 1f else 0f).apply { bottomMargin = 12.dp() }) }
    }

    // ---------- lists ----------
    private var tab = 0; private var query = ""; private val scrolled = HashMap<String, Int>()
    private val gold = 0xFFFFC531.toInt(); private val quiet = 0xFF9AA6C0.toInt(); private val card = 0xFF1F2E50.toInt()
    private fun shape(color: Int, r: Float = 12f) = GradientDrawable().apply { cornerRadius = r * dp; setColor(color) }
    private fun leaveFilm() {
        leaving = {}; editing = null; marks.clear(); keepMarks = true; link.busy = false; awake()
        window.decorView.windowInsetsController?.show(WindowInsets.Type.systemBars())
    }
    private fun hideKeyboard() { currentFocus?.let { getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0) } }
    private fun icon(t: String, about: String, color: Int = Color.WHITE, f: () -> Unit) = label(t, 24f, color).apply { gravity = Gravity.CENTER; minWidth = 48.dp(); minHeight = 48.dp(); contentDescription = about; isClickable = true; setOnClickListener { f() } }
    private fun check(on: Boolean, f: () -> Unit) = icon(if (on) "✓" else "○", if (on) "Checked" else "Not checked", if (on) gold else quiet, f)
    private fun field(t: String, hint: String, lines: Boolean = false) = EditText(this).apply {
        setText(t); this.hint = hint; setHintTextColor(quiet); setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f); setPadding(12.dp(), 12.dp(), 12.dp(), 12.dp()); background = shape(card)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or if (lines) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
        if (lines) gravity = Gravity.TOP
    }
    private fun line(vararg v: View, wide: Int) = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; v.forEachIndexed { i, x -> addView(x, if (i == wide) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-2, -2)) } }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun LinearLayout.item(v: View, gap: Int = 8) = addView(v, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = gap.dp() })
    private fun scroll(name: String, v: View) = ScrollView(this).apply { tag = "fill"; addView(v); post { scrollTo(0, scrolled[name] ?: 0) }; setOnScrollChangeListener { _, _, y, _, _ -> scrolled[name] = y } }
    private fun dialog() = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
    private fun tell(t: String, m: String) { dialog().setTitle(t).setMessage(m).setPositiveButton("OK", null).show() }
    private fun menu(title: String, vararg items: Pair<String, () -> Unit>) { dialog().setTitle(title).setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }.show() }
    private fun rename(old: String, f: (String) -> Unit) {
        val e = field(old, "Title").apply { background = null; setSelectAllOnFocus(true) }
        val d = dialog().setTitle("Rename").setView(FrameLayout(this).apply { setPadding(12.dp(), 0, 12.dp(), 0); addView(e) }).setPositiveButton("Save") { _, _ -> e.text.toString().trim().ifEmpty { null }?.let(f) }.setNegativeButton("Cancel", null).create()
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE); d.show(); e.requestFocus()
    }
    private fun day(t: Long) = SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(t))
    private fun name(lang: String) = when (lang) { "zh" -> "中文"; "en" -> "English"; else -> null }

    private fun home() {
        leaveFilm(); redraw = { home() }; back = { if (query.isNotEmpty() || tab == 1) { query = ""; tab = 0; home() } else finish() }
        val list = column()
        val fill = { list.removeAllViews(); if (tab == 0) scriptList(list) else videoList(list) }
        val find = field(query, if (tab == 0) "Search scripts" else "Search videos").apply {
            addTextChangedListener(object : android.text.TextWatcher { override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable) { query = s.toString().trim(); fill() } })
        }
        fill()
        val go = { t: Int -> if (tab != t) { tab = t; query = ""; hideKeyboard(); home() } }
        val views = arrayListOf<View>(line(label("Teleprompter", 24f), icon("⚙", "Settings") { settings() }, wide = 0), strip(), find)
        if (tab == 0) views += row(button("+ New script") { edit(lib.add("New script", "", "", prefs.getString("lang", "en")!!, System.currentTimeMillis()), true) }, button("From clipboard") { fromClipboard() })
        views += scroll("home$tab", list)
        views += row(button("Scripts", tab == 0) { go(0) }, button("Videos", tab == 1) { go(1) })
        setContentView(page(*views.toTypedArray()))
    }
    private fun clipboard() = getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()?.ifEmpty { null }
    private fun fromClipboard() { val t = clipboard(); if (t == null) toast("There is no text on the clipboard") else edit(lib.add(t, System.currentTimeMillis())) }

    private fun scriptList(to: LinearLayout) {
        val l = lib.scripts.filter { query.isEmpty() || it.has(query) }
        if (l.isEmpty()) to.item(label(if (query.isEmpty()) "No scripts yet." else "No script has “$query”.", 16f, quiet))
        l.forEach { t ->
            val words = column().apply {
                addView(label(t.title, 18f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                val n = t.clips.size
                addView(label(listOfNotNull(if (n == 0) "No videos" else if (n == 1) "1 video" else "$n videos", listOfNotNull("English".takeIf { t.en.isNotBlank() }, "中文".takeIf { t.zh.isNotBlank() }).joinToString(" + ").ifEmpty { null }, day(t.changed)).joinToString(" · "), 13f, quiet))
                setPadding(0, 12.dp(), 0, 12.dp())
            }
            to.item(line(check(t.checked) { t.checked = !t.checked; lib.save(); redraw() }, words, icon("⋮", "More for ${t.title}") { scriptMenu(t) { home() } }, wide = 1).apply { background = shape(card); isClickable = true; setOnClickListener { hideKeyboard(); open(t) } })
        }
    }
    private fun scriptMenu(t: Text, after: () -> Unit) = menu(t.title,
        "Edit" to { edit(t) }, "Rename" to { rename(t.title) { n -> lib.rename(t, n, System.currentTimeMillis()); after() } },
        "Delete" to { deleteScript(t) })
    private fun deleteScript(t: Text) {
        val n = t.clips.size; val d = dialog().setTitle("Delete “${t.title}”?").setNegativeButton("Cancel", null)
        if (n == 0) d.setMessage("The script is deleted for good.").setPositiveButton("Delete") { _, _ -> lib.remove(t); home() }
        else d.setMessage("It has $n ${if (n == 1) "video" else "videos"}. If you keep them, you find them under Videos. ${t.clips.count { it.sent.isEmpty() }.let { if (it == 0) "All of them were copied to your computer." else if (it == n) "None of them was sent to your computer." else "$it of them ${if (it == 1) "wasn't" else "weren't"} sent to your computer." }} Deleting can't be undone.")
            .setPositiveButton("Keep videos") { _, _ -> lib.remove(t); home() }
            .setNeutralButton("Delete videos too") { _, _ -> deleteVideos(t.clips.toList()) { lib.remove(t); home() } }
        d.show()
    }

    private fun videoList(to: LinearLayout) {
        var any = false
        (lib.scripts.map { it.title to it.clips } + ("No script" to lib.loose)).forEach { (title, clips) ->
            val l = clips.filter { query.isEmpty() || title.contains(query, true) || it.title.contains(query, true) }
            if (l.isEmpty()) return@forEach
            any = true; to.item(label(title, 15f, gold).apply { setPadding(0, 6.dp(), 0, 0) }); l.forEach { to.item(video(it)) }
        }
        if (!any) to.item(label(if (query.isEmpty()) "No videos yet. Open a script and tap Record." else "No video matches “$query”.", 16f, quiet))
    }
    private fun video(c: Clip): View {
        val pic = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = shape(0xFF000000.toInt(), 8f); clipToOutline = true }
        thread { try { val b = contentResolver.loadThumbnail(Uri.parse(c.uri), Size(256, 256), null); ui.post { pic.setImageBitmap(b) } } catch (_: Exception) {} }
        val s = c.seconds.toInt()
        val words = column().apply {
            addView(label(c.title, 17f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            addView(label(listOfNotNull(String.format(Locale.US, "%d:%02d", s / 60, s % 60), name(c.lang), day(c.made)).joinToString(" · "), 13f, quiet))
            val at = label("", 13f, gold); addView(at); val show = { val a = link.about(c); at.text = a; at.visibility = if (a == null) View.GONE else View.VISIBLE }; marks += show; show()
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = shape(card); setPadding(8.dp(), 8.dp(), 0, 8.dp())
            addView(pic, LinearLayout.LayoutParams(54.dp(), 72.dp()).apply { marginEnd = 12.dp() }); addView(words, LinearLayout.LayoutParams(0, -2, 1f))
            addView(check(c.checked) { c.checked = !c.checked; lib.save(); redraw() }); addView(icon("⋮", "More for ${c.title}") { videoMenu(c) })
            isClickable = true; setOnClickListener { watch(c) }
        }
    }
    private fun watch(c: Clip) = try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(c.uri), "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } catch (_: Exception) { toast("Open it in the gallery") }
    private fun videoMenu(c: Clip) {
        val items = arrayListOf<Pair<String, () -> Unit>>("Watch" to { watch(c) }, "Rename" to { rename(c.title) { n -> c.title = n; lib.save(); redraw() } })
        val others = lib.scripts.filter { c !in it.clips }
        if (others.isNotEmpty()) items += "Move to another script" to { menu("Move to", *others.map { t -> t.title to { lib.move(c, t); redraw() } }.toTypedArray()) }
        if (c.details.isNotEmpty()) items += "Recording details" to {
            dialog().setTitle(c.title).setMessage(c.details).setPositiveButton("Close", null).setNeutralButton("Copy") { _, _ -> getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("details", c.details)); toast("Copied") }.show()
            Unit
        }
        items.add(1, if (link.isSending(c)) "Stop sending" to { link.cancel(c) } else (if (c.sent.isEmpty()) "Send to computer" else "Send to computer again") to { askSend(c) })
        items += "Delete" to { dialog().setTitle("Delete “${c.title}”?").setMessage(if (c.sent.isEmpty()) "It wasn't sent to your computer. If you haven't copied it anywhere, this is the only copy, and it is deleted for good." else "It is deleted from the phone for good. Your computer got a copy:\n${c.sent.split('/').takeLast(3).joinToString("/")}").setPositiveButton("Delete") { _, _ -> deleteVideos(listOf(c)) { redraw() } }.setNegativeButton("Cancel", null).show(); Unit }
        menu(c.title, *items.toTypedArray())
    }
    private var asked: Pair<List<Clip>, () -> Unit>? = null
    private fun deleteVideos(l: List<Clip>, then: () -> Unit) {
        val locked = l.filter { c -> try { contentResolver.delete(Uri.parse(c.uri), null, null); lib.remove(c); false } catch (_: SecurityException) { true } }
        if (locked.isEmpty()) { then(); return }
        asked = locked to then // files from an earlier install need the phone's own question
        try { startIntentSenderForResult(MediaStore.createDeleteRequest(contentResolver, locked.map { Uri.parse(it.uri) }).intentSender, 7, null, 0, 0, 0) } catch (e: Exception) { asked = null; redraw(); toast("Couldn't delete: ${e.message}") }
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) { val a = asked; if (code == 7 && a != null) { asked = null; if (result == RESULT_OK) { a.first.forEach(lib::remove); a.second() } else redraw() } }

    // ---------- settings ----------
    private fun settings() {
        redraw = { settings() }; back = { home() }; hideKeyboard()
        val p = link.paired
        fun option(t: String, about: String, f: () -> Unit) = line(column().apply { addView(label(t, 19f)); addView(label(about, 13f, quiet)); setPadding(16.dp(), 14.dp(), 0, 14.dp()) }, label("›", 26f, quiet).apply { setPadding(0, 0, 16.dp(), 0) }, wide = 0).apply { background = shape(card); contentDescription = t; isClickable = true; setOnClickListener { f() } }
        setContentView(page(line(icon("‹", "Back") { home() }, label("Settings", 21f), wide = 1),
            option("General", "Voice scrolling, appearance, audio, camera, voice commands") { general() },
            option("MCP", if (!link.on) "Let Claude on your computer use your scripts. Off." else if (p == null) "On, no computer yet" else "On, paired with ${p.name}") { mcp() }))
    }
    private fun general() {
        redraw = {}; back = { settings() }
        val band = Band(this, Script("This is how your script looks. Words you have said turn gray, and the text glides up as you read.\n\n这里是新的一段。念过的字会变灰，文字会跟着你的声音慢慢往上走。\n\nSettings change right here.", pinyin), set) {}
        band.show(9)
        val shell = FrameLayout(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFB98E6B.toInt(), 0xFF5A7FA6.toInt())); addView(band, FrameLayout.LayoutParams(-1, 190.dp())) }
        val c = column()
        val redo = { band.restyle() }
        voiceSettings(c) {}; lookSettings(c, redo); audioSettings(c) {}
        val cam = column(); fun fill() { cam.removeAllViews(); cameraSettings(cam) { fill() } }
        fill(); c.section("CAMERA") { addView(cam); overlaySettings(this, redo) }; commandSettings(c) {}
        setContentView(page(line(icon("‹", "Back") { settings() }, label("General", 21f), wide = 1), shell, scroll("settings", c)))
    }
    private fun LinearLayout.head(t: String) = addView(label(t, 14f, gold).apply { setPadding(0, 16.dp(), 0, 6.dp()) })
    /** A heading that opens and closes what is under it. The app remembers which ones are open. */
    private fun LinearLayout.section(t: String, fill: LinearLayout.() -> Unit) {
        val inside = column(); val arrow = label("▾", 26f, gold).apply { gravity = Gravity.CENTER }
        val top = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL; addView(arrow, LinearLayout.LayoutParams(24.dp(), 48.dp()).apply { marginEnd = 8.dp() }); addView(label(t, 15f, gold)) }.apply { minimumHeight = 48.dp(); contentDescription = t; isClickable = true }
        fun show() { val on = prefs.getBoolean("open $t", false); arrow.rotation = if (on) 0f else -90f; inside.visibility = if (on) View.VISIBLE else View.GONE; top.stateDescription = if (on) "Open" else "Closed"; if (on && inside.childCount == 0) inside.fill() }
        top.setOnClickListener { prefs.edit().putBoolean("open $t", !prefs.getBoolean("open $t", false)).apply(); show() }
        addView(top); addView(inside); addView(View(this@MainActivity).apply { setBackgroundColor(0xFF2B3A5C.toInt()) }, LinearLayout.LayoutParams(-1, maxOf(1, 1.dp()))); show()
    }
    private fun LinearLayout.hint(t: String) = item(label(t, 13f, quiet), 6)
    private fun LinearLayout.pick(names: List<String>, now: Int, can: (Int) -> Boolean = { true }, f: (Int) -> Unit) {
        val r = LinearLayout(this@MainActivity); var at = now
        fun fill() {
            r.removeAllViews()
            names.forEachIndexed { i, n -> r.addView(button(n, i == at) { if (can(i)) { at = i; f(i); fill() } }.apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); setPadding(4.dp(), 0, 4.dp(), 0); minHeight = 46.dp(); if (!can(i)) alpha = .4f }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = 6.dp() }) }
        }
        fill(); item(r)
    }
    private fun LinearLayout.toggle(t: String, on: Boolean, hint: String? = null, f: (Boolean) -> Unit) {
        item(Switch(this@MainActivity).apply { text = t; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); minHeight = 46.dp(); isChecked = on; setOnCheckedChangeListener { _, v -> f(v) } }, 0)
        if (hint != null) hint(hint)
    }
    private fun LinearLayout.slide(t: String, unit: String, from: Int, to: Int, now: Int, step: Int = 1, f: (Int) -> Unit) {
        val v = label("$now$unit", 14f, quiet)
        item(line(label(t, 16f), v, wide = 0), 0)
        item(SeekBar(this@MainActivity).apply {
            max = (to - from) / step; progress = (now - from) / step; contentDescription = t; minimumHeight = 40.dp()
            val c = android.content.res.ColorStateList.valueOf(gold); progressTintList = c; thumbTintList = c
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onStartTrackingTouch(s: SeekBar) {}; override fun onStopTrackingTouch(s: SeekBar) {}
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) { val x = from + p * step; v.text = "$x$unit"; f(x) } } })
        }, 6)
    }
    private fun LinearLayout.colors(t: String, all: IntArray, names: List<String>, now: Int, f: (Int) -> Unit) {
        item(label(t, 16f), 4); val r = LinearLayout(this@MainActivity); var at = now
        fun fill() {
            r.removeAllViews()
            all.forEachIndexed { i, c -> r.addView(View(this@MainActivity).apply { contentDescription = "$t: ${names[i]}"; background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c); setStroke((if (c == at) 4 else 1).dp(), if (c == at) gold else quiet) }; setOnClickListener { at = c; f(c); fill() } }, LinearLayout.LayoutParams(40.dp(), 40.dp()).apply { marginEnd = 12.dp() }) }
        }
        fill(); item(r, 10)
    }
    private fun cameraSettings(c: LinearLayout, again: () -> Unit) = with(c) {
        val now = shape
        item(label("Lens", 16f), 4)
        pick(LENSES, now.lens, { lenses.has(it) }) { set.lens = it; again() }
        item(label("Video format", 16f), 4)
        val hdr = lenses.can(now.copy(hdr = true))
        pick(listOf("Standard", "HDR"), if (now.hdr) 1 else 0, { it == 0 || hdr }) { set.hdr = it == 1; again() }
        hint(if (hdr) "Standard looks right everywhere. HDR (high dynamic range) keeps more detail in bright and dark parts, but some apps show it with dull colors." else "HDR (high dynamic range) isn't available with this lens, quality and frame rate on this phone.")
        item(label("Video quality", 16f), 4)
        val uhd = lenses.can(now.copy(uhd = true, hdr = false))
        pick(listOf("1080p HD", "4K"), if (now.uhd) 1 else 0, { it == 0 || uhd }) { set.uhd = it == 1; again() }
        hint(if (uhd) "4K files are about three times as big, and the phone gets warmer." else "4K isn't available with this lens and frame rate on this phone.")
        item(label("Frame rate", 16f), 4)
        val off = RATES.filter { !lenses.can(now.copy(fps = it, hdr = false)) && it != now.fps }
        pick(RATES.map { "$it" }, RATES.indexOf(now.fps), { RATES[it] !in off }) { set.fps = RATES[it]; again() }
        if (off.isNotEmpty()) hint("${off.joinToString(" and ")} ${if (off.size > 1) "aren't" else "isn't"} available with this lens and quality on this phone.")
    }
    private fun overlaySettings(c: LinearLayout, changed: () -> Unit) = with(c) {
        slide("Overlay background opacity", "%", 0, 100, set.opacity) { set.opacity = it; changed() }
        toggle("Detach video overlay", set.detach, "Off: the script stays at the top, next to the lens. On: drag the bar under the script to move it anywhere.") { set.detach = it; if (!it) set.windowTop = -1; changed() }
    }
    private fun audioSettings(c: LinearLayout, changed: () -> Unit) = c.section("AUDIO") {
        toggle("Mute notifications while listening", set.quiet && notes.isNotificationPolicyAccessGranted, "Turns on Do not disturb while you rehearse or record, then puts it back. The phone asks you to allow this once.") {
            set.quiet = it
            if (it && !notes.isNotificationPolicyAccessGranted) try { startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)); toast("Allow Do not disturb for Teleprompter") } catch (_: Exception) { toast("This phone doesn't offer that setting") }
        }
        toggle("Show microphone and input level", set.level) { set.level = it; changed() }
    }
    private fun commandSettings(c: LinearLayout, changed: () -> Unit) = c.section("VOICE COMMANDS") {
        toggle("Voice commands", set.commands, "Say one of these while you rehearse or record. “Start recording” works while you rehearse. The words are heard in the video too, so cut them out later.") { set.commands = it; changed() }
        COMMANDS.forEach { item(line(label(it.about, 15f), label("“${it.en}” · ${it.zh}", 13f, quiet), wide = 0), 10) }
    }
    private val notes by lazy { getSystemService(android.app.NotificationManager::class.java) }
    private fun mute(on: Boolean) = try {
        if (!notes.isNotificationPolicyAccessGranted) Unit
        else if (on) { if (set.quiet && notes.currentInterruptionFilter == android.app.NotificationManager.INTERRUPTION_FILTER_ALL) { set.wasQuiet = 1; notes.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALARMS) } }
        else if (set.wasQuiet == 1) { notes.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALL); set.wasQuiet = 0 }
        Unit
    } catch (e: Exception) { android.util.Log.w("prompter", e); Unit }
    private fun voiceSettings(c: LinearLayout, changed: () -> Unit) = c.section("VOICE SCROLLING") {
        toggle("Allow scrolling back", set.backward, "The script goes back up when you repeat an earlier line.") { set.backward = it; changed() }
        toggle("Show recognized words", set.words, "Shows what the phone hears, under the script.") { set.words = it; changed() }
    }
    private fun lookSettings(c: LinearLayout, changed: () -> Unit) = c.section("APPEARANCE") {
        fun fill() {
            item(label("Font", 16f), 4)
            pick(Settings.FONTS, set.font) { set.font = it; changed() }
            slide("Font size", "", 14, 56, set.size) { set.size = it; changed() }
            toggle("Pinch to zoom the text", set.pinch) { set.pinch = it }
            slide("Paragraph spacing", "%", 0, 200, set.paragraph, 10) { set.paragraph = it; changed() }
            slide("Line spacing", "%", 80, 200, set.line, 4) { set.line = it; changed() }
            slide("Side margins", "%", 0, 30, set.side) { set.side = it; changed() }
            slide("Active line position", "% down", 0, 80, set.active, 2) { set.active = it; changed() }
            slide("Script window height", "", 120, 520, set.height, 4) { set.height = it; changed() }
            colors("Text color", Settings.TEXT, listOf("white", "yellow", "green", "red", "blue", "black"), set.color) { set.color = it; changed() }
            colors("Background color", Settings.BACK, listOf("black", "gray", "navy", "green", "white", "cream"), set.back) { set.back = it; changed() }
            toggle("Mirror the script", set.mirror, "For a glass teleprompter in front of a camera. The video isn't mirrored.") { set.mirror = it; changed() }
            item(button("Reset appearance") { set.resetLook(); changed(); removeAllViews(); fill() }, 16)
        }
        fill()
    }

    // ---------- the computer ----------
    private fun mcp() {
        redraw = { mcp() }; back = { settings() }
        val c = column(); var was: Any? = null
        fun fill(): Unit = with(c) {
            val l = link; val p = l.paired; val now = listOf(l.on, p, l.state, l.problem, l.folder, l.log.firstOrNull()); if (now == was) return; was = now
            removeAllViews()
            toggle("Connect to my computer", l.on, "Off: the app doesn't use the network at all. On: while the app is open or sends a video, it talks to your paired computer on your home Wi-Fi, and to nothing else.") { v -> l.on = v; fill() }
            if (!l.on) return
            if (p == null) {
                head("PAIR"); item(label("On the computer, type this in the folder teleprompter/mcp:", 16f), 6)
                item(label("uv run teleprompter.py pair", 15f).apply { typeface = android.graphics.Typeface.MONOSPACE; background = shape(card); setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp()) }, 10)
                item(row(button("Paste the code") { clipboard()?.let { pair(it) } ?: toast("There is no text on the clipboard") }, button("Scan the code", true) { scan() }))
                return
            }
            head("COMPUTER"); item(label(p.name, 19f), 2)
            item(label(when (l.state) { Link.State.ON -> "Connected"; Link.State.LOOKING -> l.problem ?: "Connecting…"; else -> "Not connected" }, 15f, if (l.state == Link.State.ON) 0xFF2BE58B.toInt() else quiet), 10)
            item(label("Folder for videos you send", 16f), 2); item(row(button(l.folder?.substringAfter('/') ?: "Choose a folder") { pickFolder { f -> l.folder = f; fill() } }))
            hint("Videos go into its input folder. You send a video from its ⋮ menu. Nothing is sent by itself.")
            head("WHAT CLAUDE CAN DO")
            hint("Read your scripts. Add a script. Change a script: you can undo it on the script's page. Copy a video to your computer when you ask for it.")
            hint("Claude can't delete a script or a video.")
            if (l.log.isNotEmpty()) { head("RECENT"); l.log.take(8).forEach { (t, s) -> hint("${day(t)}: $s") } }
            item(button("Forget this computer") { dialog().setTitle("Forget ${p.name}?").setMessage("The app disconnects from it. Your scripts and videos stay. To connect again, scan a new code.").setPositiveButton("Forget") { _, _ -> l.forget(); fill() }.setNegativeButton("Cancel", null).show() }.apply { (layoutParams as? LinearLayout.LayoutParams)?.topMargin = 12.dp() }, 16)
        }
        fill(); setContentView(page(line(icon("‹", "Back") { settings() }, label("MCP", 21f), wide = 1), scroll("mcp", c))); marks += { fill() }
    }
    private fun work(f: () -> Unit) { thread { try { f() } catch (e: Exception) { ui.post { if (!isDestroyed) tell("That didn't work", when (e) { is Refused, is IllegalArgumentException -> e.message ?: "$e"; else -> "The computer can't be reached. Check that this phone is on the home Wi-Fi and that the receiver is on.\n\n${e.message}" }) } } } }
    private fun pair(code: String) { toast("Pairing…"); work { link.pair(code, Build.MODEL); ui.post { if (!isDestroyed) mcp() } } }

    private var scanner: Scanner? = null
    private fun scan() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.CAMERA), 2); return }
        val view = SurfaceView(this); val stop = { scanner?.close(); scanner = null }
        redraw = {}; leaving = { stop(); leaving = {}; mcp() }; back = leaving
        val box = FrameLayout(this).apply { tag = "fill"; setBackgroundColor(Color.BLACK); addView(view, FrameLayout.LayoutParams(resources.displayMetrics.widthPixels, resources.displayMetrics.widthPixels * W / H, Gravity.CENTER)) }
        setContentView(page(line(icon("‹", "Back") { back() }, label("Scan the code", 21f), wide = 1), label("Point the phone at the square code on the computer's screen.", 15f, quiet), box))
        view.holder.setFixedSize(W, H)
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {}
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) { if (scanner == null && w == W) scanner = try { Scanner(this@MainActivity, h.surface, { e -> ui.post { if (scanner != null) { leaving(); tell("The camera didn't start", e) } } }) { t -> ui.post { if (scanner != null) { leaving(); pair(t) } } } } catch (e: Exception) { tell("The camera didn't start", "$e"); null } }
            override fun surfaceDestroyed(h: SurfaceHolder) { stop() }
        })
    }

    private fun askSend(c: Clip) {
        if (!link.on || link.paired == null) { toast("First connect your computer here"); mcp(); return }
        val send = { f: String -> link.folder = f; link.send(c, f); toast(if (link.state == Link.State.ON) "Sending. You can lock the phone: it goes on." else "It is sent when your computer is connected.") }
        val f = link.folder ?: return pickFolder(f = send)
        dialog().setTitle("Send “${c.title}”?").setMessage("To ${f.substringAfter('/')} on ${link.paired?.name}. The phone keeps its copy.").setPositiveButton("Send") { _, _ -> send(f) }.setNeutralButton("Other folder") { _, _ -> pickFolder(f = send) }.setNegativeButton("Cancel", null).show()
    }
    /** Folders on the computer: first the allowed ones, then those inside. */
    private fun pickFolder(at: String = "", f: (String) -> Unit) {
        work {
            val l = link.folders(at)
            if (at.isEmpty() && l.size == 1) { ui.post { if (!isDestroyed) pickFolder(l[0], f) }; return@work }
            ui.post {
                if (isDestroyed) return@post
                if (at.isEmpty()) menu("Choose a folder", *l.map { d -> d to { pickFolder(d, f) } }.toTypedArray())
                else menu(at, "+ New folder" to { newFolder(at, f) }, *(if (at.startsWith("Video")) emptyArray() else arrayOf("This folder" to { f(at) })), *l.map { d -> d.substringAfterLast('/') to { f(d) } }.toTypedArray())
            }
        }
    }
    private fun newFolder(at: String, f: (String) -> Unit) {
        val e = field(SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + "-", "Name").apply { background = null; setSelection(text.length) }
        dialog().setTitle("New folder").setView(FrameLayout(this).apply { setPadding(12.dp(), 0, 12.dp(), 0); addView(e) }).setNegativeButton("Cancel", null)
            .setPositiveButton("Create") { _, _ -> val n = e.text.toString().trim().trimEnd('-'); work { val d = link.newFolder(at, n); ui.post { if (!isDestroyed) f(d) } } }.show()
    }

    // ---------- one script ----------
    private fun languages(t: Text, f: (String) -> Unit) = row(button("English", t.lang != "zh") { if (t.lang != "en") f("en") }, button("中文", t.lang == "zh") { if (t.lang != "zh") f("zh") })
    private fun setLanguage(t: Text, l: String) { t.lang = l; lib.save(); prefs.edit().putString("lang", l).apply() }

    private fun open(t: Text) {
        leaveFilm(); redraw = { open(t) }; back = { home() }
        val title = label(t.title, 21f).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setOnClickListener { rename(t.title) { n -> lib.rename(t, n, System.currentTimeMillis()); open(t) } } }
        val body = label(t.body.trim().ifEmpty { "No ${if (t.lang == "zh") "Chinese" else "English"} version yet. Tap to add it." }, 16f, if (t.body.isBlank()) quiet else 0xFFD5DCEC.toInt()).apply {
            maxLines = 9; ellipsize = android.text.TextUtils.TruncateAt.END; background = shape(card); setPadding(14.dp(), 12.dp(), 14.dp(), 12.dp()); isClickable = true; setOnClickListener { edit(t) }
        }
        val c = column(); c.item(body); c.item(button("Edit text") { edit(t) }, 16)
        t.before?.let { b -> c.item(line(label(if (b.mine) "Claude changed this script, ${day(b.at)}" else "Claude's change is undone", 14f, quiet), button(if (b.mine) "Undo" else "Redo") { lib.undo(t, System.currentTimeMillis()); open(t) }, wide = 0), 16) }
        c.item(label(if (t.clips.isEmpty()) "No videos yet" else "Videos (${t.clips.size})", 15f, gold)); t.clips.forEach { c.item(video(it)) }
        setContentView(page(line(icon("‹", "Back") { home() }, title, icon("⋮", "More") { scriptMenu(t) { open(t) } }, wide = 1), strip(), languages(t) { l -> setLanguage(t, l); open(t) },
            scroll("script${t.id}", c), row(button("Rehearse") { begin(t, false) }, button("Record", true) { begin(t, true) })))
    }

    private fun edit(t: Text, fresh: Boolean = false) {
        leaveFilm()
        val title = field(if (fresh) "" else t.title, "Title"); val body = field(t.body, "Write or paste the script here", true).apply { tag = "fill" }
        val save = {
            val words = body.text.toString(); val now = System.currentTimeMillis()
            // A first text goes to its own language, whatever the switch says.
            if (words.isNotBlank() && (if (t.lang == "zh") t.en else t.zh).isBlank()) { val l = Library.language(words); if (l != t.lang) { t.body = ""; setLanguage(t, l) } }
            lib.edit(t, title.text.toString().trim(), words, now)
        }
        val done = { save(); leaving = {}; hideKeyboard(); if (t.en.isBlank() && t.zh.isBlank() && t.clips.isEmpty() && title.text.isBlank()) { lib.remove(t); home() } else open(t) }
        leaving = save; back = done; redraw = {}; editing = t
        setContentView(page(title, languages(t) { l -> save(); setLanguage(t, l); edit(t, title.text.isBlank()) }, body,
            row(button("Paste") { clipboard()?.let { val a = maxOf(body.selectionStart, 0); val b = maxOf(body.selectionEnd, a); body.text.replace(a, b, it) } ?: toast("There is no text on the clipboard") }, button("Done", true) { done() })))
        if (fresh && t.body.isEmpty()) { body.requestFocus() }
    }
    private fun sample(n: String) = assets.open("script_$n.txt").bufferedReader().readText().trim()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private var pending: Pair<Text, Boolean>? = null
    private fun begin(text: Text, record: Boolean) {
        if (unitsOf(text.body, pinyin).isEmpty()) { toast("This script has no text yet"); return }
        val need = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (need.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) { pending = text to record; requestPermissions(need, 1); return }
        val left = minutesLeft()
        if (record && left < 2) { toast("Not enough space on the phone: about $left minutes left"); return }
        if (record && left < 10) toast("Space for about $left more minutes")
        link.busy = true; film = Film(text, record).also { it.open() }
    }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        if (c == 2) { if (r.firstOrNull() == PackageManager.PERMISSION_GRANTED) scan() else toast("Without the camera, use “Paste the code”."); return }
        if (c == 3) return
        val x = pending; pending = null
        if (r.isNotEmpty() && r.all { it == PackageManager.PERMISSION_GRANTED }) x?.let { begin(it.first, it.second) }
        else toast("The app needs the camera and the microphone. You can allow them in the phone's settings.")
    }
    private fun minutesLeft() = StatFs(Environment.getExternalStorageDirectory().path).availableBytes / ((shape.rate + 200_000L) / 8 * 60)

    override fun onPause() { super.onPause(); leaving(); film?.end("The app went to the background, so the take was stopped.") }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { val f = film; if (f != null) { if (!f.closePanel()) f.end(null) } else back() }

    // ---------- filming ----------
    @SuppressLint("SetTextI18n")
    private inner class Film(val home: Text, val record: Boolean) {
        val lang = home.lang
        val script = Script(home.body.trim(), pinyin)
        val follower = Follower(script, pinyin)
        var camera: Camera? = null; var mic: Microphone? = null; var take: Take? = null; var listener: Listener? = null
        var ended = false; @Volatile var rolling = false
        var started = 0L; var heat = 0; var heatNote = ""
        val moves = StringBuilder(); val delays = ArrayList<Double>(); var touches = 0; var heardAll = ""
        val power = getSystemService(PowerManager::class.java)
        val battery0 = battery()
        val heatWatch = PowerManager.OnThermalStatusChangedListener { ui.post { onHeat(it) } }
        lateinit var band: Band
        val clock = label("", 16f); val note = label("", 14f, 0xFFFFC531.toInt())
        val count = label("", 96f).apply { gravity = Gravity.CENTER; setShadowLayer(12f, 0f, 0f, Color.BLACK) }
        val heardAt = label("", 15f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.START; setPadding(12.dp(), 5.dp(), 12.dp(), 5.dp()); background = shape(0x99000000.toInt(), 8f) }
        var recordNext = false
        val ear = label("🎤", 14f).apply { contentDescription = "Microphone" }
        val meter = ProgressBar(this@MainActivity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }

        fun open() {
            leaving = {}; back = {}
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.decorView.windowInsetsController?.apply { hide(WindowInsets.Type.systemBars()); systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
            val wide = resources.displayMetrics.widthPixels
            band = Band(this@MainActivity, script, set) { p -> touches++; follower.jumpTo(p); log("touch", p) }
            val preview = SurfaceView(this@MainActivity)
            val root = FrameLayout(this@MainActivity).apply { setBackgroundColor(Color.BLACK) }
            root.addView(preview, FrameLayout.LayoutParams(-1, wide * W / H, Gravity.TOP))
            root.addView(count, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
            val bandAt = FrameLayout.LayoutParams(-1, set.height.dp(), Gravity.TOP).apply { setMargins(10.dp(), 40.dp(), 10.dp(), 0) }
            root.addView(band, bandAt)
            root.addView(heardAt, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { marginStart = 10.dp(); marginEnd = 10.dp() })
            root.addView(handle, FrameLayout.LayoutParams(160.dp(), 30.dp(), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            val bottom = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(14.dp(), 8.dp(), 14.dp(), 14.dp()); setBackgroundColor(0x99000000.toInt()) }
            bottom.addView(note)
            bottom.addView(LinearLayout(this@MainActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(clock, LinearLayout.LayoutParams(0, -2, 1f)); addView(ear); addView(meter, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = 6.dp() })
                addView(icon("⚙", "Settings") { panel(root) }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = 6.dp() })
                if (!record) addView(button("Record") { recordNext = true; end(null) }, LinearLayout.LayoutParams(-2, -2))
                addView(button("Stop", true) { end(null) }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = 8.dp() })
            })
            root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            root.setOnApplyWindowInsetsListener { _, i ->
                restTop = maxOf(i.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout()).top, 24.dp()) + 8.dp(); apply(); i
            }
            root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener { override fun onViewAttachedToWindow(v: View) = v.requestApplyInsets(); override fun onViewDetachedFromWindow(v: View) {} })
            apply(); setContentView(root)
            power.addThermalStatusListener(heatWatch); mute(true)
            preview.holder.setFixedSize(W, H)
            preview.holder.addCallback(object : SurfaceHolder.Callback {
                var ready = false
                override fun surfaceCreated(h: SurfaceHolder) {}
                override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) { if (!ready && w == W && hh == H) { ready = true; if (!ended) camera(h.surface) } }
                override fun surfaceDestroyed(h: SurfaceHolder) { end("The screen was closed, so the take was stopped.") }
            })
        }
        /** Uses the settings as they are now. */
        fun apply() {
            val top = if (set.detach && set.windowTop >= 0) set.windowTop.dp() else restTop
            place(top); band.restyle()
            handle.visibility = if (set.detach) View.VISIBLE else View.GONE
            meter.visibility = if (set.level) View.VISIBLE else View.INVISIBLE; ear.visibility = meter.visibility
            follower.backward = set.backward; follower.commands = set.commands
            heardAt.visibility = if (set.words) View.VISIBLE else View.GONE
        }
        var restTop = 32.dp()
        fun place(top: Int) {
            fun put(v: View, y: Int) { v.layoutParams = (v.layoutParams as FrameLayout.LayoutParams).apply { topMargin = y } }
            band.layoutParams = (band.layoutParams as FrameLayout.LayoutParams).apply { height = set.height.dp(); topMargin = top }
            put(handle, top + set.height.dp()); put(heardAt, top + set.height.dp() + (if (set.detach) 34 else 6).dp())
        }
        @SuppressLint("ClickableViewAccessibility")
        val handle = FrameLayout(this@MainActivity).apply {
            contentDescription = "Move the script"
            addView(View(context).apply { background = shape(0xE6FFFFFF.toInt(), 3f) }, FrameLayout.LayoutParams(64.dp(), 6.dp(), Gravity.CENTER))
            var from = 0f; var was = 0
            setOnTouchListener { v, e ->
                val y = (band.layoutParams as FrameLayout.LayoutParams).topMargin
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { from = e.rawY; was = y }
                    MotionEvent.ACTION_MOVE -> place((was + (e.rawY - from).toInt()).coerceIn(restTop, maxOf(restTop, (v.parent as View).height - set.height.dp() - 150.dp())))
                    MotionEvent.ACTION_UP -> set.windowTop = (y / dp).toInt()
                }
                true
            }
        }
        var panel: View? = null
        /** Settings under the script, so every change shows at once. */
        fun panel(root: FrameLayout) {
            if (closePanel()) return
            val c = column().apply { voiceSettings(this) { apply() }; lookSettings(this) { apply() }; audioSettings(this) { apply(); mute(true) }; section("CAMERA") { overlaySettings(this) { apply() } }; commandSettings(this) { apply() } }
            panel = column().apply {
                setBackgroundColor(0xF214213D.toInt()); setPadding(16.dp(), 6.dp(), 16.dp(), 0); isClickable = true
                addView(line(label("Settings", 19f), icon("✕", "Close") { closePanel() }, wide = 0)); addView(ScrollView(this@MainActivity).apply { addView(c) }, LinearLayout.LayoutParams(-1, 0, 1f))
            }
            root.addView(panel, FrameLayout.LayoutParams(-1, resources.displayMetrics.heightPixels * 42 / 100, Gravity.BOTTOM).apply { bottomMargin = 92.dp() })
        }
        fun closePanel(): Boolean { val p = panel ?: return false; (p.parent as? ViewGroup)?.removeView(p); panel = null; return true }

        fun camera(s: Surface) = try {
            if (record) take = Take(this@MainActivity, fileName(lang, home.made + 1), shape)
            camera = Camera(this@MainActivity, lenses, s, take?.surface, shape) { m -> ui.post { end(m) } }.also { it.open() }
            countdown(3)
        } catch (e: Exception) { end(e.toString()) }

        fun countdown(n: Int) {
            if (ended) return
            if (model == null && modelError == null) { note.text = "Getting ready…"; ui.postDelayed({ countdown(3) }, 300); return }
            note.text = if (modelError != null) "Following is off: $modelError" else ""
            if (n > 0) { count.text = "$n"; ui.postDelayed({ countdown(n - 1) }, 1000) } else { count.text = ""; roll() }
        }

        fun roll() = try {
            started = SystemClock.elapsedRealtime()
            listener = model?.let { m -> Listener(m) { seg, t, end -> heard(seg, t, end) } }
            onHeat(power.currentThermalStatus)
            take?.start(camera!!.turn)
            rolling = true
            val reading = java.io.File(filesDir, "reading.pcm").takeIf { BuildConfig.DEBUG && it.exists() }
            mic = Microphone { s, nano -> take?.feed(s, nano); if (reading == null) listener?.feed(s, nano + s.size * 1_000_000_000L / Listener.RATE) }
            if (reading != null) thread { // test builds only: a saved reading instead of the microphone, at the listener's own pace
                val all = java.nio.ByteBuffer.wrap(reading.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                while (!ended && all.hasRemaining()) {
                    if (listener!!.behind > 0.5) { Thread.sleep(20); continue }
                    listener!!.feed(ShortArray(minOf(4800, all.remaining())).also { all.get(it) }, System.nanoTime())
                    android.util.Log.i("reading", "${all.position() / 48000.0} word ${band.pos} behind ${listener!!.behind}")
                }
            }
            if (record) camera!!.startVideo()
            tick()
        } catch (e: Exception) { end(e.toString()) }

        /** On the listener's thread. */
        fun heard(seg: Int, t: String, end: Long) {
            val moved = follower.heard(seg, t)
            val p = follower.shown
            val delay = (System.nanoTime() - end) / 1e9
            ui.post {
                if (ended) return@post
                delays += delay
                if (set.words) heardAt.text = t
                follower.asked?.let { start -> follower.asked = null; if (start && !record) { recordNext = true; end(null); return@post }; if (!start && record) { end(null); return@post } }
                if (moved) { band.show(p); log("moved", p) }
            }
        }
        fun log(what: String, p: Int) { if (started > 0) moves.append(String.format(Locale.US, "%.1f %s %d\n", (SystemClock.elapsedRealtime() - started) / 1000.0, what, p)) }

        fun tick() {
            if (ended) return
            val s = (SystemClock.elapsedRealtime() - started) / 1000
            clock.text = (if (record) "● " else "Rehearsal ") + String.format(Locale.US, "%d:%02d", s / 60, s % 60)
            if (record) clock.setTextColor(0xFFFF6B6B.toInt())
            meter.progress = ((mic?.level ?: 0f) * 140).toInt()
            val bad = take?.error ?: mic?.error
            if (bad != null) { end(bad); return }
            note.text = listOfNotNull(heatNote.ifEmpty { null }, listener?.error?.let { "Following stopped. You can drag the script." },
                listener?.behind?.takeIf { it > 1.5 }?.let { String.format(Locale.US, "Following is %.1f s behind", it) }).joinToString(" · ")
            ui.postDelayed({ tick() }, 100)
        }
        fun onHeat(status: Int) {
            heat = maxOf(heat, status)
            val hot = status >= PowerManager.THERMAL_STATUS_SEVERE
            listener?.paused = hot
            heatNote = if (hot) "Phone is hot: following is off, drag the script" else ""
        }

        fun end(why: String?) {
            if (ended) return
            ended = true; film = null; saving = true
            power.removeThermalStatusListener(heatWatch); mute(false)
            val seconds = if (started > 0) (SystemClock.elapsedRealtime() - started) / 1000.0 else 0.0
            setContentView(page(label("Saving…", 22f)))
            val app = applicationContext
            thread(name = "finish") { // the last pictures and sound still have to reach the file
                var bad: String? = null
                fun step(f: () -> Unit) = try { f() } catch (e: Throwable) { bad = e.toString() }
                step { if (record) camera?.stopVideo() }
                step { mic?.stop() }
                var file: Uri? = null
                val t = take
                step { if (rolling) file = t?.finish() else t?.close() }
                step { camera?.close() }
                step { listener?.stop() }
                val problem = why ?: bad ?: t?.error
                val r = report(t, file, seconds, why, bad, app)
                if (file != null) step { lib.addClip(home.id, file.toString(), t!!.name + ".mp4", System.currentTimeMillis(), t.seconds, r, lang) }
                saving = false
                ui.post { if (!isDestroyed) { open(home); if (recordNext && problem == null) begin(home, true) else if (problem != null) tell("The take was stopped", problem + if (record) (if (file != null) "\n\nWhat was recorded is saved." else "\n\nNothing was saved.") else "") else if (file != null) toast("Saved") } }
            }
        }

        fun report(t: Take?, file: Uri?, seconds: Double, why: String?, bad: String?, app: Context): String {
            val l = listener; val d = delays.toList().sorted(); val f = { x: Double -> String.format(Locale.US, "%.2f", x) }
            val size = file?.let { u -> app.contentResolver.openFileDescriptor(u, "r")?.use { it.statSize } } ?: 0L
            return buildString {
                appendLine("Teleprompter ${packageManager.getPackageInfo(packageName, 0).versionName}")
                appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else ""}")
                appendLine(if (record) "Recording" else "Rehearsal"); appendLine("Length: ${f(seconds)} s")
                if (why != null) appendLine("Stopped by: $why"); if (bad != null) appendLine("Problem while saving: $bad")
                if (t != null) {
                    appendLine("Video: ${if (file != null) t.name + ".mp4" else "NOT SAVED"} ${t.error ?: ""}")
                    appendLine("Format: ${t.shape}")
                    appendLine("Size: ${size / 1_000_000} MB, ${f(if (t.seconds > 0) size * 8 / t.seconds / 1e6 else 0.0)} Mbit/s")
                    appendLine("Pictures: ${t.videoFrames} (${f(t.videoFrames / maxOf(t.seconds, .1))} a second), lost ${camera?.lost}, longest gap ${t.longestGapMs} ms")
                    appendLine("Sound ends ${f(t.soundEndsBy)} s after the picture")
                }
                if (l != null) {
                    appendLine("Listener: load ${f(loadSeconds)} s, work ${f(l.workSeconds / maxOf(l.heardSeconds, .1))} s per second of speech")
                    appendLine("Listener worst queue: ${f(l.worstBehind)} s, skipped ${f(l.skipped)} s ${l.error ?: ""}")
                    if (d.isNotEmpty()) appendLine("Text ready after the sound: half within ${f(d[d.size / 2])} s, 95% within ${f(d[(d.size * 95 / 100).coerceAtMost(d.size - 1)])} s")
                } else appendLine("Listener: off ${modelError ?: ""}")
                appendLine("Reached word ${follower.pos} of ${script.units.size}, touches $touches")
                appendLine("Hottest: $heat of 6, battery $battery0% to ${battery()}%")
                appendLine("Moves (seconds, word):"); append(moves)
            }
        }
        fun battery() = getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }

    private fun fileName(lang: String, n: Int) = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + "-$lang-take$n"
}
