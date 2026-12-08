#!/usr/bin/env bash
# Copies Piper's per-language test sentences into the app as assets.
# Source: rhasspy/piper-samples (the sentences the Hugging Face voice samples are made from).
# The folder is found in the repo tree, not hard-coded; the commit is pinned in NOTICE.
# Usage: tools/fetch-test-sentences.sh [commit]   (default: the repo's newest commit)
set -euo pipefail
REPO=rhasspy/piper-samples
cd "$(dirname "$0")/.."
OUT=ttsservice/src/main/assets/test_sentences
SHA=${1:-$(gh api "repos/$REPO/commits/HEAD" --jq .sha)}
TREE=$(gh api "repos/$REPO/git/trees/$SHA?recursive=1" --jq '.tree[] | select(.type=="blob") | .path')
# Folder that holds <lang>.txt files with "sentence" in its name
DIR=$(printf '%s\n' "$TREE" | grep -E '(^|/)[^/]*sentence[^/]*/[a-z]{2,3}\.txt$' | sed 's#/[^/]*$##' | sort | uniq -c | sort -rn | awk 'NR==1{print $2}')
[ -n "$DIR" ] || { echo "no test sentence folder found in $REPO@$SHA" >&2; exit 1; }
FILES=$(printf '%s\n' "$TREE" | grep -E "^$DIR/[a-z]{2,3}\.txt$")
rm -rf "$OUT"; mkdir -p "$OUT"
n=0
for p in $FILES; do
  curl -fsSL "https://raw.githubusercontent.com/$REPO/$SHA/$p" -o "$OUT/$(basename "$p")"
  n=$((n+1))
done
cat > "$OUT/NOTICE" <<EOF
Test sentences: $n files from https://github.com/$REPO/tree/$SHA/$DIR
(the sentences Piper's Hugging Face voice samples are generated from).
Most are the first sentences of the Wikipedia article about the rainbow in each language,
text under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/), authors: Wikipedia contributors.
The repository states no license of its own; an older subset of the same files ships in
https://github.com/rhasspy/piper (etc/test_sentences, MIT license).
EOF
echo "copied $n files from $REPO@$SHA/$DIR"
