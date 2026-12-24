package dev.nitrate.core

/** A component Nitrate ships, its licence, and where its source is. */
data class OpenSourceComponent(
    val name: String,
    val license: String,
    /** The licence's full text, by file name under the app's `licenses/` assets. */
    val licenseText: String,
    val url: String,
    val note: String? = null,
)

/** What's inside Nitrate that others wrote, for the Open-source licences page. */
object OpenSource {
    private const val APACHE = "Apache License 2.0"

    val components = listOf(
        OpenSourceComponent(
            "FFmpeg", "GNU LGPL 2.1 or later", "LGPL-2.1.txt", "https://ffmpeg.org",
            note = "Decodes DTS, Dolby TrueHD, Dolby Digital (Plus), ALAC, MPEG audio (MP1, MP2, MP3) and Opus with more than two channels, and H.264 (including 10-bit), MPEG-2, " +
                "MPEG-4 Part 2, VC-1, VP9 and (through dav1d) AV1 video up to 1080p, when the device cannot; and encodes processed audio to Dolby Digital " +
                "(its AC-3 encoder) where that is chosen. Built from FFmpeg release/6.0 with only " +
                "those decoders and that encoder (plus libswscale and libswresample) and nothing GPL or non-free, and with Nitrate's own changes, " +
                "under the same licence, that decode VC-1 on several threads and 10-bit H.264 faster on ARM (ffmpeg-decoder/patches); it is a separate library " +
                "(libffmpegJNI.so) the app loads at run time. Source: https://ffmpeg.org/download.html; build script and " +
                "options: tools/build-ffmpeg.sh in https://github.com/trumblejoe/nitrate.",
        ),
        OpenSourceComponent(
            "dav1d", "BSD 2-Clause License", "BSD-2-dav1d.txt", "https://code.videolan.org/videolan/dav1d",
            note = "AV1 decoding for Nitrate's software video decoder on devices without AV1 hardware. dav1d 1.5.1, " +
                "built static into libffmpegJNI.so; build script: tools/build-ffmpeg.sh in https://github.com/trumblejoe/nitrate.",
        ),
        OpenSourceComponent(
            "libass", "ISC License", "ISC-libass.txt", "https://github.com/libass/libass",
            note = "Draws styled (ASS/SSA) subtitles with their own fonts, colours and positions, in a layer over the " +
                "picture. libass 0.17.3 in a separate library (libassJNI.so) with FreeType, HarfBuzz and FriBidi; " +
                "build script and options: tools/build-libass.sh in https://github.com/trumblejoe/nitrate.",
        ),
        OpenSourceComponent(
            "FreeType", "FreeType License (FTL)", "FTL.txt", "https://freetype.org",
            note = "Portions of this software are copyright © The FreeType Project (www.freetype.org). All rights reserved. " +
                "Used by libass to draw subtitle fonts.",
        ),
        OpenSourceComponent(
            "Noto Sans", "SIL Open Font License 1.1", "OFL-notosans.txt", "https://github.com/notofonts/latin-greek-cyrillic",
            note = "Typeface for smart subtitle styling (regular and italic), unchanged.",
        ),
        OpenSourceComponent(
            "SCOWL", "SCOWL licence (permissive, MIT-style)", "SCOWL.txt", "http://wordlist.aspell.net",
            note = "The English word list for spell checking scripts: SCOWL 2020.12.07, size 60, American and British spellings " +
                "with their names, contractions and abbreviations, possessives removed and the most common words first; checked on the device.",
        ),
        OpenSourceComponent(
            "Noto Serif", "SIL Open Font License 1.1", "OFL-notoserif.txt", "https://github.com/notofonts/latin-greek-cyrillic",
            note = "Typeface for smart subtitle styling (regular and italic), unchanged.",
        ),
        OpenSourceComponent(
            "EB Garamond", "SIL Open Font License 1.1", "OFL-ebgaramond.txt", "https://github.com/octaviopardo/EBGaramond12",
            note = "Typeface for smart subtitle styling (regular and italic), unchanged.",
        ),
        OpenSourceComponent(
            "Exo 2", "SIL Open Font License 1.1", "OFL-exo2.txt", "https://github.com/googlefonts/Exo-2.0",
            note = "Typeface for smart subtitle styling (regular and italic), unchanged.",
        ),
        OpenSourceComponent(
            "Nunito", "SIL Open Font License 1.1", "OFL-nunito.txt", "https://github.com/googlefonts/nunito",
            note = "Typeface for smart subtitle styling (regular and italic) and the Soft theme (variable), unchanged.",
        ),
        OpenSourceComponent(
            "Inter", "SIL Open Font License 1.1", "OFL-inter.txt", "https://github.com/rsms/inter",
            note = "Typeface of the Glass, Marquee, Editorial and Paper themes (variable), unchanged.",
        ),
        OpenSourceComponent(
            "Space Grotesk", "SIL Open Font License 1.1", "OFL-spacegrotesk.txt", "https://github.com/floriankarsten/space-grotesk",
            note = "Title and label typeface of the Editorial theme (variable), unchanged.",
        ),
        OpenSourceComponent(
            "Newsreader", "SIL Open Font License 1.1", "OFL-newsreader.txt", "https://github.com/productiontype/Newsreader",
            note = "Title typeface of the Paper theme (variable), unchanged.",
        ),
        OpenSourceComponent(
            "Manrope", "SIL Open Font License 1.1", "OFL-manrope.txt", "https://github.com/googlefonts/manrope",
            note = "Typeface of the Signal theme (variable), unchanged.",
        ),
        OpenSourceComponent(
            "Archivo", "SIL Open Font License 1.1", "OFL-archivo.txt", "https://github.com/Omnibus-Type/Archivo",
            note = "Typeface of the Drench theme (variable), unchanged.",
        ),
        OpenSourceComponent(
            "Cormorant Garamond", "SIL Open Font License 1.1", "OFL-cormorant.txt", "https://github.com/CatharsisFonts/Cormorant",
            note = "Title typeface of the Velvet theme (variable), unchanged.",
        ),
        OpenSourceComponent(
            "Jost", "SIL Open Font License 1.1", "OFL-jost.txt", "https://github.com/indestructible-type/Jost",
            note = "Body and label typeface of the Velvet theme (variable), unchanged.",
        ),
        OpenSourceComponent(
            "Anton", "SIL Open Font License 1.1", "OFL-anton.txt", "https://github.com/googlefonts/AntonFont",
            note = "Title typeface of the Poster board theme (regular), unchanged.",
        ),
        OpenSourceComponent(
            "Work Sans", "SIL Open Font License 1.1", "OFL-worksans.txt", "https://github.com/weiweihuanghuang/Work-Sans",
            note = "Body and label typeface of the Poster board theme (variable), unchanged.",
        ),
        OpenSourceComponent(
            "Fraunces", "SIL Open Font License 1.1", "OFL-fraunces.txt", "https://github.com/undercasetype/Fraunces",
            note = "Title typeface of the Marquee theme (variable), unchanged.",
        ),
        OpenSourceComponent(
            "IBM Plex Sans", "SIL Open Font License 1.1", "OFL-plexsans.txt", "https://github.com/IBM/plex",
            note = "Typeface of the Archive theme (variable), unchanged.",
        ),
        OpenSourceComponent(
            "IBM Plex Mono", "SIL Open Font License 1.1", "OFL-plexmono.txt", "https://github.com/IBM/plex",
            note = "Label typeface of the Archive theme (regular, medium and semibold), unchanged.",
        ),
        OpenSourceComponent(
            "Roboto Condensed", "SIL Open Font License 1.1", "OFL-robotocondensed.txt", "https://github.com/googlefonts/roboto-classic",
            note = "Typeface for smart subtitle styling (regular and italic), unchanged.",
        ),
        OpenSourceComponent(
            "Courier Prime", "SIL Open Font License 1.1", "OFL-courierprime.txt", "https://github.com/quoteunquoteapps/CourierPrime",
            note = "Typeface for smart subtitle styling (regular and italic), unchanged.",
        ),
        OpenSourceComponent("HarfBuzz", "MIT License (\"Old MIT\")", "MIT-HarfBuzz.txt", "https://harfbuzz.github.io",
            note = "Text shaping for libass."),
        OpenSourceComponent(
            "GNU FriBidi", "GNU LGPL 2.1 or later", "LGPL-2.1.txt", "https://github.com/fribidi/fribidi",
            note = "Right-to-left text for libass, linked into the separate library libassJNI.so. Source: " +
                "https://github.com/fribidi/fribidi/releases (1.0.16); build script: tools/build-libass.sh in " +
                "https://github.com/trumblejoe/nitrate.",
        ),
        OpenSourceComponent(
            "libdovi (dovi_tool's dolby_vision)", "MIT License", "MIT-libdovi.txt", "https://github.com/quietvoid/dovi_tool",
            note = "Rewrites UHD Blu-ray Dolby Vision (profile 7) metadata as profile 8.1 while it plays. libdovi 3.4.0 in a " +
                "separate library (libdoviJNI.so); build script: tools/build-libdovi.sh in https://github.com/trumblejoe/nitrate.",
        ),
        OpenSourceComponent("Rust standard library and crates (in libdoviJNI.so)", "MIT License", "MIT-Rust.txt", "https://crates.io"),
        OpenSourceComponent("AndroidX Media3 (ExoPlayer, FFmpeg extension)", APACHE, "Apache-2.0.txt", "https://github.com/androidx/media"),
        OpenSourceComponent("AndroidX and Jetpack Compose", APACHE, "Apache-2.0.txt", "https://developer.android.com/jetpack/androidx"),
        OpenSourceComponent(
            "Material Icons", APACHE, "Apache-2.0.txt", "https://github.com/google/material-design-icons",
            note = "Google's icon shapes: Compose's core set, and a few more drawn from the same set for the TV menu (film, TV, live TV, music, photos).",
        ),
        OpenSourceComponent(
            "Readium Kotlin Toolkit (Android)", "BSD 3-Clause License", "BSD-3-Readium.txt", "https://github.com/readium/kotlin-toolkit",
            note = "Opens and lays out EPUB books on Android phones, tablets and TVs (3.4.0, with Readium CSS). Its own " +
                "dependencies keep their licences (jsoup: MIT; AndroidX: Apache 2.0).",
        ),
        OpenSourceComponent(
            "Readium Swift Toolkit (iPhone and iPad)", "BSD 3-Clause License", "BSD-3-Readium-Swift.txt", "https://github.com/readium/swift-toolkit",
            note = "Opens and lays out EPUB books on iPhone and iPad (3.11.1). Its own dependencies keep their licences: " +
                "SwiftSoup, Zip, Fuzi and ZIPFoundation (MIT), CryptoSwift (zlib-style), DifferenceKit (Apache 2.0).",
        ),
        OpenSourceComponent(
            "mpv, via MPVKit (iPhone and iPad)", "GNU LGPL 3.0 (the LGPL build)", "LGPL-3.0.txt", "https://github.com/mpvkit/MPVKit",
            note = "The iPhone/iPad app only: plays what Apple's player cannot (styled subtitles exactly, DTS and TrueHD, " +
                "Hi10P, MKV and other containers as they are). MPVKit 1.1.0-n9.0.2's LGPL product, never its GPL one: " +
                "libmpv with FFmpeg, libplacebo and libass (LGPL), MoltenVK (Apache 2.0), dav1d (BSD), FreeType, HarfBuzz, " +
                "FriBidi, GnuTLS/Nettle (LGPL) and their own licences. Sources: https://github.com/mpvkit/MPVKit and the " +
                "projects it builds; Nitrate's own source to rebuild the app with them: https://github.com/trumblejoe/nitrate.",
        ),
        OpenSourceComponent(
            "mpv (libmpv, Windows app)", "GNU LGPL 2.1 or later (the LGPL build)", "LGPL-2.1.txt", "https://mpv.io",
            note = "The Windows app's player: libmpv 0.40.0 built with -Dgpl=false and no player program, never a GPL " +
                "build, as a separate library (libmpv-2.dll) beside the app. Source: " +
                "https://github.com/mpv-player/mpv; build script: tools/build-libmpv-windows.sh in " +
                "https://github.com/trumblejoe/nitrate. Nitrate calls it through its own bindings (JNA), written from " +
                "mpv's public client.h and render.h. The DLLs' own licence files and sources are listed in the app's " +
                "windows-x64/licenses folder.",
        ),
        OpenSourceComponent(
            "FFmpeg (Windows app)", "GNU LGPL 2.1 or later", "LGPL-2.1.txt", "https://ffmpeg.org",
            note = "Decodes and reads files for mpv on Windows: FFmpeg 7.1.1 configured without --enable-gpl or " +
                "--enable-nonfree, without libpostproc and without autodetected extras (D3D11VA, DXVA2 and NVDEC " +
                "hardware decoding, Schannel for HTTPS), as separate DLLs (avcodec, avformat, avutil, avfilter, " +
                "swscale, swresample). Source: https://ffmpeg.org/releases/ffmpeg-7.1.1.tar.xz; options: " +
                "tools/build-libmpv-windows.sh in https://github.com/trumblejoe/nitrate.",
        ),
        OpenSourceComponent(
            "libplacebo (Windows app)", "GNU LGPL 2.1 or later", "LGPL-2.1.txt", "https://code.videolan.org/videolan/libplacebo",
            note = "mpv's renderer on Windows (gpu-next): scaling, HDR and Dolby Vision tone mapping. A separate DLL from MSYS2's package.",
        ),
        OpenSourceComponent("dav1d (Windows app)", "BSD 2-Clause License", "BSD-2-dav1d.txt", "https://code.videolan.org/videolan/dav1d",
            note = "AV1 decoding for FFmpeg on PCs without AV1 hardware."),
        OpenSourceComponent("Little CMS (Windows app)", "MIT License", "MIT-lcms2.txt", "https://www.littlecms.com",
            note = "Colour management for mpv's renderer."),
        OpenSourceComponent("zlib (Windows app)", "zlib License", "Zlib.txt", "https://zlib.net"),
        OpenSourceComponent(
            "shaderc, SPIRV-Cross and the Vulkan loader (Windows app)", APACHE, "Apache-2.0.txt", "https://github.com/KhronosGroup",
            note = "Compile mpv's shaders for Direct3D 11 and Vulkan. Further libraries the Windows DLLs bring (GLib, " +
                "gettext and libiconv: LGPL 2.1+; Graphite2: LGPL 2.1+; Brotli: MIT; libpng, bzip2, PCRE2: their " +
                "BSD-style licences) are listed with their licence files in windows-x64/licenses beside the app.",
        ),
        OpenSourceComponent(
            "GCC runtime libraries (Windows app)", "GNU GPL 3 with the GCC Runtime Library Exception", "GCC-RLE-3.1.txt", "https://gcc.gnu.org",
            note = "libstdc++ and libgcc, used by the DLLs above; the exception lets programs use them under their own licences.",
        ),
        OpenSourceComponent(
            "Java Native Access (JNA, Windows app)", APACHE, "Apache-2.0.txt", "https://github.com/java-native-access/jna",
            note = "Calls libmpv from the app. JNA is offered under Apache 2.0 or LGPL 2.1+; Nitrate uses it under Apache 2.0.",
        ),
        OpenSourceComponent(
            "JmDNS (Windows app)", APACHE, "Apache-2.0.txt", "https://github.com/jmdns/jmdns",
            note = "Finds Chromecasts on the network for casting from the PC.",
        ),
        OpenSourceComponent(
            "OpenJDK runtime (Windows app)", "GNU GPL 2 with the Classpath Exception", "GPL-2.0-Classpath-OpenJDK.txt", "https://openjdk.org",
            note = "The Java runtime the Windows app brings with it (Eclipse Temurin 21, trimmed by jlink). The Classpath " +
                "Exception lets programs run on it under their own licences; its own notices are in the app's runtime/legal folder.",
        ),
        OpenSourceComponent("Compose Multiplatform and Skiko (Windows app)", APACHE, "Apache-2.0.txt", "https://github.com/JetBrains/compose-multiplatform",
            note = "The Windows app's screens. Skiko carries Skia (BSD 3-Clause, https://skia.org/license)."),
        OpenSourceComponent("Kotlin, kotlinx.coroutines, kotlinx.serialization, kotlinx-io", APACHE, "Apache-2.0.txt", "https://github.com/JetBrains/kotlin"),
        OpenSourceComponent("Ktor", APACHE, "Apache-2.0.txt", "https://github.com/ktorio/ktor"),
        OpenSourceComponent("OkHttp and Okio", APACHE, "Apache-2.0.txt", "https://github.com/square/okhttp"),
        OpenSourceComponent("Coil", APACHE, "Apache-2.0.txt", "https://github.com/coil-kt/coil"),
        OpenSourceComponent("ZXing (QR codes, TV only)", APACHE, "Apache-2.0.txt", "https://github.com/zxing/zxing"),
    )
}
