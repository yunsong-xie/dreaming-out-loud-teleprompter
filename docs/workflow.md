# The workflow, in detail

What happens underneath when a person talks to their agent. The short version is in the [README](../README.md). The decisions behind it are in the [spec](adr/README.md), and the requests and commands in [mcp/README.md](../mcp/README.md).

## Who does what

| Who | Does |
|---|---|
| The person | Says what they want, corrects the draft, films, decides |
| The agent (Claude Code on the computer) | Works out the steps, uses the tools, and reports back |
| The phone app | Owns the scripts and videos. Films, follows the voice, and accepts or refuses each change |
| `mcp/` on the computer | Gives the agent its tools, and keeps a copy of the scripts and a list of jobs for the phone |

## One video, from idea to recording

```mermaid
sequenceDiagram
    actor You
    participant Agent as Agent<br/>(Claude Code)
    participant Tools as Computer side<br/>(mcp/)
    participant Phone as Phone app
    You->>Agent: "I want a one-minute video about my garden"
    Agent->>You: A draft
    You->>Agent: "Good, put it on my phone"
    Agent->>Tools: create_script
    Phone->>Tools: Any jobs?
    Tools-->>Phone: A new script
    You->>Phone: Rehearse, and change what sounds wrong
    Phone->>Tools: The scripts, after every change
    You->>Agent: "The second part is hard to say"
    Agent->>Tools: read_script, then edit_script
    Tools-->>Phone: An edit
    You->>Phone: Film. The script follows your voice
    You->>Agent: "Use the last take for first-video"
    Agent->>Tools: list_videos, then get_video
    Tools-->>Phone: A video to send
    Phone->>Tools: The video, in pieces, checked at the end
    Agent->>Tools: get_report
    Agent->>You: The take is in first-video/input/, and when each part was read
```

## What the agent does for each wish

| The person wants | The agent |
|---|---|
| A new script | Writes it with the person in the chat first. Then `create_script`, with only the words to be read. Notes about pictures or gestures belong in the video's folder |
| A change | `read_script` first, because the person may have changed it on the phone. Then `edit_script` with only the title or language that changes: a text replaces the whole old one |
| Another language | `edit_script` with the other language's text. One script holds both |
| A recording | `list_videos` or `read_script` to find the take, then `get_video` with the video's folder. The folder must exist, and the agent makes it if needed. Only when the person asks for it |
| To know how the take went | `get_report`: format, lost pictures, and when each part was read |
| To know why nothing happens | `status`: is the receiver on, is the phone connected, what is waiting |
| Setup, or a new version of the app | Follows [setup.md](setup.md) |
| A different app | Follows [AGENTS.md](../AGENTS.md), changes the code, tests it, and builds a new version |

Editing the video itself happens in the person's own video folder, with the agent's other tools. This repository ends where the recording arrives.

## How the phone and the computer connect

```mermaid
flowchart LR
    subgraph computer["Your computer"]
        cc["Claude Code"] <-->|"direct, no network port"| server["server.py<br/>Claude's tools"]
        server <--> list[("Copy of the scripts,<br/>and a list of jobs")]
        list <--> receiver["receiver.py<br/>port 8787"]
        receiver --> videos["my-videos/first-video/input/"]
    end
    app["Teleprompter app"] -->|"calls over your home Wi-Fi,<br/>encrypted"| receiver
```

- **The phone always calls the computer**, never the other way round. The app opens no port.
- **They are paired once** with a QR code on the computer's screen.
- While the app is open, it sends its scripts after every change and asks whether the agent left a job: a new script, an edit, or a video to fetch. A job usually arrives within a second or two.
- **If the phone is away or the app is closed, the job waits.** It happens the next time you open the app at home. A video that stopped halfway goes on where it stopped.
- **A copy goes on with the phone locked.** The app and a notification show how far it is, what is waiting and why it paused. When the last video is done, the connection ends.
- **Nobody's words get lost.** If you changed a script on the phone after Claude read it, or have it open for editing, the phone refuses Claude's edit and Claude reads it again.
- Nothing is sent or changed while the person films.

How this is protected: [SECURITY.md](../SECURITY.md). Why it is built this way: [0010](adr/0010-phone-calls-the-computer.md).

## Where things are kept

```
my-projects/
├── teleprompter/               this repository
│   ├── phone_app/              films, and follows the script
│   └── mcp/                    receives videos, and gives the agent its tools
└── my-videos/                  the person's video workspace
    └── 2027-01-01-first-video/
        └── input/              raw recordings arrive here
```

A recording lands in the folder of the video it is for, so the agent session that edits that video has everything in one place. The folder's real name and place are a setting on the computer, not part of this repository: [0009](adr/0009-separate-video-workspace.md).
