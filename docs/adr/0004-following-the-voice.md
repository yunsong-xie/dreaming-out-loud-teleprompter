# How the script follows the voice

| What you do | What the script does |
|---|---|
| Read normally | Moves to the words you are saying |
| Say a sentence again | Waits until you pass that place again. Steps back to it if "Allow scrolling back" is on |
| Change a few words, say "um" or "嗯" | Keeps following |
| Say something that isn't in the script | Holds still, and catches up when you return |
| Stop talking | Holds still |
| Skip a sentence or two | Jumps ahead inside the same part |
| Reach the end of a part | Goes on to the next part, never further |
| See it in the wrong place | Tap the right word, or drag the script |

Blank lines split a script into parts. Voice scrolling is always on. Chinese is matched by sound without tones, so a wrong character with the right sound still counts.

**Voice commands** (off at first) work in both languages: start and end of script, next and previous paragraph, next and previous sentence, start and stop recording. Words that are in the script itself are never a command.

## Consequences

- The matching has to stay testable without a phone: `FollowTest` replays readings with the mistakes real ones have.
- Goal: half of the moves within 1 second of the word, 95% within 1.5 seconds.
