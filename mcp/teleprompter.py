"""The teleprompter's switch on this computer.

  on                 start the receiver, now and at every login
  off                stop it
  pair               show a QR code for the phone app (works once, for ten minutes)
  unpair             forget the phone
  videos <folder>    set the folder that holds one folder per video (do this first)
  allow <folder>     let the phone also save in this folder
  status             what is on, and who is paired"""
import shutil, subprocess, sys, time
from pathlib import Path
from urllib.parse import urlencode
import store

HERE = Path(__file__).resolve().parent
UNIT = Path.home() / ".config/systemd/user" / store.UNIT


def ctl(*a, check=True): return subprocess.run(["systemctl", "--user", *a], check=check, capture_output=True, text=True).stdout.strip()


def on():
    store.make_cert(); UNIT.parent.mkdir(parents=True, exist_ok=True)
    UNIT.write_text(f"""[Unit]
Description=Teleprompter: takes recordings from the paired phone

[Service]
ExecStart="{HERE}/.venv/bin/python" "{HERE}/receiver.py"
Restart=on-failure
RestartSec=5
NoNewPrivileges=yes
RestrictAddressFamilies=AF_INET AF_UNIX AF_NETLINK
LockPersonality=yes
RestrictSUIDSGID=yes
MemoryMax=512M
TasksMax=64

[Install]
WantedBy=default.target
""")
    ctl("daemon-reload"); ctl("enable", store.UNIT); ctl("restart", store.UNIT); time.sleep(1.5); status()


def off(): ctl("disable", "--now", store.UNIT, check=False); print("The receiver is off.")


def pair():
    import segno
    if ctl("is-active", store.UNIT, check=False) != "active": sys.exit("The receiver is off. Turn it on first.")
    l = store.lan()
    if not l: sys.exit("This computer isn't on a network.")
    url = "teleprompter://pair?" + urlencode({"h": f"{l[0]},{store.computer()}.local", "p": store.settings()["port"], "f": store.fingerprint(), "c": store.new_code(), "n": store.computer()})
    segno.make(url, error="l").terminal(compact=True); print("Scan this in the phone app: Settings, MCP, Scan. It works once, for ten minutes.\nAnyone who photographs it in that time could pair, so don't show it on video.")


def unpair(): store.unpair(); print("The phone is forgotten. It can't send anything until you pair again.")


def fit(f):
    p = Path(f).expanduser().resolve()
    if not p.is_dir(): sys.exit(f"{p} is not a folder.")
    if p == Path(p.anchor) or Path.home().resolve().is_relative_to(p) or p.is_relative_to(store.HOME.resolve()): sys.exit("That is too much: pick a folder inside your home.")
    return p


def videos(f): p = fit(f); store.save_settings(videos=str(p)); print("Videos go to", p / "<video>/input")


def allow(f):
    p = fit(f); store.save_settings(folders=list(dict.fromkeys([*store.settings()["folders"], str(p)]))); print("The phone may now save in", p)


def status():
    a = ctl("is-active", store.UNIT, check=False); p = store.phone(); net = store.network(); s = store.settings()
    print("Receiver:", "on" if a == "active" else f"off ({a})", f"- port {s['port']}, answers only devices in {net}"); print("Phone:", p["name"] if p else "none paired")
    if not store.video_folder(): print("The videos folder isn't set yet: uv run teleprompter.py videos <folder>")
    print("Folders the phone may use:", *store.roots().values(), sep="\n  "); print("Recordings received:", len(store.videos()), "- jobs waiting for the phone:", len(store.rows("select id from job where done is null")))


if __name__ == "__main__":
    a = sys.argv[1:]; do = {"on": on, "off": off, "pair": pair, "unpair": unpair, "videos": videos, "allow": allow, "status": status}.get(a[0] if a else "")
    if not do or len(a) != (2 if do in (videos, allow) else 1): sys.exit(__doc__)
    do(*a[1:])
