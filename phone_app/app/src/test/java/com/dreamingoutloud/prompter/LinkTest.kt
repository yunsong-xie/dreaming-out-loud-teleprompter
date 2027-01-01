package com.dreamingoutloud.prompter
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors
import kotlin.random.Random

/** The phone's side against the real receiver. RECEIVER = the mcp folder; without it this is skipped. */
class LinkTest {
    private val mcp = System.getenv("RECEIVER")
    private val home = kotlin.io.path.createTempDirectory("tp").toFile(); private val video = File(home, "Video").apply { mkdir() }
    private fun builder(vararg a: String) = ProcessBuilder("$mcp/.venv/bin/python", *a).directory(File(mcp!!)).apply { environment()["TELEPROMPTER_HOME"] = File(home, "state").path; redirectError(File(home, "log")) }
    private fun py(code: String) = builder("-c", "import store, json; $code").start().run { inputStream.reader().readText().trim().also { assertEquals(File(home, "log").readText(), 0, waitFor()) } }
    private fun until(what: String, f: () -> Boolean) { val end = System.nanoTime() + 25_000_000_000; while (!f()) { assertTrue("$what\n${File(home, "log").readText()}", System.nanoTime() < end); Thread.sleep(50) } }

    @Test fun phoneAndComputer() {
        assumeTrue(mcp != null)
        val port = java.net.ServerSocket(0).use { it.localPort }
        File(home, "state").mkdir(); File(home, "state/settings.json").writeText("""{"port": $port, "videos": "$video", "network": "127.0.0.0/8"}"""); File(video, "20261231-a").mkdir()
        var server = builder("receiver.py").start()
        try {
            until("started") { try { java.net.Socket("127.0.0.1", port).close(); true } catch (_: Exception) { false } }
            val code = { py("print(f'teleprompter://pair?h=127.0.0.9,127.0.0.1&p=$port&f={store.fingerprint()}&c={store.new_code()}&n=x')") }
            val take = File(home, "take.mp4").apply { writeBytes(Random(1).nextBytes(20_000_000)) }; var broken = 0
            val prefs = java.util.concurrent.ConcurrentHashMap<String, String>(); val ui = Executors.newSingleThreadExecutor()
            val lib = Library(File(home, "scripts.json")); val t = lib.add("Old", "Hi all.", "", "en", 5); val v = lib.addClip(t.id, "u", "take1.mp4", 6, 9.5, "Length: 9 s", "en")
            val link = Link(lib, { prefs[it] }, { k, x -> if (x == null) prefs.remove(k) else prefs[k] = x }, { f -> ui.execute(f) }) { broken++; take.inputStream() }
            link.show(); assertEquals(Link.State.OFF, link.state)
            try { link.pair(code().replace(Regex("f=...."), "f=AAAA"), "p"); fail() } catch (_: java.io.IOException) {} // somebody else's computer
            try { link.pair("https://example.com", "p"); fail() } catch (_: IllegalArgumentException) {}
            link.pair(code(), "My phone"); assertEquals(Link.State.OFF, link.state) // off until switched on
            link.on = true; until("connected") { link.state == Link.State.ON }
            until("copied") { py("print(len(store.rows('select * from clip')))") == "1" }
            // Claude: new, edit, an edit of an old text, a job this app doesn't know
            py("store.add_job('new', None, dict(title='Fresh', en='', zh='\\u4f60\\u597d'))"); until("new") { lib.scripts.size == 2 && lib.scripts[0].zh == "你好" && lib.scripts[0].lang == "zh" }
            py("store.add_edit('${t.id}', 5, dict(en='Hi everyone.'))"); until("edit") { t.en == "Hi everyone." && t.title == "Old" }; assertEquals("Hi all.", t.before!!.en)
            until("computer has it") { py("print(store.row('select en from copy where id=?', '${t.id}')['en'])") == "Hi everyone." }
            py("store.add_edit('${t.id}', 5, dict(en='Too late')) or 1/0"); py("store.add_job('delete', '${t.id}', {})"); until("refused") { py("print(len(store.rows('select * from job where ok=0')))") == "2" }
            assertEquals("Hi everyone.", t.en); assertEquals(2, lib.scripts.size)
            link.hold = { "editing" }; py("store.add_edit('${t.id}', ${t.changed}, dict(en='No')) or 1/0"); until("held") { py("print(len(store.rows('select * from job where ok=0')))") == "3" }; link.hold = { null }
            // the phone's own change arrives by itself
            ui.submit { lib.edit(t, "Old", "My words", 99_000) }; until("own change") { py("print(store.row('select en from copy where id=?', '${t.id}')['en'])") == "My words" }
            // fetch, with the receiver gone in the middle
            link.busy = true; py("store.add_job('fetch', 'take1.mp4', dict(folder='Video/20261231-a/input'))"); Thread.sleep(1500); assertEquals("", v.sent); link.busy = false
            until("under way") { link.about(v)?.startsWith("Sending") == true }; server.destroyForcibly().waitFor(); Thread.sleep(300); server = builder("receiver.py").start()
            until("fetched") { v.sent.isNotEmpty() }
            val f = File(video, "20261231-a/input/take1.mp4"); assertEquals(f.canonicalPath, File(v.sent).canonicalPath); assertArrayEquals(take.readBytes(), f.readBytes()); until("mark") { link.about(v) == "On your computer" }
            until("job done") { py("print(len(store.rows('select * from job where done is null')))") == "0" }; assertEquals(1, f.parentFile!!.listFiles()!!.size)
            // Send from the phone into a new folder
            assertEquals(listOf("Video"), link.folders("")); val d = link.newFolder("Video", "20261231-b"); assertEquals(listOf("Video/20261231-b", "Video/20261231-a"), link.folders("Video"))
            v.sent = ""; link.send(v, d); until("sent") { v.sent.isNotEmpty() }; assertTrue(File(video, "20261231-b/input/take1.mp4").exists()); assertEquals("", v.want)
            link.hide(); assertEquals(Link.State.OFF, link.state); link.show(); until("back") { link.state == Link.State.ON }
            py("store.unpair()"); link.hide(); link.show(); until("unknown") { link.problem?.contains("doesn't know") == true }
            link.forget(); assertNull(link.paired); assertEquals(2, lib.scripts.size); ui.shutdown()
        } finally { File(home, "log").copyTo(File("/tmp/rx.log"), true); server.destroyForcibly(); home.deleteRecursively() }
    }

    @Test fun readsTheCodeInBothColors() {
        val text = "teleprompter://pair?h=192.168.1.20,pc.local&p=8787&f=abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG&c=abcdefghijklmnopqrstuvwx&n=pc"
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 500, 500)
        for (dark in listOf(false, true)) {
            val g = ByteArray(1300 * 720) { i -> val x = i % 1300 - 300; val y = i / 1300 - 100; val on = x in 0 until 500 && y in 0 until 500 && m.get(x, y); (if (on != dark) 20 else 220).toByte() }
            assertEquals(text, Scanner.read(g, 1300, 1280, 720))
        }
    }
}
