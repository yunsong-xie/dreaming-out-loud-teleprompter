# Open source, with one owner

The code is public under the MIT license, so that others can build their own copy, learn from it and improve it. Anyone can open a pull request. **The owner reviews and merges every change.**

- `main` takes changes only through a pull request with passing tests and the owner's approval. GitHub doesn't let people approve their own pull requests, so the owner may merge their own without one.
- Automatic tests run for outsiders only after the owner allows them, and never see a secret. There are no secrets in this repository's settings.
- People and agents follow the same rules. `AGENTS.md` holds the instructions for agents, and `CLAUDE.md` only points to it, so that there is one text to keep right.
- No built app is published. Everyone builds and signs their own.

## Considered options

- **Giving regular contributors write access**: not now. One reviewer keeps a small tool simple.
- **Publishing a built app**: not now. It would need the owner's signing key in a public build, and support for phones the owner doesn't have.
