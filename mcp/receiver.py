"""Takes recordings from the one paired phone, over the home network only. Plain Python, no extra packages.

Every answer needs the phone's key, except pairing, which needs a fresh code from this computer's screen.
It can list and create folders inside the allowed ones and add new videos. It can't read, change or delete a file.
The phone also brings a copy of its scripts here and asks for Claude's jobs; this computer never calls the phone."""
import hashlib, ipaddress, json, logging, re, shutil, socket, ssl, threading, time, secrets
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit
import store

log = logging.getLogger("receiver")
JSON_MAX, COPY_MAX, CHUNK_MAX, KEEP_FREE, FILE_MAX = 512 * 1024, 32 << 20, 64 << 20, 5 << 30, 100 << 30
BUSY = threading.BoundedSemaphore(16)
locks, locks_guard = {}, threading.Lock()
wrong = {}  # address -> times of wrong keys or codes


class Refuse(Exception):
    def __init__(self, code, why, **more): self.code, self.body = code, {"error": why} | more


def plain(t):
    """Text from a device, safe for the log: escape codes and line breaks can't pretend to be something else."""
    return re.sub(r"[\x00-\x1f\x7f-\x9f\u2028\u2029]", lambda m: f"\\x{ord(m[0]):02x}", str(t))


def lock(i):
    with locks_guard: return locks.setdefault(i, threading.Lock())


