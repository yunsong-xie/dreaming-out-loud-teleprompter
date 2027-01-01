# Contributing

Thank you for helping. Bug reports, fixes, tests on other phones and better documentation are all welcome.

## Before you start

- **Small fix?** Open a pull request.
- **New feature, or a change in how something works?** Open an issue first. The [product spec](docs/adr/README.md) says what the app should do, and [0014](docs/adr/0014-scope-and-acceptance.md) what is left out for now. Agreeing first saves you work that can't be merged.
- **A security problem?** Don't open an issue. See [SECURITY.md](SECURITY.md).

## Make a change

1. Fork the repository and make a branch.
2. Set up the part you change: [phone_app/README.md](phone_app/README.md) or [mcp/README.md](mcp/README.md). They can be built and tested separately.
3. Change the code, its tests, and the file in `docs/adr/` if the product now behaves differently.
4. Run the checks:
   ```bash
   .github/check-private-files.sh
   (cd mcp && uv sync && uv run test.py)
   (cd phone_app && RECEIVER="$PWD/../mcp" gradle testDebugUnitTest assembleDebug)
   ```
5. Open a pull request and fill in the form.

The owner reviews and merges every pull request. For your first ones, the automatic tests start only after the owner allows them, so don't worry if they wait.

## Work with a coding agent

You can. [AGENTS.md](AGENTS.md) holds the instructions, and Claude Code reads them through `CLAUDE.md`. Open your agent in the repository's main folder and describe the change. Read what it wrote before you open the pull request: you answer for it.

## Keep private things out

This repository is public, and git remembers what was deleted. Don't commit your own scripts, recordings, names, home folders, addresses or keys, and look at your screenshots and logs before you attach them. Put personal notes in `private/`, which git ignores.

## Be kind

Assume good intent, and talk about the work, not the person. Harassment isn't accepted: the owner removes it and may block the account.

Your contribution is published under the repository's [MIT license](LICENSE).
