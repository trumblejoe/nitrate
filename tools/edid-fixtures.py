#!/usr/bin/env python3
"""Makes core's EDID test files from linuxhw/EDID (CC BY 4.0) entries.

  python3 tools/edid-fixtures.py <linuxhw-edid-checkout> <picks.tsv> <out-dir>

picks.tsv: one entry per line, tab-separated: file name, then the entry's path in the checkout
(Digital/<vendor>/<code>/<id>). For each, keeps the hex dump with every serial number zeroed (the
base block's bytes 12-15 and any serial-number descriptor's text; the base block's checksum
recomputed), and writes what edid-decode read from it (in the same file) to expected.json:
the display name, sound formats, PCM channels, DTS:X, TrueHD with Atmos, the HDMI address and
lip-sync latencies. EdidTest checks Nitrate's reader against those. An entry with a block whose
checksum doesn't add up is left out (Nitrate skips such blocks; edid-decode reads them anyway).
"""
import json
import os
import re
import sys

FORMAT_NAMES = {"AC-3": "ac3", "DTS": "dts", "DTS-HD": "dtshd", "Enhanced AC-3 (DD+)": "eac3", "MAT (MLP)": "truehd"}


def hex_of(text):
    part = text.split("edid-decode (hex):", 1)[1]
    b = []
    for line in part.splitlines():
        if line.startswith("---"):
            break
        if re.fullmatch(r"(\s*[0-9a-f]{2})+\s*", line):
            b += [int(x, 16) for x in line.split()]
        elif line.strip() == "" and len(b) >= 128 and len(b) >= 128 * (1 + b[126]):
            break
    return b[:128 * (1 + b[126])]


def decoded(text):
    """edid-decode's reading, from the first block's heading to its warnings or failures."""
    start = text.index("Block 0, Base EDID:")
    end = min([i for i in (text.find("\nWarnings:", start), text.find("\nFailures:", start), text.find("\nEDID conformity", start)) if i > 0] or [len(text)])
    return text[start:end]


def expected(text):
    d = decoded(text)
    name = re.search(r"Display Product Name: '([^']*)'", d)
    out = {"name": name.group(1).strip() if name else "", "formats": [], "pcmChannels": None, "dtsX": False,
           "truehdAtmos": False, "address": "", "videoLatencyMs": None, "audioLatencyMs": None,
           "speakers": [], "interlacedVideoLatencyMs": None, "interlacedAudioLatencyMs": None, "hdr": [], "hdrMaxNits": None,
           "rgbRangeSelectable": False}
    block = None
    hdr = set()
    for line in d.splitlines():
        if re.match(r"  \S", line):
            block = line.strip()
            if block.startswith("Vendor-Specific Video Data Block (Dolby)"):
                hdr.add("DOVI")
            if block.startswith("Vendor-Specific Video Data Block (HDR10+)"):
                hdr.add("HDR10Plus")
            continue
        t = line.strip()
        if block == "Speaker Allocation Data Block:" and " - " in t:
            short = t.split(" - ")[0]
            if short not in out["speakers"]:
                out["speakers"].append(short)
        if block == "HDR Static Metadata Data Block:":
            if t == "SMPTE ST2084":
                hdr.add("HDR10")
            if t == "Hybrid Log-Gamma":
                hdr.add("HLG")
            m = re.match(r"Desired content max luminance: (\d+) \(([\d.]+) cd/m\^2\)", t)
            # A raw 0 means "not given" (CTA-861.3); edid-decode still prints the formula's 50.
            if m and int(m.group(1)) != 0:
                out["hdrMaxNits"] = round(float(m.group(2)))
        if block == "Video Capability Data Block:" and t.startswith("RGB quantization: Selectable"):
            out["rgbRangeSelectable"] = True
    out["hdr"] = [k for k in ("HDR10", "HLG", "DOVI", "HDR10Plus") if k in hdr]
    formats = set()
    current = None
    in_audio = False
    for line in d.splitlines():
        if re.match(r"  \S", line):
            in_audio = line.strip() == "Audio Data Block:"
            current = None
            continue
        if in_audio and re.match(r"    \S", line):
            current = line.strip().rstrip(":")
            if current in FORMAT_NAMES:
                formats.add(FORMAT_NAMES[current])
            continue
        if in_audio and current:
            t = line.strip()
            m = re.match(r"Max channels: (\d+)", t)
            if m and current == "Linear PCM":
                out["pcmChannels"] = max(out["pcmChannels"] or 0, int(m.group(1)))
            if current == "Enhanced AC-3 (DD+)" and t == "Supports Joint Object Coding":
                formats.add("eac3joc")
            if current == "DTS-HD" and t == "Supports DTS:X":
                out["dtsX"] = True
            if current == "MAT (MLP)" and "object audio" in t:
                out["truehdAtmos"] = True
    out["formats"] = sorted(formats)
    m = re.search(r"Vendor-Specific Data Block \(HDMI\), OUI 00-0C-03:\n((?:    .*\n)*)", d)
    if m:
        a = re.search(r"Source physical address: (\S+)", m.group(1))
        out["address"] = a.group(1) if a else ""
        v = re.search(r"^    Video latency: (\d+) ms", m.group(1), re.M)
        au = re.search(r"^    Audio latency: (\d+) ms", m.group(1), re.M)
        out["videoLatencyMs"] = int(v.group(1)) if v else None
        out["audioLatencyMs"] = int(au.group(1)) if au else None
        iv = re.search(r"^    Interlaced video latency: (\d+) ms", m.group(1), re.M)
        ia = re.search(r"^    Interlaced audio latency: (\d+) ms", m.group(1), re.M)
        out["interlacedVideoLatencyMs"] = int(iv.group(1)) if iv else None
        out["interlacedAudioLatencyMs"] = int(ia.group(1)) if ia else None
    return out


