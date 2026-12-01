# EDID test files

Real EDIDs from receivers, soundbars and TVs, for `EdidTest`, from the
[linuxhw/EDID](https://github.com/linuxhw/EDID) repository (collected by Linux users at
linux-hardware.org), licensed [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

Changed from the originals: only the hex dump kept, each serial number zeroed (the base block's
bytes 12-15 and any serial-number descriptor's text) and the base block's checksum recomputed.
`expected.json` is what edid-decode read from each original (made by `tools/edid-fixtures.py`).

| File | Source |
|---|---|
| `denon-avr-don0078-2023.hex` | `Digital/DENON/DON0078/1268BD270C2A` |
| `denon-avr-don0079-2023.hex` | `Digital/DENON/DON0079/03823597E47D` |
| `denon-avr-don007a-2023.hex` | `Digital/DENON/DON007A/204AA8B50815` |
| `denon-avr-don0074-2022.hex` | `Digital/DENON/DON0074/6BBAF8CC17E8` |
| `denon-avr-don0075-2022.hex` | `Digital/DENON/DON0075/BD5FDF44B861` |
| `denon-avr-don0076-2022.hex` | `Digital/DENON/DON0076/AE8108C2B5E8` |
| `marantz-avr-mji005a-2023.hex` | `Digital/Marantz/MJI005A/56FE25E41BD0` |
| `marantz-avr-mji0058-2022.hex` | `Digital/Marantz/MJI0058/E1D7FD3E2BA3` |
| `marantz-avr-mji0059-2022.hex` | `Digital/Marantz/MJI0059/FD27F2D2B6C1` |
| `marantz-avr-mji004e-2020.hex` | `Digital/Marantz/MJI004E/1E013F24F7E8` |
| `yamaha-rx-v6a-ymh3205-2020.hex` | `Digital/Yamaha/YMH3205/84B0DC00FB36` |
| `yamaha-rx-v385-ymh31ec-2018.hex` | `Digital/Yamaha/YMH31EC/50FA264289E2` |
| `yamaha-htr-3072-ymh31ed-2018.hex` | `Digital/Yamaha/YMH31ED/0349991B16C0` |
| `yamaha-tsr-7850-ymh3201-2018.hex` | `Digital/Yamaha/YMH3201/4093CE85E9F2` |
| `yamaha-rx-v483-ymh31dd-2017.hex` | `Digital/Yamaha/YMH31DD/043A1B729314` |
| `onkyo-av-receiver-onk1457-2021.hex` | `Digital/Onkyo/ONK1457/EEF823956BBE` |
| `onkyo-av-receiver-onk1460-2021.hex` | `Digital/Onkyo/ONK1460/5724A101EF67` |
| `onkyo-av-receiver-onk1461-2021.hex` | `Digital/Onkyo/ONK1461/16903A18ECC3` |
| `onkyo-av-receiver-onk1486-2021.hex` | `Digital/Onkyo/ONK1486/32CCFAD9F2EB` |
| `pioneer-av-receiver-pio1487-2021.hex` | `Digital/Pioneer/PIO1487/F5F933BC0BA6` |
| `pioneer-tv-pio2019-2021.hex` | `Digital/Pioneer/PIO2019/1CB40CD7996A` |
| `pioneer-av-receiver-pio1257-2018.hex` | `Digital/Pioneer/PIO1257/6DE82A1A1AD6` |
| `sony-tv-sny0745-2022.hex` | `Digital/Sony/SNY0745/893D291CECD5` |
| `sony-tv-30-sny6007-2022.hex` | `Digital/Sony/SNY6007/18C18ECB30C5` |
| `sony-tv-30-sny6807-2022.hex` | `Digital/Sony/SNY6807/51CAE1267125` |
| `sony-tv-30-sny0406-2021.hex` | `Digital/Sony/SNY0406/8F6E66E1C454` |
| `sony-tv-30-sny7105-2021.hex` | `Digital/Sony/SNY7105/1C9A81D78E2A` |
| `sony-tv-30-sny8206-2021.hex` | `Digital/Sony/SNY8206/3A7FC95FCBB5` |
| `samsung-qn90d-sam74fa-2024.hex` | `Digital/Samsung/SAM74FA/9C0CB80C00A5` |
| `samsung-qn90d-sam756f-2024.hex` | `Digital/Samsung/SAM756F/96D8EDC4E9C7` |
| `samsung-qcq90-sam733e-2023.hex` | `Digital/Samsung/SAM733E/06F40180A66D` |
| `samsung-qcq90-sam733f-2023.hex` | `Digital/Samsung/SAM733F/319DC1FF9195` |
| `goldstar-lg-tv-sscr2-gsm83cd-2025.hex` | `Digital/Goldstar/GSM83CD/236CD65C4FE2` |
| `goldstar-lg-tv-sscr2-gsm0001-2024.hex` | `Digital/Goldstar/GSM0001/052E174864E2` |
| `goldstar-lg-tv-sscr2-gsm8284-2024.hex` | `Digital/Goldstar/GSM8284/4500CBC07391` |
| `goldstar-lg-tv-sscr2-gsm82c5-2024.hex` | `Digital/Goldstar/GSM82C5/0FC8FCECAE1E` |
| `goldstar-lg-tv-sscr2-gsm82cd-2024.hex` | `Digital/Goldstar/GSM82CD/02D1B66CE12A` |
| `goldstar-lg-tv-sscr2-gsm8184-2023.hex` | `Digital/Goldstar/GSM8184/0921BEC26478` |
| `vizio-v4k55c-0801-viz0201-2024.hex` | `Digital/Vizio/VIZ0201/822783D519D7` |
| `vizio-vqd43m-0801-viz0401-2024.hex` | `Digital/Vizio/VIZ0401/CDF2BED868EB` |
| `vizio-v4k55m-0804-viz0504-2024.hex` | `Digital/Vizio/VIZ0504/1253E744C5F5` |
| `vizio-v4k75m-0810-viz0610-2024.hex` | `Digital/Vizio/VIZ0610/6AD4F7488759` |
| `tcl-25g64-tcl1003-2025.hex` | `Digital/TCL/TCL1003/822F2942CABD` |
| `tcl-43s451-tcl0000-2024.hex` | `Digital/TCL/TCL0000/0067660D05BD` |
| `hisense-tv-his0000-2020.hex` | `Digital/Hisense/HIS0000/50DD1BB62E20` |
| `panasonic-tv-monitor-mei0030-2023.hex` | `Digital/Panasonic/MEI0030/E6F19AF28001` |
| `panasonic-tv-meia296-2023.hex` | `Digital/Panasonic/MEIA296/12A3BDBD116A` |
| `philips-uhdtv-phl228d-2025.hex` | `Digital/Philips/PHL228D/115ACF351B24` |
| `philips-uhdtv-phl138d-2024.hex` | `Digital/Philips/PHL138D/BACB6EAF1493` |
| `roku-55u6-rku0000-2026.hex` | `Digital/Roku/RKU0000/D52CD2A336A5` |
| `roku-tv-rku0870-2025.hex` | `Digital/Roku/RKU0870/E62765167D33` |
| `sharp-hdmi-shp1196-2019.hex` | `Digital/Sharp/SHP1196/7504D55EB631` |
| `toshiba-50uhd-lcd-tv-tsb3700-2024.hex` | `Digital/Toshiba/TSB3700/2F04628202C1` |
| `lg-tv-2024.hex` | `Digital/Goldstar/GSM0001/052E174864E2` |
| `lg-tv-sscr2-atmos.hex` | `Digital/Samsung/LGE0000/12260B0502DF` |
| `denon-avrhd.hex` | `Digital/DENON/DON004E/83072360D39D` |
| `denon-avr.hex` | `Digital/DENON/DON004C/8270BDA0552D` |
| `yamaha-yas-207.hex` | `Digital/Yamaha/YMH3321/64CE004FC816` |
