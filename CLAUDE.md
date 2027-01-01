# Teleprompter

An Android teleprompter that follows your voice, and an MCP server that lets Claude work with its scripts and videos.

- **The spec is `docs/adr/`.** Read `docs/adr/README.md` and the files for your topic before you change anything. Follow them, not an artifact, a chat or an older document. If you change what the product does, update the file in the same change.
- `phone_app/`: the Android app. `mcp/`: Claude's tools and the receiver. Each has a README with how to build, run and test.
- The phone and the computer share one protocol (`Link.kt` and `receiver.py`), so change both together.
- This repository is public. Read `docs/adr/0013-privacy.md` before you add a file. `private/` is ignored by git and may hold notes about this computer: read `private/NOTES.md` if it exists, and never copy from it into other files.
