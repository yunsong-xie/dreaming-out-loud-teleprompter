# Teleprompter

**A teleprompter that your AI agent runs for you.** Your agent sets it up, writes and updates the scripts on your phone, and brings the recordings back to the video you are editing. You only read, and decide.

The phone does the filming. The Android app shows your own face, listens, and moves the script to the words you are saying, in English, Chinese or both mixed. Speech recognition runs on the phone: no account, no subscription, no cloud.

[![Tests](https://github.com/yunsong-xie/dreaming-out-loud-teleprompter/actions/workflows/tests.yml/badge.svg)](https://github.com/yunsong-xie/dreaming-out-loud-teleprompter/actions/workflows/tests.yml) [![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

<p align="center"><img src="docs/images/demo.gif" width="340" alt="The app while filming. The words that were said turn gray. The script waits during a pause and an unscripted remark, and then goes on. At the end, the same in Chinese."></p>
<p align="center"><sub>The app's real filming screen and matching code. The speaker is drawn, and the recognized words are simulated.</sub></p>

## Set it up: ask your agent

Open [Claude Code](https://code.claude.com/docs) on your computer and paste this:

```text
Set up this teleprompter for me, on this computer and on my Android phone:
https://github.com/yunsong-xie/dreaming-out-loud-teleprompter
Clone it and start with AGENTS.md. Do everything you can yourself,
and ask me only for what needs me.
```

The agent finds [the detailed steps](docs/setup.md) itself. It gets the app, sets up the computer, and checks each step. It asks you for a few things only you can do: say where your videos live, allow the connection in your firewall, install the app, and scan a code with your phone.

You need a phone with Android 13 or newer and, for the connection to your agent, a Linux computer. The app also works alone, without a computer: then you can just install it from the [newest release](https://github.com/yunsong-xie/dreaming-out-loud-teleprompter/releases/latest).

## How it works: you talk, your agent runs the rest

You don't operate a system. You say what you want, in your own words, and the agent works out which steps that takes, does them, and comes back when it needs you.

```mermaid
flowchart LR
    you(["You"]) <-->|"say what you want,<br/>and decide"| agent["<b>Your agent</b><br/>works out what to do,<br/>and does it"]
    agent --> script["Writes and improves<br/>the script"]
    agent --> phone["Puts it on the phone,<br/>and sees your changes"]
    agent --> take["Brings the recording<br/>to your video's folder"]
    agent --> app["Sets up, updates and<br/>changes the app"]
    you -->|"read and film"| phone
```

| You say | The agent works out the rest |
|---|---|
| "I want a one-minute video about my garden" | Drafts the script with you, and puts it on your phone when you like it |
| "The second part is hard to say" | Reads what is on the phone now, with your own changes, and rewrites only that part |
| "I also want it in Chinese" | Adds a Chinese version to the same script |
| "I'm done filming, use the last take" | Finds the take, brings it to the video's folder, and sees when you read each part |
| "Make the text bigger by default" | Changes the app's code, tests it, and builds a new version for your phone |

**You stay in charge.** The phone owns the scripts and videos. Claude can't delete them or start the camera, and you can undo its edits.

What happens underneath, step by step: [docs/workflow.md](docs/workflow.md).

## Why it is built around an agent

Filming yourself is quick. The work around it isn't: write the script on the computer, get it onto the phone, notice a clumsy sentence while you read, fix it in two places, film again, then move the files back and remember which take belongs to which text.

An agent can do all of that, but only if it can reach the scripts on the phone. So the scripts are open to your agent, through an [MCP](https://modelcontextprotocol.io) server, a standard way to give an agent tools. The phone and the computer stay in step while the app is open: change a word on either one, and the other has it.

## What the app does

- **Follows your voice.** Said words turn gray and the text glides up. Pause, repeat a line, change a few words or say something unscripted, and it waits for you.
- **Keeps your eyes on the lens.** The script sits right under the front camera, and never appears in the video.
- **Films in 1080p or 4K**, and keeps every take with its script.
- **Hands-free, if you like.** Say "next paragraph" or "start recording".

![Four screens: the list of scripts, one script, a change by Claude with an Undo button, and the appearance settings](docs/images/screens.png)

## Security and privacy

- The phone talks only to your own computer, over your home Wi-Fi, and only if you switch that on. Only the one phone you paired gets in. Everything is encrypted.
- The phone can add videos to the folders you allow. It can't read, change or delete a file there.
- Speech recognition stays on the phone. **Scripts and recording reports that Claude reads go to Anthropic**, as in any Claude chat. Videos stay on your computer unless you ask Claude to look at one.
- Never forward the computer's port on your router.

[SECURITY.md](SECURITY.md) has the details, what it doesn't protect against, and how to report a hole privately.

## Where everything is written down

| For | Read |
|---|---|
| Agents, whatever the task | [AGENTS.md](AGENTS.md). Claude Code reads it through `CLAUDE.md` |
| Setting it up | [docs/setup.md](docs/setup.md) |
| How it works underneath: each step, tool and connection | [docs/workflow.md](docs/workflow.md) |
| What the product does and why | [docs/adr](docs/adr/README.md), the spec. It is the source of truth for people and agents |
| The app, and the computer side | [phone_app/README.md](phone_app/README.md), [mcp/README.md](mcp/README.md) |
| Helping to build it, with or without an agent | [CONTRIBUTING.md](CONTRIBUTING.md). Pull requests are welcome, and the owner reviews each one |

It is young, and runs on its owner's phone. An iPhone version, the Play Store and cloud accounts are not planned: see [what is left out, and what still has to be proven](docs/adr/0014-scope-and-acceptance.md).

## Other people's work

- Speech model: [X-ASR](https://huggingface.co/GilgameshWind/X-ASR-zh-en) (Apache 2.0), run by [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache 2.0). Neither is in this repository, but a release contains both, with their licenses.
- QR codes: [ZXing](https://github.com/zxing/zxing) (Apache 2.0) and [segno](https://github.com/heuer/segno) (BSD).
- Chinese sounds (`pinyin.txt`) were made with [pypinyin](https://github.com/mozillazg/python-pinyin) (MIT, `pinyin-LICENSE.txt` next to it).
- Font: Nunito, under the SIL Open Font License, in `phone_app/app/src/main/assets/fonts`.

## License

[MIT](LICENSE) for this code. The parts above keep their own licenses.
