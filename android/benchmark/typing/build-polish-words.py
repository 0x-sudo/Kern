#!/usr/bin/env python3
"""Build the suggestion-only Polish asset from pinned inputs in the Android licence notice.

Usage: python3 build-polish-words.py parla.tgz poli.gz blocked.txt
"""

from collections import Counter
from hashlib import sha256
from html import unescape
from pathlib import Path
import gzip
import re
import sys
import tarfile
import unicodedata

ASSETS = Path(__file__).resolve().parents[2] / "app/src/main/assets"
INPUTS = (
    "66739847c4454e21d524755cea17e41dd923c78cdefe03b6775e9f10720ba957",
    "2b1f07224c434c8710def382d497cf8221d5764e8d683d2ad34242810ab72746",
    "98cf824e3692255645c5a72d5913f26fd4f20930f725683b4c96bb312ca5d9b3",
)
WORD = re.compile(r"[a-ząćęłńóśźż]{1,32}")
TOKEN = re.compile(r"\w+")
SEGMENT = re.compile(r"<seg\b[^>]*>(.*?)</seg>", re.S)
TAGS = re.compile(r"<[^>]*>")
BASES = str.maketrans("ąćęłńóśźż", "acelnoszz")
# Everyday spellings that parliamentary speeches use too rarely or miss.
EVERYDAY = ("postować", "postuje", "postuję", "postujesz", "postują", "żółw", "żółwia")


def nfc(text):
    return unicodedata.normalize("NFC", text)


def checked(path, expected):
    digest = sha256()
    with open(path, "rb") as source:
        for block in iter(lambda: source.read(1 << 20), b""):
            digest.update(block)
    if digest.hexdigest() != expected:
        raise SystemExit(f"{path}: unexpected SHA-256")
    return Path(path)


def counts(path):
    result = Counter()
    with tarfile.open(path) as archive:
        for entry in archive:
            if entry.isfile() and re.fullmatch(
                r"ParlaMint-PL\.TEI/\d{4}/ParlaMint-PL_.+\.xml", entry.name
            ):
                with archive.extractfile(entry) as source:
                    text = source.read().decode("utf-8")
                for body in SEGMENT.findall(text):
                    result.update(
                        TOKEN.findall(nfc(unescape(TAGS.sub(" ", body))).lower())
                    )
    return result


def build(parla, poli, blocked):
    with gzip.open(poli, "rt", encoding="utf-8") as source:
        spellings = {
            nfc(line.split("\t", 1)[0]) for line in source if not line.startswith("#")
        }
    restricted = {
        nfc(word).lower().translate(BASES)
        for word in blocked.read_text(encoding="utf-8").splitlines()
        if WORD.fullmatch(nfc(word).lower())
    }
    for line in (
        (ASSETS / "typing/never-suggest.tsv").read_text(encoding="utf-8").splitlines()
    ):
        if line.startswith("*\t"):
            restricted.add(line.rsplit("\t", 1)[1].translate(BASES))
    # Include common inflections of these Polish terms as well as LDNOOBW's exact entries.
    stems = (
        "chuj",
        "debil",
        "dupk",
        "gown",
        "kurw",
        "pierdol",
        "pojeb",
        "skurw",
    )
    by_frequency = sorted(counts(parla).items(), key=lambda pair: (-pair[1], pair[0]))
    top = {}
    result = []
    for word, count in by_frequency:
        if count < 2 or word not in spellings or not WORD.fullmatch(word):
            continue
        key = word.translate(BASES)
        if key in restricted or key.startswith(stems):
            continue
        marks = sum(a != b for a, b in zip(word, key))
        highest_count, highest_marks = top.setdefault(key, (count, marks))
        if highest_count >= 20 * count and highest_marks > marks:
            continue
        result.append(word)
        if len(result) == 32_768:
            break
    ranked = set(result)
    additions = [word for word in EVERYDAY if word not in ranked]
    result = result[: 32_768 - len(additions)] + additions
    if len(result) != 32_768:
        raise SystemExit(f"Only {len(result)} eligible words")
    output = ASSETS / "polish/words.txt"
    output.parent.mkdir(exist_ok=True)
    output.write_text("\n".join(result) + "\n", encoding="utf-8")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        raise SystemExit(__doc__)
    build(*(checked(path, digest) for path, digest in zip(sys.argv[1:], INPUTS)))
