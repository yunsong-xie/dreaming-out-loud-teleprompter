# The agent does the work around the filming, setup included

The person films and decides. Their agent does the rest: it sets everything up, writes and updates the scripts, and brings the recordings back. **The repository is written so that an agent can do this without help.**

- The README shows one thing: the person talks to the agent, and the agent works out what to do and does it. It holds no setup steps and no technical workflow.
- `AGENTS.md` is the agent's way in. It sends the agent to the document for the task.
- `docs/setup.md` holds the steps, each with a check. It names the ones that need the person, such as the firewall, the phone and anything secret. The agent asks for those, and never works around them.
- `docs/workflow.md` holds the technical workflow: which tool the agent uses for which wish, and how the phone and the computer work together.
- Each fact has one place. Build versions are only in `phone_app/README.md`, commands for the computer side in `mcp/README.md`.

## Considered options

- **Setup steps in the README, for people to follow**: how it began. Dropped, because people are meant to hand the setup to their agent, and the steps hid what the project is for.
- **One install script**: rejected. Computers and phones differ, and an agent can read an error and adapt.

## Consequences

- A change that affects the setup also changes `docs/setup.md`.
- The setup is written for Claude Code, the only agent it was tried with.
