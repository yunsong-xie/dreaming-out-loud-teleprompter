# Security

## Report a problem

Please don't open a public issue. Use [Report a vulnerability](https://github.com/yunsong-xie/dreaming-out-loud-teleprompter/security/advisories/new), which only the owner can see. Say what an attacker could do and how to repeat it. This is a spare-time project, so an answer can take some days.

Only the newest version on `main` gets fixes.

## What matters most here

- **The receiver** (`mcp/receiver.py`) is the only part on the network. Getting in without pairing, leaving the allowed folders, or reading, changing or deleting a file there is a serious problem.
- **The app** may talk only to the paired computer, and must refuse one with another certificate.
- **Claude's tools** must not be able to delete a script or a video.

How it is meant to work: [0010](docs/adr/0010-phone-calls-the-computer.md), [0011](docs/adr/0011-claude-never-deletes.md) and [0013](docs/adr/0013-privacy.md).

## How it protects you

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

## If you use it

Never forward port 8787 on your router, and don't show the pairing code on video while it still works (ten minutes).
