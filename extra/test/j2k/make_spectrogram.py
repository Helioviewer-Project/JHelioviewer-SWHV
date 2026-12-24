#!/usr/bin/env python3
"""Write extra/test/data/spectrogram.jp2, the input of SpectrogramTest: a lossless Callisto-like day.

Needs Pillow with OpenJPEG. The pixels, palette and metadata follow simple rules which the test repeats.
"""

import io
from pathlib import Path
import struct

import numpy as np
from PIL import Image


WIDTH, HEIGHT = 1999, 97
XML = """<?xml version="1.0"?><meta><fits><TELESCOP>CALLISTO</TELESCOP><DATE-OBS>2026-03-01T00:00:00</DATE-OBS>\
<DATE-END>2026-03-02T00:00:00</DATE-END><STARTFRQ>20.5</STARTFRQ><END-FREQ>400.25</END-FREQ></fits></meta>"""


def box(kind, body):
    return struct.pack(">I4s", len(body) + 8, kind) + body


y, x = np.indices((HEIGHT, WIDTH))
pixels = ((x >> 2) + 2 * y + (x * y >> 7)) & 255
stream = io.BytesIO()
Image.fromarray(pixels.astype(np.uint8)).save(stream, "JPEG2000", no_jp2=True, irreversible=False, num_resolutions=6)
palette = b"".join(bytes((i, 255 - i, i // 2)) for i in range(256))
header = box(b"ihdr", struct.pack(">IIHBBBB", HEIGHT, WIDTH, 1, 7, 7, 0, 0))
header += box(b"colr", bytes((1, 0, 0)) + struct.pack(">I", 16))
header += box(b"pclr", struct.pack(">HB", 256, 3) + bytes((7, 7, 7)) + palette)
header += box(b"cmap", b"".join(struct.pack(">HBB", 0, 1, column) for column in range(3)))
Path(__file__).resolve().parents[1].joinpath("data/spectrogram.jp2").write_bytes(
    box(b"jP  ", b"\r\n\x87\n") + box(b"ftyp", b"jp2 \0\0\0\0jp2 ") + box(b"jp2h", header) +
    box(b"xml ", XML.encode()) + box(b"jp2c", stream.getvalue()))
