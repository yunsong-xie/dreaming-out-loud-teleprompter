# Privacy

- The app has internet permission only for the paired computer. Android can't limit the permission to the home network, so the code has to keep that promise: `Link.kt` is the only file that uses the network. Off the screen it does so only while a video is being copied, and a notification shows it.
- No accounts, ads or tracking.
- Scripts and reports that Claude reads go to Anthropic, as in any Claude chat. Videos stay on the computer unless the person asks Claude to look at one.
- A phone's own photo backup can still copy `Movies/Teleprompter` to a cloud. Check that setting before the first real filming.

**This repository is public.** Never commit keys, passwords, pairing data, addresses, names of people, real scripts, recordings, or the name of a real video workspace. Such things go into `private/`, which git ignores. `.github/check-private-files.sh` finds the most common slips, and runs on every pull request. It can't recognize a name or a real script, so look yourself too.
