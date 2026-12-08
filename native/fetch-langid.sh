#!/usr/bin/env bash
# Fetch the fastText language identification model lid.176.ftz (CC BY-SA 3.0,
# https://fasttext.cc/docs/en/language-identification.html) into the engine assets,
# pinned by sha256. Never use lid218e (CC BY-NC).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/engine/src/main/assets/lid.176.ftz"
URL="https://dl.fbaipublicfiles.com/fasttext/supervised-models/lid.176.ftz"
SHA256="8f3472cfe8738a7b6099e8e999c3cbfae0dcd15696aac7d7738a8039db603e83"
if [ -f "$OUT" ] && echo "$SHA256  $OUT" | sha256sum -c --status; then
    echo "lid.176.ftz present"; exit 0
fi
mkdir -p "$(dirname "$OUT")"
curl -fsSL -o "$OUT.part" "$URL"
echo "$SHA256  $OUT.part" | sha256sum -c --status || { echo "lid.176.ftz: sha256 mismatch" >&2; rm -f "$OUT.part"; exit 1; }
mv "$OUT.part" "$OUT"
echo "lid.176.ftz fetched"
