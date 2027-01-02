"""Run: uv run python test.py"""
import asyncio, hashlib, http.client, json, os, pathlib, socket, ssl, subprocess, sys, tempfile, threading, time, unittest
T = pathlib.Path(tempfile.mkdtemp()); os.environ["TELEPROMPTER_HOME"] = str(T / "home")
import store
V = T / "my-videos"; V.mkdir(parents=True); (V / "one").mkdir(); (T / "secret").mkdir(); (V / "link").symlink_to(T / "secret"); (V / ".hidden").mkdir()
store.save_settings(videos=str(V))
import receiver


class Phone:
    def __init__(s, port, key=None): s.port, s.key = port, key
    def ask(s, m, path, body=None, raw=None, key=..., cut=None):
        c = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT); c.check_hostname = False; c.load_verify_locations(store.CERT)
        h = http.client.HTTPSConnection("127.0.0.1", s.port, context=c, timeout=20); k = s.key if key is ... else key
        d = raw if raw is not None else json.dumps(body).encode() if body is not None else None
        hd = {"Authorization": f"Bearer {k}"} if k else {}
        if cut is not None: hd["Content-Length"] = str(len(d)); h.request(m, path, d[:cut], hd); time.sleep(.5); h.sock.close(); h.close(); return None
        h.request(m, path, d, hd); r = h.getresponse(); x = r.status, json.loads(r.read()); h.close(); return x
    def send(s, data, name="a-take1.mp4", folder="Video/one", step=70_000, **more):
        st, r = s.ask("POST", "/videos", {"name": name, "size": len(data), "sha256": hashlib.sha256(data).hexdigest(), "folder": folder, **more})
        if st != 200 or r["done"]: return st, r
        at = r["offset"]
        while at < len(data): st, x = s.ask("PUT", f"/videos/{r['id']}?offset={at}", raw=data[at:at + step]); assert st == 200, x; at = x["offset"]
        st, x = s.ask("POST", f"/finish/{r['id']}", {}); return st, {**r, **x}


