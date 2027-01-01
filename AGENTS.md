# Instructions for coding agents

An Android teleprompter that follows your voice, and an MCP server that lets Claude work with its scripts and videos. `CLAUDE.md` imports this file, so change only this one. People: see [CONTRIBUTING.md](CONTRIBUTING.md).

## What were you asked to do?

- **Set it up, install it, connect or update a phone:** follow [docs/setup.md](docs/setup.md). You don't need the rest of this file.
- **Write or change a script, or get a video:** use the `teleprompter` tools. [docs/workflow.md](docs/workflow.md) says which one, when. If you don't have them, it isn't set up yet.
- **Change the code or the documents:** read on.

## Before you change anything

- **The spec is `docs/adr/`.** Read `docs/adr/README.md` and the files for your topic first. Follow them, not an artifact, a chat or an older document. If you change what the product does, update the file in the same change. If a request goes against the spec, say so before you write code.
- **This repository is public.** Read `docs/adr/0013-privacy.md` before you add a file. Never commit names of people, home folders, network addresses, keys, pairing data, real scripts or recordings. Use made-up examples such as `my-videos`.
- `private/` is ignored by git and may hold notes about this computer. Read `private/NOTES.md` if it exists, and never copy from it into other files.

## Where things are

| Place | What | More |
|---|---|---|
| `phone_app/` | The Android app, in Kotlin, without a UI framework | `phone_app/README.md` |
| `mcp/` | `server.py`: Claude's tools. `receiver.py`: takes requests from the phone | `mcp/README.md` |
| `docs/adr/` | The spec, one decision per file | `docs/adr/README.md` |
| `docs/setup.md` | How an agent sets everything up for a person | |
| `docs/workflow.md` | What happens underneath when the person asks for something | |

## Rules that are easy to break

- The phone and the computer share one protocol. Change `Link.kt`, `receiver.py` and the table in `mcp/README.md` together.
- `Link.kt` is the only file in the app that may use the network, and it talks only to the paired computer.
- Claude can't delete a script or a video. Don't add a tool, job or request that does.
- The receiver never changes, reads back or replaces a file in the video folder.
- The recording comes first: nothing may slow it down or stop it, and the speech listener may fail without ending a take.
- Keep `com.dreamingoutloud.prompter` as the app's id. Installed apps can't be updated without it.
- Don't add a dependency when a few lines will do. After a change in `mcp/pyproject.toml`, run `uv lock` and `uv export --frozen --no-hashes --no-dev --no-emit-project -o requirements.txt`.

## Check your work

```bash
.github/check-private-files.sh
(cd mcp && uv sync && uv run test.py)
(cd phone_app && RECEIVER="$PWD/../mcp" gradle testDebugUnitTest assembleDebug)
```

The app needs JDK 21, Gradle 9.6 or newer, Android SDK 36 and one downloaded library: see `phone_app/README.md`. The speech model isn't needed for these tests. Skipped tests need private recordings, which is expected.

Camera, microphone, heat and real delays can only be tested on a phone. If your change touches them and you have no phone, say so in the pull request instead of calling it tested.

Never run `teleprompter.py on`, `off`, `pair`, `unpair` or `videos` to test something: they change the real setup of the person's computer. They are for when the person asks for a setup. The tests use a temporary folder of their own (`TELEPROMPTER_HOME`).

## Pull requests

- Work on a branch. `main` takes changes only through a pull request that the owner approves.
- One topic for each pull request, with the reason, what you tested and what you couldn't test.
- Say that an agent wrote it. The person who opens it has read it and answers for it.
- Never weaken a test, the privacy check or a workflow to make a check pass.
