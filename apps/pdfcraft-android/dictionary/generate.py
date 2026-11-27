"""Generate the bundled dictionary from the pinned Kaikki JSONL archives."""

import argparse
import gzip
import hashlib
import json
from pathlib import Path
import unicodedata
from urllib.parse import quote


ARCHIVES = {
    "en": (
        "simple-extract.jsonl.gz",
        "79afd871e342db3b87c3f2044ed21efa312e4c4ee006814b57c4cf4536ef70a1",
    ),
    "pt": (
        "pt-extract.jsonl.gz",
        "26b244e5b25629e9a88cf926813e6987289fa61e8b8a2faa68aef78ed6efaaa6",
    ),
}
MAX_GLOSSES = 4


def read_headwords(archive, language):
    headwords = {}
    with gzip.open(archive, "rt", encoding="utf-8") as source:
        for line in source:
            entry = json.loads(line)
            if entry.get("lang_code") != language:
                continue
            word = entry["word"]
            if not any(character.isalnum() for character in word):
                continue
            if "\t" in word or "\n" in word or "\r" in word:
                continue
            for sense in entry.get("senses", []):
                # There are hundreds of thousands of Portuguese conjugation entries.
                # Keep verb meanings and nominal inflections within the bundled edition.
                if language == "pt" and entry.get("pos") == "verb" and sense.get("form_of"):
                    continue
                for text in sense.get("glosses", []):
                    gloss = " ".join(text.split())
                    if not gloss:
                        continue
                    glosses = headwords.setdefault(word, [])
                    if len(glosses) < MAX_GLOSSES and gloss not in glosses:
                        glosses.append(gloss)
    return headwords


def write_catalogue(headwords, target):
    # Prefer the exact spelling when it exists. Give other spellings a lowercase
    # alias so a selected word in all-caps can still find its source entry.
    rows = {unicodedata.normalize("NFC", word): word for word in sorted(headwords)}
    for key, word in sorted(rows.items()):
        rows.setdefault(unicodedata.normalize("NFC", key.lower()), word)

    with target.open("w", encoding="utf-8", newline="\n") as output:
        for key, word in sorted(rows.items()):
            page = quote(word.replace(" ", "_"), safe="")
            output.write("\t".join([key, page, *headwords[word]]) + "\n")
    print(f"{target.name}: {len(headwords):,} headwords, {len(rows):,} lookup keys")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", type=Path, help="directory containing the two pinned Kaikki archives")
    parser.add_argument("--output", type=Path, default=Path(__file__).resolve().parent)
    args = parser.parse_args()

    for filename, expected in ARCHIVES.values():
        archive = args.archives / filename
        with archive.open("rb") as source:
            actual = hashlib.file_digest(source, "sha256").hexdigest()
        if actual != expected:
            parser.error(f"{filename} SHA-256 is {actual}; expected {expected}")

    for language, (filename, _) in ARCHIVES.items():
        entries = read_headwords(args.archives / filename, language)
        write_catalogue(entries, args.output / f"{language}.tsv")


if __name__ == "__main__":
    main()
