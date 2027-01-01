# What Claude can do, and never delete

| Tool | What it does |
|---|---|
| `list_scripts`, `read_script` | Reads the scripts on the phone |
| `create_script` | Adds a script |
| `edit_script` | Changes a title or text |
| `list_videos`, `get_report` | Shows the videos on the phone and their reports |
| `get_video` | Copies a video from the phone into `<workspace>/<video>/input/`, only when the person asks for it |
| `status` | Shows whether the phone is connected and what is waiting for it |

**Claude can't delete a script or a video.** There is no such tool, and the app doesn't know such a job. Claude can't start the camera or record either.

- The app keeps the version from before Claude's change, with an Undo button on the script.
- An edit is refused if the script changed on the phone in the meantime, or is open for editing there.
- A text can't be emptied, because that would be deleting by another name.
- No file on the computer is ever replaced.
