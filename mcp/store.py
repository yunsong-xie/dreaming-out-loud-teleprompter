"""What the phone receiver and Claude's tools share: settings, scripts and recordings.

Everything private (key, paired phone, list) lives outside the repository, in ~/.local/share/teleprompter."""
import hashlib, ipaddress, json, os, secrets, shutil, socket, sqlite3, subprocess, time
from contextlib import contextmanager
from pathlib import Path

HOME = Path(os.environ.get("TELEPROMPTER_HOME") or Path.home() / ".local/share/teleprompter")
CERT, KEY = HOME / "computer.crt", HOME / "computer.key"
UNIT = "teleprompter-receiver.service"
CODE_LIFE = 600  # seconds a pairing code works


def sha(b): return hashlib.sha256(b if isinstance(b, bytes) else b.encode()).hexdigest()


def home():
    HOME.mkdir(parents=True, exist_ok=True); HOME.chmod(0o700)
    return HOME


def settings():
    """port; videos: the folder with one folder per video (see README); folders: others the phone may use; network: only devices in it are answered (None = this home network)."""
    s = {"port": 8787, "videos": None, "folders": [], "network": None}
    f = HOME / "settings.json"
    if f.exists(): s |= json.loads(f.read_text())
    return s


def save_settings(**new):
    f = home() / "settings.json"; old = json.loads(f.read_text()) if f.exists() else {}
    t = f.with_suffix(".new"); t.write_text(json.dumps(old | new, indent=1)); t.replace(f)


@contextmanager
def db():
    c = sqlite3.connect(home() / "teleprompter.db", timeout=20); c.row_factory = sqlite3.Row
    try:
        (HOME / "teleprompter.db").chmod(0o600)
        c.executescript("""
        create table if not exists phone(id integer primary key check(id=1), name text, token text, paired real, seen real, copied real);
        create table if not exists code(id integer primary key check(id=1), hash text, until real, tries int);
        create table if not exists copy(id text primary key, place int, title text, lang text, en text, zh text, changed int);
        create table if not exists clip(id text primary key, script text, place int, title text, lang text, seconds real, made int, details text);
        create table if not exists job(id text primary key, kind text, script text, data text, made real, sent real, done real, ok int, note text);
        create table if not exists video(id text primary key, clip text, name text, size int, sha text, folder text, script text, lang text,
            title text, report text, made real, part text, path text, done real);""")
        with c: yield c
    finally: c.close()


# ---------- pairing ----------
def new_code():
    code = secrets.token_urlsafe(18)
    with db() as c: c.execute("replace into code values(1,?,?,0)", (sha(code), time.time() + CODE_LIFE))
    return code


def pair(code, name):
    """Swaps a fresh code for a lasting key. The code works once; a new phone replaces the old one."""
    with db() as c:
        c.execute("begin immediate")
        r = c.execute("select * from code").fetchone()
        if not r or r["until"] < time.time() or r["tries"] >= 5: return None
        if not secrets.compare_digest(r["hash"], sha(code)):
            c.execute("update code set tries=tries+1"); return None
        token = secrets.token_urlsafe(32)
        c.execute("delete from code"); c.execute("replace into phone values(1,?,?,?,?,null)", (name[:60], sha(token), time.time(), time.time()))
        return token


def is_phone(token):
    with db() as c:
        r = c.execute("select * from phone").fetchone()
        ok = bool(r) and secrets.compare_digest(r["token"], sha(token))
        if ok: c.execute("update phone set seen=?", (time.time(),))
        return ok


def phone():
    with db() as c: return c.execute("select * from phone").fetchone()


def unpair():
    with db() as c: [c.execute(f"delete from {t}") for t in ("phone", "code", "copy", "clip", "job")]


# ---------- this computer ----------
def lan():
    """(address, network) on the connection that leads to the router."""
    j = lambda *a: json.loads(subprocess.run(["ip", "-j", "-4", *a], capture_output=True, text=True, check=True).stdout)
    for r in sorted(j("route", "show", "default"), key=lambda r: r.get("metric", 0)):
        for i in j("addr", "show", "dev", r["dev"]):
            for a in i["addr_info"]:
                if a["family"] == "inet": return a["local"], ipaddress.ip_network(f'{a["local"]}/{a["prefixlen"]}', strict=False)
    return None


def network():
    s = settings()["network"]
    if s: return ipaddress.ip_network(s)
    l = lan()
    return l[1] if l and l[1].is_private else None


def make_cert():
    if CERT.exists() and KEY.exists(): return
    home(); old = os.umask(0o077)
    try:
        subprocess.run(["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1", "-nodes", "-days", "7300",
                        "-subj", "/CN=teleprompter", "-addext", "subjectAltName=DNS:teleprompter", "-keyout", KEY, "-out", CERT], check=True, capture_output=True)
    finally: os.umask(old)


def fingerprint():
    import base64, ssl
    return base64.urlsafe_b64encode(hashlib.sha256(ssl.PEM_cert_to_DER_cert(CERT.read_text())).digest()).decode().rstrip("=")


