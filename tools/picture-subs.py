#!/usr/bin/env python3
"""Writes a PGS (Blu-ray) subtitle stream (.sup) for the playback test's subtitle clip.

FFmpeg can't draw words into picture subtitles (it encodes text to text and pictures to
pictures only), so this draws each cue's words with a small built-in block font and writes
them as PGS display sets: shown at the cue's start, cleared at its end. The generator then
muxes it as the PGS track and has FFmpeg turn it into the VobSub (DVD) track, picture to picture.

Usage: picture-subs.py OUT.sup WIDTH HEIGHT START_MS END_MS TEXT [START_MS END_MS TEXT ...]
Standard library only.
"""
import struct
import sys

# 5x7 block font: just the letters and digits the clips use.
FONT = {
    " ": ["00000"] * 7,
    "0": ["01110", "10001", "10011", "10101", "11001", "10001", "01110"],
    "1": ["00100", "01100", "00100", "00100", "00100", "00100", "01110"],
    "2": ["01110", "10001", "00001", "00010", "00100", "01000", "11111"],
    "3": ["11110", "00001", "00001", "01110", "00001", "00001", "11110"],
    "A": ["01110", "10001", "10001", "11111", "10001", "10001", "10001"],
    "B": ["11110", "10001", "10001", "11110", "10001", "10001", "11110"],
    "C": ["01111", "10000", "10000", "10000", "10000", "10000", "01111"],
    "D": ["11110", "10001", "10001", "10001", "10001", "10001", "11110"],
    "E": ["11111", "10000", "10000", "11110", "10000", "10000", "11111"],
    "G": ["01111", "10000", "10000", "10011", "10001", "10001", "01111"],
    "I": ["01110", "00100", "00100", "00100", "00100", "00100", "01110"],
    "N": ["10001", "11001", "10101", "10011", "10001", "10001", "10001"],
    "O": ["01110", "10001", "10001", "10001", "10001", "10001", "01110"],
    "P": ["11110", "10001", "10001", "11110", "10000", "10000", "10000"],
    "S": ["01111", "10000", "10000", "01110", "00001", "00001", "11110"],
    "T": ["11111", "00100", "00100", "00100", "00100", "00100", "00100"],
    "U": ["10001", "10001", "10001", "10001", "10001", "10001", "01110"],
    "V": ["10001", "10001", "10001", "10001", "10001", "01010", "00100"],
}
SCALE = 6
PAD = SCALE * 2


def draw(text):
    """The words as rows of palette indexes: 0 clear, 1 white, 2 a black outline box."""
    text = text.upper()
    w = len(text) * 6 * SCALE - SCALE + 2 * PAD
    h = 7 * SCALE + 2 * PAD
    rows = [[2] * w for _ in range(h)]
    for i, ch in enumerate(text):
        glyph = FONT[ch]
        for gy, line in enumerate(glyph):
            for gx, bit in enumerate(line):
                if bit == "1":
                    for dy in range(SCALE):
                        for dx in range(SCALE):
                            rows[PAD + gy * SCALE + dy][PAD + (i * 6 + gx) * SCALE + dx] = 1
    return w, h, rows


def rle(rows):
    """PGS run-length coding, line by line."""
    out = bytearray()
    for row in rows:
        x = 0
        while x < len(row):
            c = row[x]
            n = 1
            while x + n < len(row) and row[x + n] == c and n < 16383:
                n += 1
            if c != 0 and n < 3:
                out += bytes([c]) * n
            elif c == 0:
                out += bytes([0, n]) if n < 64 else bytes([0, 0x40 | (n >> 8), n & 0xFF])
            else:
                out += bytes([0, 0x80 | n, c]) if n < 64 else bytes([0, 0xC0 | (n >> 8), n & 0xFF, c])
            x += n
        out += b"\x00\x00"
    return bytes(out)


def segment(pts, kind, data):
    return b"PG" + struct.pack(">IIBH", pts, 0, kind, len(data)) + data


def display_set(number, pts_ms, width, height, cue):
    pts = pts_ms * 90
    if cue is None:  # cleared: no objects
        pcs = struct.pack(">HHBHBBBB", width, height, 0x10, number, 0x00, 0, 0, 0)
        wds = struct.pack(">BBHHHH", 1, 0, 0, 0, width, height)
        return segment(pts, 0x16, pcs) + segment(pts, 0x17, wds) + segment(pts, 0x80, b"")
    w, h, rows = cue
    x, y = (width - w) // 2, height - h - height // 12
    pcs = struct.pack(">HHBHBBBB", width, height, 0x10, number, 0x80, 0, 0, 1) + struct.pack(">HBBHH", 0, 0, 0, x, y)
    wds = struct.pack(">BBHHHH", 1, 0, x, y, w, h)
    # Y, Cr, Cb, alpha (BT.709 limited range): 0 clear, 1 white, 2 black.
    pds = struct.pack(">BB", 0, 0) + bytes([0, 16, 128, 128, 0, 1, 235, 128, 128, 255, 2, 16, 128, 128, 255])
    data = rle(rows)
    ods = struct.pack(">HBB", 0, 0, 0xC0) + (len(data) + 4).to_bytes(3, "big") + struct.pack(">HH", w, h) + data
    return segment(pts, 0x16, pcs) + segment(pts, 0x17, wds) + segment(pts, 0x14, pds) + segment(pts, 0x15, ods) + segment(pts, 0x80, b"")


def main():
    out, width, height, *rest = sys.argv[1:]
    width, height = int(width), int(height)
    cues = [(int(rest[i]), int(rest[i + 1]), rest[i + 2]) for i in range(0, len(rest), 3)]
    data = bytearray()
    number = 0
    for start, end, text in cues:
        data += display_set(number, start, width, height, draw(text))
        data += display_set(number + 1, end, width, height, None)
        number += 2
    with open(out, "wb") as f:
        f.write(data)


if __name__ == "__main__":
    main()
