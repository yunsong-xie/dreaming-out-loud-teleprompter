# Teleprompter: computer side

What it does and why: [docs/adr](../docs/adr/README.md), mainly 0009 to 0012.

Two programs that share one list. Neither opens anything to the internet.

- `server.py`: Claude's tools. Claude Code starts it itself and talks to it directly, so it uses **no network port**.
- `receiver.py`: the phone talks to it. It gets a copy of the scripts, hands over what Claude asked for, and takes videos. It is the **only** part on the network (port 8787). It is off until you turn it on.
- `store.py`: what both share. `teleprompter.py`: the switch. `test.py`: the tests.

## Use

From this folder:

| Do | Run |
|---|---|
| Set the folder that holds one folder per video (first) | `uv run teleprompter.py videos <folder>` |
| Turn the receiver on, now and at every login | `uv run teleprompter.py on` |
| Turn it off | `uv run teleprompter.py off` |
| Pair the phone (QR code, works once, ten minutes) | `uv run teleprompter.py pair` |
| Forget the phone, for example if it is lost | `uv run teleprompter.py unpair` |
| Let the phone save in another folder too | `uv run teleprompter.py allow <folder>` |
| See what is on | `uv run teleprompter.py status` |
| Connect Claude Code (run in the repository's main folder) | `claude mcp add --scope user teleprompter -- "$PWD/mcp/.venv/bin/python" "$PWD/mcp/server.py"` |
| Test | `uv run test.py` |

## Claude's tools

| Tool | What it does |
|---|---|
| `status` | Is the phone connected, how fresh is the copy, what is waiting |
| `list_scripts`, `read_script` | Read the scripts on the phone |
| `create_script` | Adds a script |
| `edit_script` | Changes a title or text. The app keeps the version from before, with an Undo button |
| `list_videos`, `get_report` | Videos on the phone, and their recording reports |
| `get_video` | Copies a video from the phone to `<videos folder>/<video>/input/`. Only when the person asks for it |

No tool deletes a script or a video, and the app has no such job either. The phone is the owner: this computer can't call it, so changes wait until the app is open at home. An edit is refused if the script changed on the phone in the meantime.

## Safety

- Only devices on this home network get an answer. The program checks it, and the firewall should too. Never forward port 8787 on the router.
- Everything is encrypted (TLS 1.3). The QR code carries this computer's fingerprint, so the phone can't be tricked into sending to another one.
- Only the one paired phone gets in. 20 wrong tries from a device block it for ten minutes.
- The phone can list and create folders inside the allowed ones and add `.mp4` files. It can't read, change or delete a file there, and a file is never replaced.
- A video gets its real name only after its checksum matches. Until then it is a hidden `.teleprompter-….part.mp4`, and sending goes on where it stopped.
- The settings, the private key, the paired phone and the list are in `~/.local/share/teleprompter`, outside git.

## For the phone app

The app's side is `Link.kt`. To test both together, set `RECEIVER` to this folder and run the app's `LinkTest`.

All requests are HTTPS to port 8787 with `Authorization: Bearer <key>`; pin the certificate to the fingerprint `f` (SHA-256 of the DER certificate, base64url) from the QR code `teleprompter://pair?h=<address,name.local>&p=<port>&f=…&c=<code>&n=<computer>`.

| Request | Answer |
|---|---|
| `POST /pair {code, phone}` (no key yet) | `{key, computer}` |
| `GET /hello` | `{computer, waiting}` |
| `GET /folders`, `GET /folders?in=Video` | `{folders: ["Video/…"]}` |
| `POST /folders {in, name}` | `{folder}` |
| `POST /scripts {scripts: [{id, title, lang, en, zh, changed, videos}], loose}`, after every change | `{}` |
| `GET /jobs?wait=20&busy=<ids being done>` | `{jobs: [{id, kind: new, edit or fetch, …}]}`, as soon as there is one |
| `POST /jobs/<id> {ok, note}` | `{}` |
| `POST /videos {clip, name, size, sha256, folder, script, lang, title, report}` | `{id, offset, done}`: go on from `offset` |
| `PUT /videos/<id>?offset=N`, up to 64 MB | `{offset}` |
| `POST /finish/<id> {}` | `{done, path}`: only now say "On your computer" |

After any failure, ask `POST /videos` again: it says where to go on.
