#!/usr/bin/env python3
"""Makes the word lists of the Glas BG text frontend (ttsservice/src/main/assets/glas).

usage: glas-assets.py <bgmtts3 wheel>   (from https://huggingface.co/monydochev/bgmtts3)

Only reads data files of the wheel, runs nothing from it. Keep the frontend
(text/.../GlasFrontend.kt) and these lists on the same bgmtts3 version.
"""
import gzip
import sys
import zipfile
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "ttsservice/src/main/assets/glas"


def table(text: str, keep: int = 2) -> str:
    rows = (line.split("\t") for line in text.splitlines() if line and not line.startswith("#"))
    return "".join("\t".join(r[:keep]) + "\n" for r in rows if len(r) > 1)


def main() -> None:
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    with zipfile.ZipFile(sys.argv[1]) as z:
        def read(name: str) -> bytes:
            return z.read("bgmtts3/data/" + name)

        files = {
            "vocab.txt": read("vocab.txt").decode(),
            "en_bg.tsv": table(gzip.decompress(read("en_bg.tsv.gz")).decode()),
            "acronyms_bg.tsv": table(read("acronyms_bg.tsv").decode()),
            "acronyms_latin.tsv": table(read("acronyms_latin.tsv").decode()),
            "multi_stress.tsv": table(read("multi_stress.tsv").decode()),
            "schwa_final.txt": read("schwa_final.txt").decode(),
            "schwa_held.txt": read("schwa_held.txt").decode(),
            "symbols.json": read("symbols.json").decode(),
        }
    OUT.mkdir(parents=True, exist_ok=True)
    for name, text in files.items():
        (OUT / name).write_text(text, encoding="utf-8")
        print(f"{name}: {len(text.encode())} bytes")


if __name__ == "__main__":
    main()
