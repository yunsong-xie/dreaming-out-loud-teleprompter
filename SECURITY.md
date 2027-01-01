# Security

## Report a problem

Please don't open a public issue. Use [Report a vulnerability](https://github.com/yunsong-xie/dreaming-out-loud-teleprompter/security/advisories/new), which only the owner can see. Say what an attacker could do and how to repeat it. This is a spare-time project, so an answer can take some days.

Only the newest version on `main` gets fixes.

## What matters most here

- **The receiver** (`mcp/receiver.py`) is the only part on the network. Getting in without pairing, leaving the allowed folders, or reading, changing or deleting a file there is a serious problem.
- **The app** may talk only to the paired computer, and must refuse one with another certificate.
- **Claude's tools** must not be able to delete a script or a video.

How it is meant to work: [0010](docs/adr/0010-phone-calls-the-computer.md), [0011](docs/adr/0011-claude-never-deletes.md) and [0013](docs/adr/0013-privacy.md).

## If you use it

Never forward port 8787 on your router, and don't show the pairing code on video while it still works (ten minutes). If you lose the phone, run `uv run teleprompter.py unpair` in `mcp`.
