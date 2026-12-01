# EDID test files

Real EDIDs from TVs, receivers and a soundbar, for `EdidTest`, from the
[linuxhw/EDID](https://github.com/linuxhw/EDID) repository (collected by Linux users at
linux-hardware.org), licensed [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

Changed from the originals: only the hex dump kept (one per file, the base block and its
extensions), each serial number zeroed (the base block's bytes 12–15 and any serial-number
descriptor's text), and the base block's checksum recomputed.

| File | Source |
|---|---|
| `lg-tv-2024.hex` | `Digital/Goldstar/GSM0001/052E174864E2` |
| `lg-tv-sscr2-atmos.hex` | `Digital/Samsung/LGE0000/12260B0502DF` |
| `denon-avrhd.hex` | `Digital/DENON/DON004E/83072360D39D` |
| `denon-avr.hex` | `Digital/DENON/DON004C/8270BDA0552D` |
| `yamaha-yas-207.hex` | `Digital/Yamaha/YMH3321/64CE004FC816` |