# ---------- folders ----------
def video_folder():
    """Where your videos are. The phone and Claude see it as "Video", whatever its real name is."""
    v = settings()["videos"]
    return Path(v).resolve() if v else None


def roots():
    out = {}
    v = video_folder()
    if v and v.is_dir(): out["Video"] = v
    for f in settings()["folders"]:
        p = Path(f).resolve(); n = p.name; i = 2
        if p in out.values(): continue
        while n in out: n = f"{p.name} {i}"; i += 1
        if p.is_dir(): out[n] = p
    return out


def folder(name):
    """Turns 'Video/20261231-x' into a real folder, never outside the allowed ones."""
    parts = [p for p in str(name).split("/") if p]
    r = roots()
    if not parts or parts[0] not in r or any(p.startswith(".") or "\0" in p or "\\" in p for p in parts): raise ValueError("folder not allowed")
    root = r[parts[0]]; p = root.joinpath(*parts[1:]).resolve()
    if not p.is_relative_to(root): raise ValueError("folder not allowed")
    return p


def free_name(f, name):
    """A name that isn't taken: take.mp4, take-2.mp4, ..."""
    p = f / name; i = 2
    while p.exists() or p.is_symlink(): p = f / f"{Path(name).stem}-{i}{Path(name).suffix}"; i += 1
    return p


def place(src, f, name, move=False):
    """Puts a finished file in a folder. Never replaces a file, even if one appears at the same moment."""
    f.mkdir(parents=True, exist_ok=True)
    tmp = src
    if not move: tmp = f / f".teleprompter-{secrets.token_hex(6)}.part.mp4"; shutil.copyfile(src, tmp); shutil.copystat(src, tmp)
    try:
        while True:
            p = free_name(f, name)
            try: open(p, "xb").close()  # claims the name, or fails if it was just taken
            except FileExistsError: continue
            os.replace(tmp, p); return p
    finally:
        if not move: tmp.unlink(missing_ok=True)


# ---------- scripts on the phone ----------
# The phone owns the scripts. This computer keeps a copy to read, and a line of jobs: new script, edit, fetch a video.
# There is no job that deletes anything, and the phone wouldn't know one.
def set_copy(scripts, loose):
    with db() as c:
        c.execute("delete from copy"); c.execute("delete from clip")
        for n, s in enumerate(scripts):
            c.execute("insert or replace into copy values(?,?,?,?,?,?,?)", (str(s["id"]), n, str(s["title"]), str(s["lang"]), str(s["en"]), str(s["zh"]), int(s["changed"])))
            add_clips(c, str(s["id"]), s["videos"])
        add_clips(c, None, loose); c.execute("update phone set copied=?", (time.time(),))


def add_clips(c, script, l):
    for n, v in enumerate(l): c.execute("insert or replace into clip values(?,?,?,?,?,?,?,?)", (str(v["id"]), script, n, str(v["title"]), str(v["lang"]), float(v["seconds"]), int(v["made"]), str(v.get("details", ""))[:200_000]))


def rows(q, *a):
    with db() as c: return [dict(r) for r in c.execute(q, a)]


def row(q, *a): return next(iter(rows(q, *a)), None)


def add_job(kind, script, data):
    i = secrets.token_hex(4)
    with db() as c: c.execute("insert into job values(?,?,?,?,?,null,null,null,null)", (i, kind, script, json.dumps(data, ensure_ascii=False), time.time()))
    return i


def add_edit(script, base, new):
    """An edit that hasn't left yet takes in the newer one, so the phone never sees two edits of the same old text."""
    with db() as c:
        c.execute("begin immediate")
        r = c.execute("select * from job where kind='edit' and script=? and done is null", (script,)).fetchone()
        if r and r["sent"]: return None
        if r: c.execute("update job set data=? where id=?", (json.dumps(json.loads(r["data"]) | new, ensure_ascii=False), r["id"])); return r["id"]
        i = secrets.token_hex(4); c.execute("insert into job values(?,'edit',?,?,?,null,null,null,null)", (i, script, json.dumps({"base": base} | new, ensure_ascii=False), time.time()))
        return i


def take_jobs(busy=()):
    """What the phone should do now. It gets a job again and again until it says it is done, except those it says it is busy with."""
    with db() as c:
        c.execute("begin immediate"); l = [dict(r) for r in c.execute("select * from job where done is null order by made limit 50") if r["id"] not in busy]
        c.executemany("update job set sent=? where id=? and sent is null", [(time.time(), j["id"]) for j in l])
    return [{"id": j["id"], "kind": j["kind"], "script": j["script"]} | json.loads(j["data"]) for j in l]


def end_job(i, ok, note):
    with db() as c: c.execute("update job set done=?, ok=?, note=? where id=? and done is null", (time.time(), int(ok), note[:500], i))


# ---------- recordings on this computer ----------
def videos(done=True):
    with db() as c: return [dict(r) for r in c.execute(f"select * from video where done is {'not ' if done else ''}null order by made desc")]


def video(i):
    with db() as c: r = c.execute("select * from video where id=?", (i,)).fetchone(); return dict(r) if r else None


def computer(): return socket.gethostname().split(".")[0]