class All(unittest.TestCase):
    def setUp(s):
        receiver.wrong.clear(); s.srv = receiver.make("127.0.0.1", 0); threading.Thread(target=s.srv.serve_forever, daemon=True).start()
        s.p = Phone(s.srv.server_address[1]); s.p.key = s.p.ask("POST", "/pair", {"code": store.new_code(), "phone": "Test"})[1]["key"]
    def tearDown(s): s.srv.shutdown(); s.srv.server_close()

    def test_pairing(s):
        code = store.new_code(); st, r = s.p.ask("POST", "/pair", {"code": code, "phone": "New"}, key=None); s.assertEqual(st, 200)
        s.assertEqual(s.p.ask("POST", "/pair", {"code": code}, key=None)[0], 403)           # a code works once
        s.assertEqual(s.p.ask("GET", "/hello")[0], 401); s.assertEqual(s.p.ask("GET", "/hello", key=r["key"])[0], 200)  # the new phone replaced the old one
        code = store.new_code()
        for _ in range(5): s.assertEqual(s.p.ask("POST", "/pair", {"code": "x"}, key=None)[0], 403)
        s.assertEqual(s.p.ask("POST", "/pair", {"code": code}, key=None)[0], 403)           # five wrong guesses end it
        code = store.new_code()
        with store.db() as c: c.execute("update code set until=?", (time.time() - 1,))
        s.assertEqual(s.p.ask("POST", "/pair", {"code": code}, key=None)[0], 403)           # too old
        raw = (store.HOME / "teleprompter.db").read_bytes(); s.assertNotIn(r["key"].encode(), raw)  # only a fingerprint of the key is kept
        s.assertEqual(store.HOME.stat().st_mode & 0o777, 0o700); s.assertEqual(store.KEY.stat().st_mode & 0o777, 0o600)

    def test_strangers(s):
        for m, u in (("GET", "/hello"), ("GET", "/folders"), ("GET", "/jobs"), ("POST", "/scripts"), ("POST", "/videos"), ("POST", "/folders"), ("PUT", "/videos/x?offset=0"), ("POST", "/finish/x")):
            s.assertEqual(s.p.ask(m, u, {}, key="wrong")[0], 401, u)
        for _ in range(15): s.p.ask("GET", "/hello", key=None)
        s.assertEqual(s.p.ask("GET", "/hello", key=None)[0], 429)

    def test_only_this_network(s):
        store.save_settings(network="192.168.7.0/24"); s.srv.net = (0, None)
        for ip, ok in (("192.168.7.20", True), ("192.168.8.20", False), ("10.0.0.5", False), ("8.8.8.8", False)): s.assertEqual(s.srv.allowed(ip), ok, ip)
        store.save_settings(network=None)

    def test_old_tls_and_plain_refused(s):
        c = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT); c.check_hostname = False; c.verify_mode = ssl.CERT_NONE; c.maximum_version = ssl.TLSVersion.TLSv1_2
        with s.assertRaises((ssl.SSLError, ConnectionError)): c.wrap_socket(socket.create_connection(("127.0.0.1", s.p.port)))
        k = socket.create_connection(("127.0.0.1", s.p.port)); k.settimeout(5); k.sendall(b"GET /hello HTTP/1.1\r\n\r\n")
        try: s.assertNotIn(b"200", k.recv(200))
        except ConnectionError: pass

    def test_log_shows_odd_characters(s):
        with s.assertLogs("receiver", "INFO") as l:
            c = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT); c.check_hostname = False; c.minimum_version = ssl.TLSVersion.TLSv1_3; c.load_verify_locations(store.CERT)
            with c.wrap_socket(socket.create_connection(("127.0.0.1", s.p.port))) as k: k.sendall(b"GET /\x1b[2Jx\ry HTTP/1.1\r\n\r\n"); k.recv(500)
            s.p.ask("POST", "/pair", {"code": store.new_code(), "phone": "New\nsaved /fake"}, key=None)
        t = "".join(r.getMessage() for r in l.records); s.assertIn("\\x1b[2Jx\\x0dy", t); s.assertIn("New\\x0asaved", t)
        for bad in "\x1b\r\n": s.assertNotIn(bad, t)

    def test_silent_strangers_dont_block(s):
        k = [socket.create_connection(("127.0.0.1", s.p.port)) for _ in range(12)]; t = time.time()
        s.assertEqual(s.p.ask("GET", "/hello")[0], 200); s.assertLess(time.time() - t, 2); [x.close() for x in k]

    def test_folders(s):
        s.assertEqual(s.p.ask("GET", "/folders")[1]["folders"], ["Video"]); got = s.p.ask("GET", "/folders?in=Video")[1]["folders"]
        s.assertIn("Video/one", got); s.assertNotIn("Video/link", got); s.assertNotIn("Video/.hidden", got)
        for bad in ("", "..", "Video/..", "Video/../secret", "Video/link", "/etc", "Video/.hidden", "Nope", "Video/one/../../.."):
            if bad: s.assertEqual(s.p.ask("GET", "/folders?in=" + bad)[0], 403, bad)
            s.assertEqual(s.p.send(b"x" * 10, folder=bad)[0], 403, bad)
        s.assertEqual(s.p.ask("POST", "/folders", {"in": "Video", "name": "新 folder-2"})[1]["folder"], "Video/新 folder-2"); s.assertTrue((V / "新 folder-2").is_dir())
        for bad in ("../x", "a/b", ".x", "", "a\0b"): s.assertEqual(s.p.ask("POST", "/folders", {"in": "Video", "name": bad})[0], 400, bad)
        for bad in ("../a.mp4", "a.sh", ".a.mp4", "a/b.mp4", "a.mp4\n"): s.assertEqual(s.p.send(b"x", name=bad)[0], 400, bad)

    def test_sending(s):
        d = os.urandom(300_000); st, r = s.p.send(d, script="My script", lang="en", title="Video 1", report="Length: 3 s"); s.assertEqual(st, 200)
        f = pathlib.Path(r["path"]); s.assertEqual(f.read_bytes(), d); s.assertEqual(f.name, "a-take1.mp4")
        s.assertTrue(s.p.send(d)[1]["done"]); s.assertEqual(len(list((V / "one").glob("a-take*"))), 1)    # the same video twice: one copy
        e = os.urandom(1000); r2 = s.p.send(e)[1]; s.assertEqual(pathlib.Path(r2["path"]).name, "a-take1-2.mp4"); s.assertEqual(f.read_bytes(), d)  # never replaced
        s.assertFalse([x for x in (V / "one").iterdir() if x.name.startswith(".")])
        f.unlink(); s.assertFalse(s.p.ask("POST", "/videos", {"name": "a-take1.mp4", "size": len(d), "sha256": hashlib.sha256(d).hexdigest(), "folder": "Video/one"})[1]["done"])  # gone here: send again

    def test_wifi_drops(s):
        d = os.urandom(3_000_000); b = {"name": "drop.mp4", "size": len(d), "sha256": hashlib.sha256(d).hexdigest(), "folder": "Video"}
        i = s.p.ask("POST", "/videos", b)[1]["id"]; s.p.ask("PUT", f"/videos/{i}?offset=0", raw=d, cut=1_500_000); time.sleep(.5)
        r = s.p.ask("POST", "/videos", b)[1]; s.assertEqual(r["id"], i); s.assertTrue(0 < r["offset"] < len(d), r); s.assertFalse((V / "drop.mp4").exists())
        s.assertEqual(s.p.ask("PUT", f"/videos/{i}?offset=5", raw=b"x")[0], 409); s.assertEqual(s.p.ask("POST", f"/finish/{i}", {})[0], 409)
        s.assertEqual(s.p.send(d, name="drop.mp4", folder="Video", step=1 << 20)[1]["offset"], r["offset"]); s.assertEqual((V / "drop.mp4").read_bytes(), d)

    def test_damaged(s):
        d = b"a" * 1000; i = s.p.ask("POST", "/videos", {"name": "bad.mp4", "size": 1000, "sha256": hashlib.sha256(d).hexdigest(), "folder": "Video"})[1]["id"]
        s.p.ask("PUT", f"/videos/{i}?offset=0", raw=b"b" * 1000); s.assertEqual(s.p.ask("POST", f"/finish/{i}", {})[0], 422); s.assertFalse((V / "bad.mp4").exists())
        s.assertEqual(s.p.ask("PUT", f"/videos/{i}?offset=0", raw=b"a" * 1001)[0], 413)

    def test_claude(s):
        """The real tools, over the same pipe Claude Code uses, with a pretend phone doing the jobs."""
        from mcp import ClientSession, StdioServerParameters
        from mcp.client.stdio import stdio_client
        film = os.urandom(200_000)
        lib = [{"id": "1", "title": "Old", "lang": "en", "en": "Hi all.", "zh": "", "changed": 5000, "videos": [{"id": "take1.mp4", "title": "Video 1", "lang": "en", "seconds": 9.5, "made": 6000, "details": "Length: 9 s"}]}]
        copy = lambda: s.assertEqual(s.p.ask("POST", "/scripts", {"scripts": lib, "loose": []})[0], 200)
        copy(); stop = threading.Event(); refuse = []
        def work():
            while not stop.is_set():
                for j in s.p.ask("GET", "/jobs?wait=1")[1]["jobs"]:
                    ok, note = True, ""
                    if j["kind"] == "new": lib.insert(0, {"id": "2", "lang": "en", "changed": 7000, "videos": []} | {k: j[k] for k in ("title", "en", "zh")})
                    if j["kind"] == "edit":
                        t = next(x for x in lib if x["id"] == j["script"])
                        if t["changed"] != j["base"] or refuse: ok, note = False, "changed on the phone"
                        else: t.update({k: j[k] for k in ("title", "en", "zh") if k in j}); t["changed"] += 1000
                    if j["kind"] == "fetch": s.assertEqual(s.p.send(film, name=j["script"], folder=j["folder"], clip=j["script"])[0], 200)
                    copy(); s.assertEqual(s.p.ask("POST", "/jobs/" + j["id"], {"ok": ok, "note": note})[0], 200)
        boot = f"import sys; sys.path.insert(0, {str(pathlib.Path(__file__).parent)!r}); import server; server.mcp.run()"
        async def go():
            async with stdio_client(StdioServerParameters(command=sys.executable, args=["-c", boot], env={**os.environ})) as (r, w), ClientSession(r, w) as c:
                await c.initialize(); names = {t.name for t in (await c.list_tools()).tools}
                s.assertEqual(names, {"status", "list_scripts", "read_script", "create_script", "edit_script", "list_videos", "get_report", "get_video"})
                async def call(n, **a): x = await c.call_tool(n, a); return x.is_error, x.content[0].text if x.content else ""
                async def good(n, **a): e, t = await call(n, **a); s.assertFalse(e, t); return json.loads(t)
                async def bad(n, **a): e, t = await call(n, **a); s.assertTrue(e, t); return t
                # the app is closed: two edits become one and wait
                store.rows("select 1"); 
                with store.db() as d: d.execute("update phone set seen=0")
                s.assertIn("waiting", (await good("edit_script", script_id="1", english="Hi everyone."))["state"]); await good("edit_script", script_id="1", title="Newer")
                s.assertEqual(len(store.rows("select * from job")), 1)
                t = threading.Thread(target=work); t.start(); time.sleep(2)
                r1 = await good("read_script", script_id="1"); s.assertEqual((r1["title"], r1["english"]), ("Newer", "Hi everyone.")); s.assertEqual(r1["videos"][0]["on_this_computer"], [])
                s.assertEqual((await good("create_script", title="Fresh", chinese="你好"))["state"], "done"); s.assertEqual([x["title"] for x in (await good("list_scripts"))["scripts"]], ["Fresh", "Newer"])
                s.assertEqual([x["title"] for x in (await good("list_scripts", search="你好"))["scripts"]], ["Fresh"])
                await bad("create_script", title="Empty"); await bad("edit_script", script_id="1", english="  "); await bad("edit_script", script_id="1", title=""); await bad("edit_script", script_id="9", title="x"); await bad("read_script", script_id="9")
                refuse.append(1); s.assertIn("changed on the phone", await bad("edit_script", script_id="1", english="Lost?")); refuse.clear()
                s.assertIn("Length: 9 s", (await good("get_report", video_id="take1.mp4"))["report"])
                for f in ("../..", "link", "none", ".hidden", "one/input"): await bad("get_video", video_id="take1.mp4", video_folder=f)
                s.assertEqual((await good("get_video", video_id="take1.mp4", video_folder="one"))["state"], "done"); s.assertEqual((V / "one/input/take1.mp4").read_bytes(), film)
                (V / "two").mkdir(exist_ok=True); await good("get_video", video_id="take1.mp4", video_folder="two"); s.assertEqual((V / "two/input/take1.mp4").read_bytes(), film)
                s.assertEqual((await good("list_videos"))["videos"][0]["on_this_computer"], [str((V / "one/input/take1.mp4").resolve())])
                s.assertTrue((await good("status"))["phone"]["connected_now"]); stop.set(); t.join()
        try: asyncio.run(go())
        finally: stop.set()


if __name__ == "__main__": unittest.main(verbosity=1)
