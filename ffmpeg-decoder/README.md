# FFmpeg decoders

Software decoding for audio the device can't decode itself and the TV or receiver can't take over
HDMI: DTS (and the DTS core of DTS-HD), Dolby TrueHD, Dolby Digital (Plus), ALAC and MPEG audio
(MP1, MP2, MP3, as TV recordings carry them); Opus with more than two channels, ahead of the
device's own decoder (`MultichannelOpusRenderer`: some devices' put the centre channel in the left
front); and for video the device has no decoder for, up to 1080p: H.264 (including 10-bit "Hi10P",
for devices whose hardware is 8-bit only), MPEG-2, MPEG-4 Part 2, VC-1 (from MKV), VP9 and AV1
(through dav1d). The same decoders also take a format set to "Nitrate's decoder" in Formats, and
one the device's own decoder just failed on (once, before the server converts it): the device's
decoders are then left out for that format (`PlaybackSession`'s codec selector).

- `src/main/java/dev/nitrate/ffmpeg`, `src/main/jni/ffmpeg_video_jni.cc`: Nitrate's own video
  decoder and renderer (Media3's FFmpeg video renderer is only a stub upstream). Frames come out
  as 8-bit 4:2:0 (10-bit and other layouts converted with libswscale) and are copied into the
  Surface as YV12. It sits after the device's own renderer, so hardware always goes first. There's
  no deinterlacing, so the server profile leaves interlaced video to the server.

- `src/main/java`, `src/main/jni`: Media3's FFmpeg extension at the Media3 version Nitrate uses
  (`androidx/media`, `libraries/decoder_ffmpeg`), Apache License 2.0, unchanged except that the
  experimental video renderer is left out. See `NOTICE`.
- FFmpeg itself is built by `tools/build-ffmpeg.sh` under the **LGPL 2.1 or later** (no GPL or
  non-free parts), only the decoders above (plus libswscale and libswresample), for `armeabi-v7a` and `arm64-v8a`, and linked into
  `libffmpegJNI.so`, which the app loads at run time. The FFmpeg version and the exact configure
  options are in that script; FFmpeg's source is at https://ffmpeg.org/download.html.
- Without the FFmpeg build the module compiles without native code and reports itself
  unavailable: playback then leaves those formats to the server, as before.

Updating Media3: copy the new extension sources over these (keeping the video renderer out) and
re-run `tools/build-ffmpeg.sh`.

## Threads for VC-1

FFmpeg's VC-1 decoder uses one thread, which is too little for 1080p on a TV box.
`patches/vc1-frame-threads.patch` (Nitrate's own, LGPL like FFmpeg) gives it frame threads, as
FFmpeg's H.264 and MPEG-4 decoders have; `tools/build-ffmpeg.sh` applies it, and the renderer's
thread count (one per core, up to 8) then counts for VC-1 too.

- A progressive picture lets the next one start once its header is read. Motion compensation waits
  for the rows it reads of the reference picture, and a row is reported two rows late, because
  overlap smoothing and the loop filter still change the rows above the one being decoded.
- Interlaced pictures are decoded one at a time (their fields refer to each other). Nitrate leaves
  interlaced video to the server anyway.
- Two small corrections come with it, so that the result never depends on which thread decoded what:
  a picture header repeated by a slice no longer applies intensity compensation twice, and a skipped
  picture counts as having no motion.

When FFmpeg or the patch changes, compare `ffmpeg -threads N -f framecrc` with the unpatched
decoder's output, for several N, on FFmpeg's own samples (fate-suite.ffmpeg.org/vc1,
samples.ffmpeg.org/V-codecs/WVC1), and run a build with `--toolchain=gcc-tsan`. Only pictures with
damaged data may differ (`rtvc1.vc1`, and the last picture of `wrong-size-vc1.m2ts`): there the
decoder uses what an earlier picture left behind.

## Turning pictures into 8-bit 4:2:0

The screen is drawn as 8-bit 4:2:0, so 10-bit, 4:2:2 and 4:4:4 pictures are converted first, on the
one thread that hands pictures over. `picture_convert.h` does it (Nitrate's own, with NEON for both
ARM kinds; 8 to 12 bits). FFmpeg's libswscale took about 180 million instructions for one 1440x1080
4:2:2 10-bit picture on 32-bit ARM, more than decoding it, which is why those files stuttered; this
takes about 3 million (1080p 4:2:0 10-bit: 21 million before, 4 now, with identical pictures).
libswscale is still used for what's left: RGB, grey, and full-range 4:2:2 and 4:4:4.

## 10-bit H.264 on ARM

FFmpeg 6.0 has no NEON for 10-bit H.264 on 32-bit ARM, which Fire TV apps run as, and only part of
it on 64-bit. `patches/h264-10bit-neon.patch` (Nitrate's own, LGPL like FFmpeg) adds it for both, in
C with NEON intrinsics: motion compensation, weighting, deblocking and the transforms. Decoding a
1080p test clip takes 58 million instructions a picture instead of 123 on 32-bit ARM, and 45 instead
of 92 on 64-bit. What's left is mostly reading the bitstream, which NEON can't help with.

The pictures are identical to the C code's. Only a damaged file can differ: FFmpeg's error
concealment writes values 10-bit video can't hold, and arithmetic on those isn't defined. When
FFmpeg or the patch changes, run `tests/checkasm/checkasm --test=h264dsp` and `--test=h264qpel`
(built for ARM), and compare decoded clips: 4:2:0, 4:2:2, 4:4:4, interlaced, weighted, intra only.

## The end of the stream

FFmpeg gives pictures some packets late: one or two to put them in display order, and one more for
each extra thread. `DrainingDecoder` (the video decoder's thread and buffers, in place of Media3's
`SimpleDecoder`, which never asks the codec for anything at the end) therefore hands out every
picture still held before it announces the end, so a video's last pictures are shown (up to 9 were
lost with 8 threads). `DrainingDecoderTest` covers it with a pretend codec, seeking included.

## Dolby Digital encoder

The same FFmpeg build has one encoder, Dolby Digital (AC-3, FFmpeg's own, LGPL): `Ac3Encoder`
(`dev.nitrate.ffmpeg`, `ffmpeg_ac3_jni.cc`) encodes audio Nitrate has processed (Fuller dialogue,
Clearer dialogue, Night mode) so a soundbar or receiver gets Dolby Digital rather than PCM, when
the user turns on "Send processed audio as Dolby Digital" (core-android `DolbyEncodingSink`,
`docs/features/playback.md`).