def main(checkout, picks, out_dir):
    os.makedirs(out_dir, exist_ok=True)
    all_expected = {}
    sources = []
    for line in open(picks, encoding="utf-8"):
        if not line.strip():
            continue
        name, path = line.rstrip("\n").split("\t")[:2]
        text = open(os.path.join(checkout, path), encoding="utf-8", errors="replace").read()
        b = hex_of(text)
        if any(sum(b[i:i + 128]) % 256 for i in range(0, len(b), 128)):
            print(f"left out {name}: a block's checksum doesn't add up", file=sys.stderr)
            continue
        b[12:16] = [0, 0, 0, 0]
        for d in range(54, 126, 18):
            if b[d] == 0 and b[d + 1] == 0 and b[d + 3] == 0xFF:
                b[d + 5:d + 18] = [0x0A] + [0x20] * 12
        b[127] = (256 - sum(b[:127]) % 256) % 256
        with open(os.path.join(out_dir, name), "w") as f:
            for i in range(0, len(b), 16):
                f.write(" ".join("%02x" % x for x in b[i:i + 16]) + "\n")
        all_expected[name] = expected(text)
        sources.append((name, path))
    with open(os.path.join(out_dir, "expected.json"), "w") as f:
        json.dump(all_expected, f, indent=1, sort_keys=True)
        f.write("\n")
    with open(os.path.join(out_dir, "README.md"), "w") as f:
        f.write("# EDID test files\n\nReal EDIDs from receivers, soundbars and TVs, for `EdidTest`, from the\n"
                "[linuxhw/EDID](https://github.com/linuxhw/EDID) repository (collected by Linux users at\n"
                "linux-hardware.org), licensed [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).\n\n"
                "Changed from the originals: only the hex dump kept, each serial number zeroed (the base block's\n"
                "bytes 12-15 and any serial-number descriptor's text) and the base block's checksum recomputed.\n"
                "`expected.json` is what edid-decode read from each original (made by `tools/edid-fixtures.py`).\n\n"
                "| File | Source |\n|---|---|\n")
        for name, path in sources:
            f.write(f"| `{name}` | `{path}` |\n")
    print(f"{len(sources)} files")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