class Server(ThreadingHTTPServer):
    daemon_threads = True; allow_reuse_address = True; request_queue_size = 32
    def __init__(self, addr, tls): self.tls = tls; self.net = (0, None); super().__init__(addr, Handler)

    def allowed(self, ip):
        a = ipaddress.ip_address(ip)
        if a.is_loopback: return True
        if time.time() - self.net[0] > 30: self.net = (time.time(), store.network())
        return self.net[1] is not None and a in self.net[1]

    def verify_request(self, req, addr):
        ok = self.allowed(addr[0])
        if not ok: log.warning("refused %s: not on the home network", addr[0])
        return ok

    def process_request(self, req, addr):
        if not BUSY.acquire(blocking=False): self.shutdown_request(req); return
        try: super().process_request(req, addr)
        except Exception: BUSY.release(); raise

    def process_request_thread(self, req, addr):
        try: super().process_request_thread(req, addr)
        finally: BUSY.release()

    def finish_request(self, req, addr):
        req.settimeout(10)  # the secure greeting happens here, so a silent stranger only holds its own thread
        with self.tls.wrap_socket(req, server_side=True) as s: s.settimeout(60); self.RequestHandlerClass(s, addr, self)

    def handle_error(self, req, addr):
        import sys; log.info("%s: %s", addr[0], type(sys.exc_info()[1]).__name__)


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"; server_version = "teleprompter"; sys_version = ""
    def log_message(self, f, *a): log.info("%s %s", self.client_address[0], plain(f % a).split("?")[0])

    # ---------- plumbing ----------
    def answer(self, code, body):
        b = json.dumps(body, ensure_ascii=False).encode()
        self.send_response(code); self.send_header("Content-Type", "application/json"); self.send_header("Content-Length", str(len(b)))
        if code >= 400: self.close_connection = True; self.send_header("Connection", "close")
        self.end_headers(); self.wfile.write(b)
        if code >= 400 and 0 < self.unread <= 1 << 20: self.rfile.read(self.unread)  # or the phone might miss the answer

    def length(self, most):
        v = self.headers.get("Content-Length") or "0"
        if self.headers.get("Transfer-Encoding") or not v.isdigit(): raise Refuse(411, "length needed")
        if int(v) > most: raise Refuse(413, "too big")
        return int(v)

    def read(self, n): b = self.rfile.read(n); self.unread -= len(b); return b

    def body(self, most=JSON_MAX):
        try: b = json.loads(self.read(self.length(most)) or b"{}")
        except ValueError: raise Refuse(400, "not JSON")
        if not isinstance(b, dict): raise Refuse(400, "not JSON")
        return b

    def strikes(self):
        ip = self.client_address[0]; now = time.time()
        wrong[ip] = [t for t in wrong.get(ip, []) if now - t < 600]
        return wrong[ip]

    def go(self):
        v = self.headers.get("Content-Length") or ""; self.unread = int(v) if v.isdigit() else 0
        try:
            if len(self.strikes()) >= 20: raise Refuse(429, "too many wrong tries, wait ten minutes")
            u = urlsplit(self.path); q = {k: v[0] for k, v in parse_qs(u.query).items()}
            key = (self.command, "/" + u.path.strip("/").split("/")[0]); rest = u.path.strip("/").split("/")[1:]
            if key == ("POST", "/pair") and not rest: return self.answer(200, self.do_pair())
            h = self.headers.get("Authorization") or ""
            if not h.startswith("Bearer ") or not store.is_phone(h[7:]):
                self.strikes().append(time.time()); raise Refuse(401, "not the paired phone")
            f = ROUTES.get(key)
            if not f: raise Refuse(404, "no such thing")
            self.answer(200, f(self, q, *rest))
        except Refuse as e: self.answer(e.code, e.body)
        except TypeError: log.exception("bad request"); self.answer(400, {"error": "bad request"})
        except (ConnectionError, TimeoutError, ssl.SSLError): self.close_connection = True
        except Exception: log.exception("failed"); self.answer(500, {"error": "the computer had a problem"})
    do_GET = do_POST = do_PUT = go

    # ---------- what the phone can ask ----------
    def do_pair(self):
        b = self.body(); t = store.pair(str(b.get("code", "")), str(b.get("phone") or "phone"))
        if not t: self.strikes().append(time.time()); raise Refuse(403, "this code is used up or too old, make a new one")
        log.info("paired with %s", plain(b.get("phone"))); return {"key": t, "computer": store.computer()}

    def hello(self, q): return {"computer": store.computer(), "waiting": len(store.rows("select id from job where done is null"))}

    def where(self, name):
        try: return store.folder(name)
        except ValueError as e: raise Refuse(403, str(e))

    def folders(self, q):
        at = q.get("in", "")
        if not at: return {"folders": list(store.roots())}
        p = self.where(at)
        if not p.is_dir(): raise Refuse(404, "that folder is gone")
        return {"folders": sorted((f"{at.strip('/')}/{d.name}" for d in p.iterdir() if d.is_dir() and not d.is_symlink() and not d.name.startswith(".")), reverse=True)}

    def new_folder(self, q):
        b = self.body(); name = str(b.get("name", "")).strip()
        if not re.fullmatch(r"[\w][\w .()\-]{0,99}", name): raise Refuse(400, "use letters, numbers, spaces, - and _ in the name")
        p = self.where(f"{b.get('in', '')}/{name}"); parent = self.where(b.get("in", ""))
        if not parent.is_dir(): raise Refuse(404, "that folder is gone")
        p.mkdir(exist_ok=True); return {"folder": f"{str(b['in']).strip('/')}/{name}"}

    def scripts(self, q):
        """The phone's scripts as they are now."""
        b = self.body(COPY_MAX)
        try: store.set_copy(b["scripts"][:5000], b["loose"][:5000])
        except (KeyError, ValueError, TypeError, AttributeError): raise Refuse(400, "bad list")
        return {}

    def jobs(self, q):
        """Waits up to 25 seconds for something to do, so that Claude's changes arrive at once."""
        end = time.time() + min(float(q["wait"]) if q.get("wait", "").isdigit() else 0, 25)
        busy = q.get("busy", "").split(",")
        while True:
            l = store.take_jobs(busy) if any(j["id"] not in busy for j in store.rows("select id from job where done is null")) else []
            if l or time.time() >= end: return {"jobs": l}
            time.sleep(.5)

    def job(self, q, i):
        b = self.body(); store.end_job(i, b.get("ok") is True, str(b.get("note") or "")); return {}

    def start(self, q):
        """Says where to go on: a new video, one that stopped halfway, or one that is already here."""
        b = self.body(); name, size, sha = str(b.get("name", "")), b.get("size"), str(b.get("sha256", "")).lower()
        if not re.fullmatch(r"[\w][\w .()\-]{0,150}\.mp4", name): raise Refuse(400, "bad file name")
        if type(size) is not int or not 0 < size <= FILE_MAX or not re.fullmatch("[0-9a-f]{64}", sha): raise Refuse(400, "bad size or checksum")
        f = self.where(b.get("folder", ""))
        if f.name == "input" and f.parent.is_dir(): f.mkdir(exist_ok=True)
        if not f.is_dir(): raise Refuse(404, "that folder is gone, pick another one")
        with lock("start"):
            for v in store.videos():
                if v["sha"] == sha and v["size"] == size and store.Path(v["path"]).is_file() and store.Path(v["path"]).stat().st_size == size:
                    p = v["path"] if store.Path(v["path"]).parent == f else str(store.place(v["path"], f, name))
                    return {"id": v["id"], "offset": size, "done": True, "path": p}
            for v in store.videos(False):
                if v["sha"] == sha and v["size"] == size and store.Path(v["part"]).parent == f:
                    p = store.Path(v["part"]); return {"id": v["id"], "offset": p.stat().st_size if p.exists() else 0, "done": False}
            if shutil.disk_usage(f).free < size + KEEP_FREE: raise Refuse(507, "the computer's disk is too full")
            i = secrets.token_hex(6); part = f / f".teleprompter-{i}.part.mp4"; part.touch(mode=0o644, exist_ok=False)
            t = lambda k, n: str(b.get(k) or "")[:n]
            with store.db() as c: c.execute("insert into video values(?,?,?,?,?,?,?,?,?,?,?,?,null,null)",
                (i, t("clip", 200), name, size, sha, str(b["folder"]), t("script", 300), t("lang", 5), t("title", 300), t("report", 200_000), time.time(), str(part)))
        return {"id": i, "offset": 0, "done": False}

    def unfinished(self, i):
        v = store.video(i)
        if not v: raise Refuse(404, "unknown video")
        return v

    def chunk(self, q, i):
        n = self.length(CHUNK_MAX); v = self.unfinished(i)
        with lock(i):
            p = store.Path(v["part"])
            if store.video(i)["done"]: raise Refuse(409, "already complete", offset=v["size"])
            p.touch(mode=0o644); at = p.stat().st_size
            if q.get("offset") != str(at): raise Refuse(409, "go on from here", offset=at)
            if at + n > v["size"]: raise Refuse(413, "longer than announced")
            with open(p, "ab") as f:
                while n:
                    b = self.read(min(n, 1 << 17))
                    if not b: break  # the Wi-Fi dropped: keep what came
                    f.write(b); n -= len(b)
            return {"offset": p.stat().st_size}

    def finish_video(self, q, i):
        """Only now, with every byte checked, does the video get its real name."""
        self.body(); v = self.unfinished(i)
        with lock(i):
            v = store.video(i)
            if v["done"]: return {"done": True, "path": v["path"]}
            p = store.Path(v["part"]); size = p.stat().st_size if p.exists() else 0
            if size != v["size"]: raise Refuse(409, "not complete yet", offset=size)
            with open(p, "rb") as f: same = hashlib.file_digest(f, "sha256").hexdigest() == v["sha"]
            if not same: p.write_bytes(b""); raise Refuse(422, "the copy was damaged, send it again", offset=0)
            to = store.place(p, p.parent, v["name"], move=True)
            with store.db() as c: c.execute("update video set path=?, done=? where id=?", (str(to), time.time(), i))
            log.info("saved %s", to); return {"done": True, "path": str(to)}


ROUTES = {("GET", "/hello"): Handler.hello, ("GET", "/folders"): Handler.folders, ("POST", "/folders"): Handler.new_folder,
          ("POST", "/scripts"): Handler.scripts, ("GET", "/jobs"): Handler.jobs, ("POST", "/jobs"): Handler.job,
          ("POST", "/videos"): Handler.start, ("PUT", "/videos"): Handler.chunk, ("POST", "/finish"): Handler.finish_video}


def make(addr="0.0.0.0", port=None):
    store.make_cert()
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); tls.minimum_version = ssl.TLSVersion.TLSv1_3; tls.load_cert_chain(store.CERT, store.KEY)
    return Server((addr, store.settings()["port"] if port is None else port), tls)


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(message)s")
    s = make(); log.info("listening on port %s for %s", s.server_address[1], store.network())
    s.serve_forever()
