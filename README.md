# Teleprompter

**An Android teleprompter that listens to you.** It films you, shows your own face, and moves the script to the words you are saying, in English, Chinese or both mixed. Speech recognition runs on the phone: no account, no subscription, no cloud.

**It was built so that an agent can do the work around the filming.** Claude, on your computer, writes and updates the scripts on your phone and brings your recordings back to the video you are editing. You only read, and decide.

[![Tests](https://github.com/yunsong-xie/dreaming-out-loud-teleprompter/actions/workflows/tests.yml/badge.svg)](https://github.com/yunsong-xie/dreaming-out-loud-teleprompter/actions/workflows/tests.yml) [![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

<p align="center"><img src="docs/images/demo.gif" width="340" alt="The app while filming. The words that were said turn gray. The script waits during a pause and an unscripted remark, and then goes on. At the end, the same in Chinese."></p>
<p align="center"><sub>The app's real filming screen and matching code. The speaker is drawn, and the recognized words are simulated.</sub></p>

## Why it exists

Filming yourself is quick. The work around it isn't: write the script on the computer, get it onto the phone, notice a clumsy sentence while you read, fix it in two places, film again, then move the files back and remember which take belongs to which text.

An agent can do all of that, but only if it can reach the scripts on the phone. So this teleprompter was designed around that:

- **The scripts are open to your agent.** Claude reads and changes them through an [MCP](https://modelcontextprotocol.io) server, a standard way to give an agent tools.
- **The phone and the computer stay in step while the app is open.** Change a word on the phone, and Claude sees it. Claude changes a word, and the phone shows it.
- **You stay in charge.** The phone owns the scripts and videos. Claude can't delete them or start the camera, and you can undo its edits.

## How you make a video with it

```mermaid
sequenceDiagram
    actor You
    participant Claude as Claude Code<br/>on your computer
    participant Phone as Teleprompter<br/>on your phone
    You->>Claude: "Write a one-minute script about my garden"
    Claude->>You: A draft to read and correct
    You->>Claude: "Good, put it on my phone"
    Claude->>Phone: Adds the script
    You->>Phone: Rehearse, and change what sounds wrong
    Phone-->>Claude: Your changes
    You->>Phone: Record. The script follows your voice
    You->>Claude: "Get the last take into first-video"
    Phone->>Claude: The video, with a report of when each part was read
    Claude->>You: Edits the video next to its script
```

Things to ask Claude:

- "Shorten the second paragraph of my garden script. It is hard to say in one breath."
- "Add a Chinese version to that script."
- "What did I change on the phone since your draft?"
- "Get my last take into first-video, and tell me when I read each part."

Write the script together first, and have Claude put only the words to be read on the phone. Notes about pictures or gestures belong in the video's folder.

## What it does

- **Follows your voice.** Said words turn gray and the text glides up. Pause, repeat a line, change a few words or say something unscripted, and it waits for you.
- **Two languages in one script.** Switch between English and 中文. English words inside Chinese are fine.
- **Keeps your eyes on the lens.** The script sits right under the front camera, and never appears in the video.
- **Films in 1080p or 4K**, and keeps every take with its script.
- **Hands-free, if you like.** Say "next paragraph" or "start recording".
- **Works with Claude.** Ask for a script and it appears on your phone. Every edit Claude makes has an Undo button.
- **Stays at home.** The app talks only to your own paired computer, over your own Wi-Fi, and only if you switch that on.

![Four screens: the list of scripts, one script, a change by Claude with an Undo button, and the appearance settings](docs/images/screens.png)

## How the phone and the computer connect

```mermaid
flowchart LR
    subgraph computer["Your computer"]
        cc["Claude Code"] <-->|"direct, no network port"| server["server.py<br/>Claude's tools"]
        server <--> list[("Copy of the scripts,<br/>and a list of jobs")]
        list <--> receiver["receiver.py<br/>port 8787"]
        receiver --> videos["my-videos/first-video/input/"]
    end
    app["Teleprompter app"] -->|"calls over your home Wi-Fi,<br/>encrypted"| receiver
```

- **The phone always calls the computer**, never the other way round. The app opens no port.
- **You pair them once** with a QR code on the computer's screen.
- While the app is open, it sends its scripts after every change and asks whether Claude left a job: a new script, an edit, or a video to fetch. A job usually arrives within a second or two.
- **If the phone is away or the app is closed, the job waits.** It happens the next time you open the app at home. A video that stopped halfway goes on where it stopped.
- **A copy goes on with the phone locked.** The app and a notification show how far it is, what is waiting and why it paused. When the last video is done, the connection ends.
- **Nobody's words get lost.** If you changed a script on the phone after Claude read it, or have it open for editing, the phone refuses Claude's edit and Claude reads it again.
- Nothing is sent or changed while you film.

The requests are listed in [mcp/README.md](mcp/README.md), and the reasons for this design in [0010](docs/adr/0010-phone-calls-the-computer.md).

## Security and privacy

| Question | Answer |
|---|---|
| Who can connect? | Only the one phone you paired. The QR code works once, for ten minutes, and gives the phone a long random key. The computer stores only a fingerprint (hash) of that key |
| Can someone pretend to be my computer? | The QR code also carries the fingerprint of the computer's certificate. The app talks to that computer and no other |
| Can someone on the Wi-Fi listen in? | All traffic is encrypted with TLS 1.3 |
| Can it be reached from the internet? | The receiver answers only devices on the network the computer is on. Never forward its port on your router. If the computer is a laptop, turn the receiver off before you use other people's Wi-Fi: `uv run teleprompter.py off` |
| What if someone guesses? | 20 wrong tries block a device for ten minutes. Five wrong codes end a pairing |
| What can the phone do on the computer? | List and create folders inside the video folder and others you allow, and add `.mp4` files. It can't read, change or delete a file there |
| What can Claude do on the phone? | Read, add and edit scripts, see the list of videos, and ask for a copy of one. There is no tool to delete a script or a video, and the app would refuse such a job |
| What leaves my home? | Speech recognition stays on the phone, and the app talks to nothing but your computer. **Scripts and recording reports that Claude reads go to Anthropic**, as in any Claude chat. Videos stay on the computer unless you ask Claude to look at one |

**What it doesn't protect against:** someone who can use your account on the computer, or your unlocked phone. Lost the phone? Run `uv run teleprompter.py unpair` in `mcp`, and its key stops working.

Found a hole? Please [report it privately](SECURITY.md).

## What it focuses on

One person, filming themselves, who wants to look into the camera and sound natural. It does that one job, and stays small enough to read and change. An iPhone version, the Play Store and cloud accounts are not planned: see [what is left out](docs/adr/0014-scope-and-acceptance.md).

It is young. It runs on its owner's phone, and the [list of what still has to be proven](docs/adr/0014-scope-and-acceptance.md) is open. You build the app yourself, because there is no ready-made download.

## The design: a tool next to your videos

This repository holds only the tool. Your videos live in a separate workspace, with one folder per video:

```
my-projects/
├── teleprompter/               this repository
│   ├── phone_app/              films, and follows the script
│   └── mcp/                    receives videos, and gives Claude its tools
└── my-videos/                  your video workspace
    └── 2027-01-01-first-video/
        └── input/              raw recordings arrive here
```

A recording lands in the `input/` folder of the video it is for, so the Claude session that edits that video has everything in one place. The video folder's real name and place are a setting on your computer, not part of this repository.

Why it is split this way: [docs/adr/0009](docs/adr/0009-separate-video-workspace.md).

## Set up

The app works without a computer: for that, step 1 is all you need. For the rest, you need Linux with systemd, [uv](https://docs.astral.sh/uv/), [Claude Code](https://code.claude.com/docs), and a phone with Android 13 or newer (arm64).

1. Build the app and install it: [phone_app/README.md](phone_app/README.md).
2. On the computer:
   ```bash
   cd mcp
   uv sync
   uv run teleprompter.py videos ~/my-projects/my-videos
   uv run teleprompter.py on
   ```
3. If the computer has a firewall, let your home network in. Use your own network's range, and never forward this port on the router:
   ```bash
   sudo ufw allow from 192.168.1.0/24 to any port 8787 proto tcp
   ```
4. Connect Claude Code, in the repository's main folder:
   ```bash
   claude mcp add --scope user teleprompter -- "$PWD/mcp/.venv/bin/python" "$PWD/mcp/server.py"
   ```
5. Pair: run `uv run teleprompter.py pair` in `mcp`, and scan the code in the app under Settings, MCP.

Then ask Claude, for example: "Write a one-minute script about my garden and put it on my phone", or "Get my last video into first-video".

## The spec

[docs/adr](docs/adr/README.md) holds the product spec, one decision per file. It is the source of truth for people and agents.

## Help build it

Pull requests are welcome, and the owner reviews each one. Start with [CONTRIBUTING.md](CONTRIBUTING.md). Trying the app on a phone we don't have, and telling us what happened, helps as much as code.

Working with a coding agent? It finds its instructions in [AGENTS.md](AGENTS.md), and Claude Code reads the same ones through `CLAUDE.md`.

## Other people's work

- Speech model: [X-ASR](https://huggingface.co/GilgameshWind/X-ASR-zh-en) (Apache 2.0), run by [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache 2.0). Neither is in this repository.
- QR codes: [ZXing](https://github.com/zxing/zxing) (Apache 2.0) and [segno](https://github.com/heuer/segno) (BSD).
- Chinese sounds (`pinyin.txt`) were made with [pypinyin](https://github.com/mozillazg/python-pinyin) (MIT, `pinyin-LICENSE.txt` next to it).
- Font: Nunito, under the SIL Open Font License, in `phone_app/app/src/main/assets/fonts`.

## License

[MIT](LICENSE) for this code. The parts above keep their own licenses.
