"""Repack the tight SDF quads into padded slots on the coarsest mipmap grid."""

import json
from math import isqrt
from pathlib import Path
import sys

from PIL import Image


MAX_MIP_LEVEL = 4
ALIGNMENT = 1 << MAX_MIP_LEVEL


def align(size):
    return (size + ALIGNMENT - 1) // ALIGNMENT * ALIGNMENT


def repack(atlas, source):
    glyphs = []
    for glyph in atlas["glyphs"]:
        bounds = glyph.get("atlasBounds")
        if bounds is None:
            continue
        left, bottom = int(bounds["left"]), int(bounds["bottom"])
        right, top = int(bounds["right"] + 0.5), int(bounds["top"] + 0.5)
        bitmap = source.crop((left, source.height - top, right, source.height - bottom))
        # A full coarsest-level texel on each side keeps bilinear filtering inside the slot.
        glyphs.append((bounds, bitmap, align(bitmap.width) + 2 * ALIGNMENT,
                       align(bitmap.height) + 2 * ALIGNMENT))

    glyphs.sort(key=lambda glyph: (glyph[3], glyph[2]), reverse=True)
    area = sum(w * h for _, _, w, h in glyphs)
    width = align(max(isqrt(area - 1) + 1, max(w for _, _, w, _ in glyphs)))

    placements = []
    x = y = row_height = 0
    for bounds, bitmap, w, h in glyphs:
        if x + w > width:
            x = 0
            y += row_height
            row_height = 0
        placements.append((bounds, bitmap, x + ALIGNMENT, y + ALIGNMENT))
        x += w
        row_height = max(row_height, h)

    height = y + row_height
    output = Image.new("L", (width, height))
    for bounds, bitmap, left, bottom in placements:
        right, top = left + bitmap.width, bottom + bitmap.height
        output.paste(bitmap, (left, height - top))
        bounds.update(left=left + 0.5, bottom=bottom + 0.5, right=right - 0.5, top=top - 0.5)

    atlas["atlas"].update(width=width, height=height, maxMipLevel=MAX_MIP_LEVEL)
    return output


if __name__ == "__main__":
    directory = Path(sys.argv[1])
    metadata = directory / "atlas-128.json"
    image = directory / "atlas-128.png"
    atlas = json.loads(metadata.read_bytes())
    with Image.open(image) as source:
        output = repack(atlas, source)
    output.save(image, optimize=True)
    metadata.write_text(json.dumps(atlas, separators=(",", ":")) + "\n", encoding="utf-8")
