#!/usr/bin/env python3
"""
Adds HDR10+ dynamic metadata (SMPTE ST 2094-40, application 4, as an ITU-T T.35 registered user
data SEI: country 0xB5, provider 0x003C, oriented code 0x0001) in front of every picture of an HEVC
Annex B stream, for the audio sync check's HDR10+ clip (tools/generate-sync-clips.sh). One window,
a 1000-nit target, a fixed scene description; no tone-mapping curve (the TV's own is used).

Usage: hdr10plus-sei.py in.hevc out.hevc
"""
import sys


class Bits:
    def __init__(self):
        self.bits = []

    def put(self, value, n):
        for i in range(n - 1, -1, -1):
            self.bits.append((value >> i) & 1)

    def bytes(self):
        out = bytearray()
        bits = self.bits + [0] * (-len(self.bits) % 8)
        for i in range(0, len(bits), 8):
            b = 0
            for bit in bits[i:i + 8]:
                b = (b << 1) | bit
            out.append(b)
        return bytes(out)


def st2094_40():
    """The T.35 payload: provider codes, then ST 2094-40's fields for one window."""
    b = Bits()
    b.put(0xB5, 8)      # itu_t_t35_country_code: United States
    b.put(0x003C, 16)   # itu_t_t35_terminal_provider_code: Samsung
    b.put(0x0001, 16)   # terminal_provider_oriented_code
    b.put(4, 8)         # application_identifier
    b.put(1, 8)         # application_version
    b.put(1, 2)         # num_windows
    b.put(1000, 27)     # targeted_system_display_maximum_luminance (cd/m²)
    b.put(0, 1)         # targeted_system_display_actual_peak_luminance_flag
    for _ in range(3):
        b.put(10000, 17)  # maxscl R, G, B (0.1 cd/m²: 1000 nits, the flash)
    b.put(100, 17)      # average_maxrgb (mostly black)
    percentages = [1, 5, 10, 25, 50, 75, 90, 95, 99]
    b.put(len(percentages), 4)
    for p in percentages:
        b.put(p, 7)
        b.put(10000 if p >= 95 else 50, 17)
    b.put(0, 10)        # fraction_bright_pixels
    b.put(0, 1)         # mastering_display_actual_peak_luminance_flag
    b.put(0, 1)         # tone_mapping_flag
    b.put(0, 1)         # color_saturation_mapping_flag
    return b.bytes()


def escape(rbsp):
    """Emulation prevention: no 0x000000–0x000003 inside a NAL unit."""
    out = bytearray()
    zeros = 0
    for byte in rbsp:
        if zeros >= 2 and byte <= 3:
            out.append(3)
            zeros = 0
        out.append(byte)
        zeros = zeros + 1 if byte == 0 else 0
    return bytes(out)


def sei_nal():
    payload = st2094_40()
    body = bytearray([4])  # payloadType: user_data_registered_itu_t_t35
    size = len(payload)
    while size >= 255:
        body.append(255)
        size -= 255
    body.append(size)
    body += payload
    body.append(0x80)      # rbsp_trailing_bits
    # NAL header: prefix SEI (39), layer 0, temporal id 1.
    return b"\x00\x00\x00\x01" + bytes([39 << 1, 1]) + escape(bytes(body))


def nal_units(data):
    """(start, end) of each NAL unit's bytes after its start code."""
    starts = []
    i = 0
    while True:
        i = data.find(b"\x00\x00\x01", i)
        if i < 0:
            break
        starts.append(i + 3)
        i += 3
    for k, s in enumerate(starts):
        end = starts[k + 1] - 3 if k + 1 < len(starts) else len(data)
        # A four-byte start code leaves a zero at the end of the one before.
        while k + 1 < len(starts) and end > s and data[end - 1] == 0:
            end -= 1
        yield s, end


def main(src, dst):
    data = open(src, "rb").read()
    sei = sei_nal()
    out = bytearray()
    pictures = 0
    for s, e in nal_units(data):
        nal_type = (data[s] >> 1) & 0x3F
        # The first slice of each picture (a VCL NAL whose first_slice_segment_in_pic_flag is set):
        # the metadata goes just before it, after the parameter sets and other prefix SEI.
        if nal_type < 32 and data[s + 2] & 0x80:
            out += sei
            pictures += 1
        out += b"\x00\x00\x00\x01" + data[s:e]
    open(dst, "wb").write(out)
    print(f"HDR10+ metadata on {pictures} pictures")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
