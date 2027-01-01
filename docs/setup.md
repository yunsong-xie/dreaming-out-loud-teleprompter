# Set up the teleprompter for a person

For the agent that was asked to set this up, or to update it. Do the steps in order, check each one, and do all you can yourself.

**Steps marked 🙋 need the person.** Explain in a sentence or two what to do and why, wait for their answer, and then check the result. Don't look for a way around them.

## Rules

- **Look before you change.** If something is already set up, keep it. Never replace a signing key, and don't pair again while a phone is paired, unless the person asks for it.
- **Secrets stay out of the chat and out of git.** Don't print `signing-key.password` or the pairing code.
- **Never forward port 8787** on the router, and don't open it to more than the home network.
- Ask before you install system packages. You don't need `sudo` for anything else, and the person runs those commands.

## 1. Find out what is needed

Ask the person, in one message 🙋:

- Do they want the app alone, or also the connection to you? Recommend both. For the app alone, do only steps 2, 3 and 4.
- Which folder holds their videos, with one folder per video? Suggest a new one next to this repository, such as `my-videos`. It must be inside their home folder, but not the home folder itself.
- Which phone do they have? It needs Android 13 or newer and a 64-bit ARM processor (arm64), which almost every such phone has.

Look for yourself:

| Look for | How | If it isn't there |
|---|---|---|
| Linux with systemd, for the connection | `systemctl --user is-system-running` answers `running` or `degraded` | The receiver can't be turned on here. Say so, and offer the app alone |
| `uv`, `openssl`, `ip` | `command -v uv openssl ip` | Install [uv](https://docs.astral.sh/uv/). The other two are system packages |
| An earlier setup | In `mcp`, after `uv sync`: `uv run teleprompter.py status` | Nothing to keep |
| An earlier signing key | `ls phone_app/signing-key.*`, and ask if the app is already on the phone and where it came from | You can use a release |

If this folder is only for now, move the repository first: the receiver and Claude Code remember its path.

## 2. Get the app

**Take the newest [release](https://github.com/yunsong-xie/dreaming-out-loud-teleprompter/releases/latest)**, unless one of these is true. Then build it, as below.

- There is an earlier signing key, or the app on the phone was built by the person. A release can't be installed over it.
- The person wants to change the app, or not to use someone else's build.
- There is no release yet, or `main` has something they need that the release doesn't.

🙋 The file is about 200 MB and comes from GitHub, signed by this project's owner. Tell the person before you download it. Get the `.apk` and the `.sha256` file next to it.

**Check:** `sha256sum --check` on the `.sha256` file says `OK`. If you have `apksigner`, `apksigner verify --print-certs` shows this certificate: `addf64ab6c3ff614041257a61dd3248cb9e046de30cf3d5534290c77f34c98e2`. If either is wrong, don't install it.

### Or build it

Follow "Build" in [phone_app/README.md](../phone_app/README.md). It has the versions, a script for the downloads, and the command for the key.

- Without JDK, Gradle or the Android SDK, install them in the person's home folder: [JDK](https://adoptium.net), [Gradle](https://gradle.org/releases/), [Android command-line tools](https://developer.android.com/studio#command-line-tools-only). Set `JAVA_HOME` and `ANDROID_HOME`. The build fetches missing SDK parts itself once the licenses are accepted.
- 🙋 The Android SDK has license terms. Ask the person before you accept them with `sdkmanager --licenses`.

**Check:** `app/build/outputs/apk/release/app-release.apk` exists and is about 200 MB. A file named `app-release-unsigned.apk` means that the key wasn't found.

🙋 Ask the person to keep a copy of `signing-key.jks` and `signing-key.password` somewhere safe and private. Without them, the app can't be updated, only removed, and its scripts with it.

## 3. Install it on the phone 🙋

Let the person choose:

- **Copy the file:** put the `.apk` on the phone with a USB cable or Quick Share, and tap it in the Files app. Android asks to allow installing from that app.
- **You install it over USB:** they turn on USB debugging in Developer options and accept this computer on the phone. Then run `adb install -r <file>`. Ask them to turn USB debugging off again.

On a Samsung phone, Auto Blocker stops both. It is in Settings, Security and privacy. It must be off for the install, and the person should turn it on again right after.

To update, install the new file over the old app. Scripts and videos stay. If Android refuses because the signature is different, the key has changed. **Don't suggest removing the app**: that deletes its scripts. Look for the old key first.

## 4. Try the app 🙋

Ask the person to open it, allow the camera and the microphone, and read a few lines of a script.

**Check:** they say that the text moves with their voice.

## 5. Set up the computer

In `mcp`, with the folder from step 1:

```bash
uv sync
mkdir -p ~/my-projects/my-videos
uv run teleprompter.py videos ~/my-projects/my-videos
uv run teleprompter.py on
```

**Check:** the last command says `Receiver: on`, and names the home network, such as `192.168.1.0/24`. If it says `off`, read `journalctl --user -u teleprompter-receiver -n 30`. If it says `None`, the computer isn't on a private home network.

## 6. Let the phone through the firewall 🙋

Look for a firewall: `systemctl is-active ufw firewalld`. If neither is active, go on.

Otherwise give the person the command to run in their own terminal, because it needs their password. Use the network from step 5. For `ufw`:

```bash
sudo ufw allow from 192.168.1.0/24 to any port 8787 proto tcp
```

For `firewalld`:

```bash
sudo firewall-cmd --permanent --add-rich-rule='rule family=ipv4 source address=192.168.1.0/24 port port=8787 protocol=tcp accept'
sudo firewall-cmd --reload
```

## 7. Connect Claude Code

In the repository's main folder:

```bash
claude mcp add --scope user teleprompter -- "$PWD/mcp/.venv/bin/python" "$PWD/mcp/server.py"
```

**Check:** `claude mcp list` shows `teleprompter` as connected. If it says that the folder isn't trusted, the person's next session checks it instead. The tools appear in the next session, not in this one.

## 8. Pair the phone 🙋

The phone must be on the same home network. Ask the person to do both:

1. In their own terminal, in `mcp`: `uv run teleprompter.py pair`. It shows a QR code. Don't run it for them: the code is a secret for ten minutes, and may not show well in a chat.
2. In the app: **Settings**, **MCP**, turn on **Connect to my computer**, **Scan the code**.

**Check:** `uv run teleprompter.py status` names the phone, and the app says "Connected".

## 9. Finish

Ask the person to start a new Claude Code session with the app open, and to say: "Put a short test script on my phone." It should appear within seconds.

Then tell them:

- what you installed and where, and where the signing key is, if you made one
- that the receiver starts at every login, and `uv run teleprompter.py off` in `mcp` stops it. On a laptop, turn it off before using other people's Wi-Fi
- that a lost phone is locked out with `uv run teleprompter.py unpair`
- what you couldn't check

## If it doesn't work

| What happens | Look at |
|---|---|
| The app stays at "Connecting…" | Is the phone on the same Wi-Fi, not a guest network or a VPN? Is the receiver on? Is the firewall rule for the right network? |
| It worked before, and stopped | The computer may have a new address. Pair again, and suggest a fixed address in the router's settings |
| The code is refused | It works once, for ten minutes. Make a new one |
| The repository was moved | Repeat step 5 from `uv sync`, and step 7 after `claude mcp remove --scope user teleprompter` |
| Claude has no teleprompter tools | Start a new session, then `claude mcp list` |
