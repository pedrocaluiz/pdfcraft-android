# Bundled offline dictionaries

PdfCraft for Android includes 54,095 English headwords from the Simple English
edition of Wiktionary and 104,012 Portuguese headwords from the Portuguese
edition. The application embeds the catalogues and credits each Wiktionary
article with its URL. The article history records the contributors.

The two catalogues adapt the structured data produced by Kaikki through Tatu
Ylonen's Wiktextract. The data is redistributed under [Creative Commons
Attribution-ShareAlike 4.0 International](CC-BY-SA-4.0.txt). [Kaikki raw data
downloads](https://kaikki.org/dictionary/rawdata.html), [Wikimedia reuse and
attribution terms](https://foundation.wikimedia.org/wiki/Policy:Terms_of_Use#7._Licensing_of_Content).

## Regeneration

The input archives were fetched on 2026-11-25 and had `Last-Modified` dates of
2026-10-30. Kaikki refreshes the download URLs regularly. Regenerating this
revision requires copies of the archives with the exact SHA-256 digests below.

| Edition | Original Kaikki archive | SHA-256 |
|---|---|---|
| Simple English | [simple-extract.jsonl.gz](https://kaikki.org/dictionary/downloads/simple/simple-extract.jsonl.gz) | `79afd871e342db3b87c3f2044ed21efa312e4c4ee006814b57c4cf4536ef70a1` |
| Portuguese | [pt-extract.jsonl.gz](https://kaikki.org/dictionary/downloads/pt/pt-extract.jsonl.gz) | `26b244e5b25629e9a88cf926813e6987289fa61e8b8a2faa68aef78ed6efaaa6` |

Run the generator with Python 3.11 or newer and the directory containing both
archives. It verifies their digests before writing either catalogue. The
checked-in catalogues were generated with Python 3.14.7 and Unicode 16.0.0.

```sh
python3 apps/pdfcraft-android/dictionary/generate.py /path/to/archives
```

The generator selects entries whose language matches their edition and keeps
up to four distinct, nonempty glosses per headword. It omits Portuguese verb
senses that only identify a conjugated form. It normalizes lookup keys to NFC,
adds lowercase aliases, and collapses whitespace within glosses. Each TSV row
contains the lookup key, the URL-encoded original page title and the glosses.
The rows are sorted by lookup key for binary search over the embedded data.
