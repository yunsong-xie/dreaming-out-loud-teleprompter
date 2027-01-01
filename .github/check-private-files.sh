#!/usr/bin/env bash
# Stops keys, recordings, built apps and personal paths from reaching this public repository (docs/adr/0013-privacy.md).
# Run it from anywhere in the repository, before you commit: it looks at every file git knows or would add.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
bad=0
say() { echo "$1"; sed 's/^/  /'; bad=1; }

files=$(git ls-files --cached --others --exclude-standard)
found=$(grep -iE '(^|/)private/|(^|/)\.env($|\.)|\.(jks|keystore|password|p12|pfx|pem|key|mp4|mov|wav|pcm|apk|aab|onnx|aar|db)$|(^|/)settings\.(json|local\.json)$' <<<"$files" || true)
[ -z "$found" ] || say "These files must not be in the repository:" <<<"$found"

big=$(while IFS= read -r f; do [ -f "$f" ] && [ "$(wc -c <"$f")" -gt 2000000 ] && echo "$f"; done <<<"$files" || true)
[ -z "$big" ] || say "These files are over 2 MB:" <<<"$big"

# Home folders of real people, and private keys. "you", "user" and "name" are fine in examples.
text=$(git grep -nIE --untracked '(/home/|/Users/|[A-Z]:\\+Users\\+)[A-Za-z0-9._-]+|BEGIN [A-Z ]*PRIVATE KEY' -- ':!.github/check-private-files.sh' | grep -vE '(/home/|/Users/|Users\\+)(you|user|name)\b' || true)
[ -z "$text" ] || say "These lines hold a personal folder or a private key:" <<<"$text"

[ "$bad" = 0 ] && echo "No private files found."
exit "$bad"
