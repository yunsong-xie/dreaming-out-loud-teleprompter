# Teleprompter

**An Android teleprompter that listens to you.** It films you, shows your own face, and moves the script to the words you are saying, in English, Chinese or both mixed. Speech recognition runs on the phone: no account, no subscription, no cloud.

With the MCP server on your computer, Claude can read, write and fix the scripts on your phone, and bring your recordings to the video you are working on. It can't delete anything.

[![Tests](https://github.com/yunsong-xie/dreaming-out-loud-teleprompter/actions/workflows/tests.yml/badge.svg)](https://github.com/yunsong-xie/dreaming-out-loud-teleprompter/actions/workflows/tests.yml) [![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

<p align="center"><img src="docs/images/demo.gif" width="340" alt="The app while filming. The words that were said turn gray. The script waits during a pause and an unscripted remark, and then goes on. At the end, the same in Chinese."></p>
<p align="center"><sub>The app's real filming screen and matching code. The speaker is drawn, and the recognized words are simulated.</sub></p>

## What it does

- **Follows your voice.** Said words turn gray and the text glides up. Pause, repeat a line, change a few words or say something unscripted, and it waits for you.
- **Two languages in one script.** Switch between English and 中文. English words inside Chinese are fine.
- **Keeps your eyes on the lens.** The script sits right under the front camera, and never appears in the video.
- **Films in 1080p or 4K**, and keeps every take with its script.
- **Hands-free, if you like.** Say "next paragraph" or "start recording".
- **Works with Claude.** Ask for a script and it appears on your phone. Every change Claude makes has an Undo button.
- **Stays at home.** The app talks only to your own paired computer, over your own Wi-Fi, and only if you switch that on.

![Four screens: the list of scripts, one script, a change by Claude with an Undo button, and the appearance settings](docs/images/screens.png)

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

1. Claude writes a script with you and puts it on the phone.
2. You read it in front of the camera. The script follows your voice.
3. The recording goes over your home Wi-Fi into that video's `input/` folder.
4. Claude edits the video there, next to the script and the recording's report.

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

Found a security problem? Please [report it privately](SECURITY.md).

## Other people's work

- Speech model: [X-ASR](https://huggingface.co/GilgameshWind/X-ASR-zh-en) (Apache 2.0), run by [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache 2.0). Neither is in this repository.
- QR codes: [ZXing](https://github.com/zxing/zxing) (Apache 2.0) and [segno](https://github.com/heuer/segno) (BSD).
- Chinese sounds (`pinyin.txt`) were made with [pypinyin](https://github.com/mozillazg/python-pinyin) (MIT, `pinyin-LICENSE.txt` next to it).
- Font: Nunito, under the SIL Open Font License, in `phone_app/app/src/main/assets/fonts`.

## License

[MIT](LICENSE) for this code. The parts above keep their own licenses.
