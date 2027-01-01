# Open source, with one owner

The code is public under the MIT license, so that others can build their own copy, learn from it and improve it. Anyone can open a pull request. **The owner reviews and merges every change.**

- `main` takes changes only through a pull request with passing tests and the owner's approval. GitHub doesn't let people approve their own pull requests, so the owner may merge their own without one.
- Automatic tests run for outsiders only after the owner allows them, and never see a secret. There are no secrets in this repository's settings.
- People and agents follow the same rules. `AGENTS.md` holds the instructions for agents, and `CLAUDE.md` only points to it, so that there is one text to keep right.
- Each release holds a built app, so that people and their agents can install it without the Android build tools. The owner builds it from `main` and signs it on their own computer. **The signing key never goes to GitHub**, so the automatic checks can't make a release.
- A release app and a self-built one have different keys, so one can't be installed over the other.

## Considered options

- **Giving regular contributors write access**: not now. One reviewer keeps a small tool simple.
- **Publishing no built app**: how it began, to keep the owner's key out of a public build and to avoid support for phones the owner doesn't have. Dropped with the first release, because building was the longest step of the setup. The key stays private, and the release says which phones were tried.
