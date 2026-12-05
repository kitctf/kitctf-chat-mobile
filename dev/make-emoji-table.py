#!/usr/bin/env python3
"""Writes app/src/main/assets/emoji.tsv from Mattermost's webapp/channels/src/utils/emoji.json.

Usage: dev/make-emoji-table.py <mattermost source>/webapp/channels/src/utils/emoji.json

Each line is `category<TAB>code points<TAB>names`, with the names separated by spaces. Skin tone variants
have an empty category: messages can use them, the picker doesn't list them.
"""
import json
import sys
from pathlib import Path

ORDER = ["smileys-emotion", "people-body", "animals-nature", "food-drink", "travel-places", "activities",
         "objects", "symbols", "flags"]

emojis = json.loads(Path(sys.argv[1]).read_text())
lines = []
for emoji in sorted(emojis, key=lambda e: ORDER.index(e["category"]) if e["category"] in ORDER else len(ORDER)):
    if emoji["category"] not in ORDER or not emoji.get("unified"):
        continue
    names = " ".join(emoji["short_names"])
    lines.append(f"{emoji['category']}\t{emoji['unified']}\t{names}")
    for tone, variation in (emoji.get("skin_variations") or {}).items():
        suffix = {"1F3FB": "light_skin_tone", "1F3FC": "medium_light_skin_tone", "1F3FD": "medium_skin_tone",
                  "1F3FE": "medium_dark_skin_tone", "1F3FF": "dark_skin_tone"}.get(tone)
        if suffix is None or "-" in tone:
            continue
        variant = " ".join(f"{name}_{suffix}" for name in emoji["short_names"])
        lines.append(f"\t{variation['unified']}\t{variant}")

out = Path(__file__).resolve().parent.parent / "app/src/main/assets/emoji.tsv"
out.write_text("\n".join(lines) + "\n")
print(f"{len(lines)} emojis written to {out}")
