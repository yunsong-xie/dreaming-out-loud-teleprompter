# Videos live in a separate workspace

This repository holds the tool. The videos live in a folder of their own, outside this repository, with one folder per video:

```
my-projects/
├── teleprompter/               this repository
│   ├── phone_app/              films, and follows the script
│   └── mcp/                    receives videos, and gives Claude its tools
└── my-videos/                  your video workspace, a separate folder or repository
    ├── 2027-01-01-first-video/
    │   ├── input/              raw recordings arrive here
    │   └── …                   edit, captions, output
    └── 2027-01-08-second-video/
        └── input/
```

**This split is the heart of the design.** You film on the phone, the recording lands in the `input/` folder of the video it is for, and the same Claude session that edits the video can read the script, fix it on the phone and fetch the next take.

The folder is set once, with `uv run teleprompter.py videos <folder>`. The setting is stored in `~/.local/share/teleprompter/settings.json`, outside this repository. The phone and Claude always see the folder as `Video`, whatever its real name is.

## Considered options

- **Videos inside this repository**: rejected. They are large and personal, and the tool should be shareable without them.
- **The tool inside the video repository**: how it began. Dropped, because the tool has its own life and readers.
- **A fixed path in the code**: rejected. It would tie the code to one person's computer.

## Consequences

- Nothing in this repository names anybody's real workspace.
- The video's folder must exist. `input/` is created when needed.
- Raw recordings are never changed or replaced. A second file with the same name gets a number.
