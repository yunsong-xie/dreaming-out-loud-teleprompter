# Teleprompter

An Android teleprompter that listens to you. It films you, shows your own face, and moves the script to the words you are saying, in English, Chinese or both mixed. Speech recognition runs on the phone.

With the MCP server on your computer, Claude can read, write and fix the scripts on your phone, and bring your recordings to the video you are working on. It can't delete anything.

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

You need Linux with systemd, [uv](https://docs.astral.sh/uv/), [Claude Code](https://code.claude.com/docs), and a phone with Android 13 or newer (arm64).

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

## Other people's work

- Speech model: [X-ASR](https://huggingface.co/GilgameshWind/X-ASR-zh-en) (Apache 2.0), run by [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache 2.0). Neither is in this repository.
- QR codes: [ZXing](https://github.com/zxing/zxing) (Apache 2.0) and [segno](https://github.com/heuer/segno) (BSD).
- Chinese sounds (`pinyin.txt`) were made with [pypinyin](https://github.com/mozillazg/python-pinyin) (MIT, `pinyin-LICENSE.txt` next to it).
- Font: Nunito, under the SIL Open Font License, in `phone_app/app/src/main/assets/fonts`.
