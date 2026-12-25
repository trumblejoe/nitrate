package dev.nitrate.ffmpeg;

import android.view.Surface;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.VideoDecoderOutputBuffer;
import androidx.media3.decoder.ffmpeg.FfmpegLibrary;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Nitrate's software video decoder: FFmpeg's H.264 (including 10-bit), MPEG-2, MPEG-4 Part 2 and
 * VC-1 decoders, for devices with no decoder of their own. Frames come out as 8-bit 4:2:0 and are
 * drawn into the Surface as YV12 by {@link #renderToSurface}.
 */
@UnstableApi
public final class FfmpegVideoDecoder
    extends DrainingDecoder<VideoDecoderOutputBuffer, FfmpegVideoDecoder.Error> {

  /** A decoding failure. */
  public static final class Error extends DecoderException {
    public Error(String message) {
      super(message);
    }

    public Error(String message, Throwable cause) {
      super(message, cause);
    }
  }

  private static final int PACKETS = 8;
  /** Pictures decoded ahead: half a second of film, about 37 MB at 1080p. */
  private static final int PICTURES = 12;
  /** Those to have waiting before playback starts: all but the one the player holds and the one being decoded. */
  static final int CUSHION = PICTURES - 2;

  private final String codec;
  private final int threads;
  private long handle;
  private volatile @C.VideoOutputMode int outputMode = C.VIDEO_OUTPUT_MODE_NONE;
  private final PictureCounts counts;
  /** Pictures before where playback starts that no other is made from are left undecoded: H.264 marks them. */
  private final boolean skipsUnshown;
  /** For the formats whose files may store decoding times; null for the rest. */
  @Nullable private final PictureTimes times;
  /** The frame just received: width, height, colour space, 1 when coded as interlaced, 1 for a B picture. */
  private final int[] info = new int[5];
  private final long[] time = new long[1];

  public FfmpegVideoDecoder(Format format, int threads, PictureCounts counts) throws Error {
    super(PACKETS);
    this.counts = counts;
    String name = codecName(format.sampleMimeType);
    if (name == null || !FfmpegLibrary.isAvailable()) throw new Error("No software decoder for " + format.sampleMimeType);
    codec = name;
    skipsUnshown = MimeTypes.VIDEO_H264.equals(format.sampleMimeType);
    boolean mayStoreDecodingTimes = MimeTypes.VIDEO_VC1.equals(format.sampleMimeType) || MimeTypes.VIDEO_MP4V.equals(format.sampleMimeType);
    times = mayStoreDecodingTimes ? new PictureTimes() : null;
    this.threads = threads;
    handle = nativeInit(name, extraData(format.initializationData), threads);
    if (handle == 0) throw new Error("Couldn't open the " + name + " decoder");
    int size = format.maxInputSize != Format.NO_VALUE ? format.maxInputSize : 1024 * 1024;
    List<VideoDecoderOutputBuffer> outputs = new ArrayList<>();
    for (int i = 0; i < PICTURES; i++) outputs.add(new VideoDecoderOutputBuffer(this::releaseOutputBuffer));
    start(outputs, size);
  }

  /** FFmpeg's decoder for a MIME type, or null when Nitrate doesn't decode it in software. */
  @Nullable
  public static String codecName(@Nullable String mime) {
    if (mime == null) return null;
    switch (mime) {
      case MimeTypes.VIDEO_H264:
        return "h264";
      case MimeTypes.VIDEO_MPEG2:
        return "mpeg2video";
      case MimeTypes.VIDEO_MP4V:
        return "mpeg4";
      case MimeTypes.VIDEO_VC1:
        return "vc1";
      case MimeTypes.VIDEO_VP9:
        return "vp9";
      // AV1 through dav1d (FFmpeg's own AV1 decoder only works with hardware).
      case MimeTypes.VIDEO_AV1:
        return "libdav1d";
      default:
        return null;
    }
  }

  /** Whether this build decodes [mime] in software. */
  public static boolean supports(@Nullable String mime) {
    String name = codecName(mime);
    if (name == null || !FfmpegLibrary.isAvailable()) return false;
    try {
      return nativeHasDecoder(name);
    } catch (UnsatisfiedLinkError e) {
      // A library built before video decoding was added.
      return false;
    }
  }

  /** Codec setup data (SPS/PPS, sequence headers) joined, as the extractor gives it. */
  @Nullable
  private static byte[] extraData(List<byte[]> data) {
    if (data.isEmpty()) return null;
    int size = 0;
    for (byte[] d : data) size += d.length;
    byte[] out = new byte[size];
    int at = 0;
    for (byte[] d : data) {
      System.arraycopy(d, 0, out, at, d.length);
      at += d.length;
    }
    return out;
  }

  @Override
  public String getName() {
    // The thread count rides along for the playback log ("nitrate.ffmpeg.av1 · 8 threads").
    return "nitrate.ffmpeg." + codec + " · " + threads + " threads";
  }

  public void setOutputMode(@C.VideoOutputMode int mode) {
    outputMode = mode;
  }

  @Override
  Error unexpected(Throwable error) {
    return new Error("Unexpected decode error", error);
  }

  @Override
  void reset() {
    nativeFlush(handle);
    if (times != null) times.flush();
  }

  @Nullable
  @Override
  Error decode(DecoderInputBuffer input, VideoDecoderOutputBuffer output) {
    long start = System.nanoTime();
    info[0] = 0;
    try {
      return decodePacket(input, output);
    } finally {
      counts.busy(System.nanoTime() - start, info[0] > 0, info[3] != 0);
    }
  }

  @Nullable
  private Error decodePacket(DecoderInputBuffer input, VideoDecoderOutputBuffer output) {
    ByteBuffer data = input.data;
    if (data != null && data.limit() > 0) {
      if (times != null) times.sent(input.timeUs);
      int result = nativeSend(handle, data, data.limit(), input.timeUs,
          skipsUnshown && !isAtLeastOutputStartTimeUs(input.timeUs));
      if (result < 0) return new Error("Decoding failed (" + result + ")");
    }
    // Frames come out in display order, some packets later (B-frames, threads): one per call.
    if (nativeReceive(handle, info, time) == 0) {
      output.init(input.timeUs, outputMode, null);
      output.shouldBeSkipped = true;
      return null;
    }
    return fill(output);
  }

  @Nullable
  @Override
  Error startDraining() {
    int result = nativeEnd(handle);
    return result < 0 ? new Error("Decoding the last pictures failed (" + result + ")") : null;
  }

  @Nullable
  @Override
  Error drain(VideoDecoderOutputBuffer output) {
    if (nativeReceive(handle, info, time) == 0) {
      output.addFlag(C.BUFFER_FLAG_END_OF_STREAM);
      return null;
    }
    return fill(output);
  }

  /** Copies the frame just received into [output]. */
  @Nullable
  private Error fill(VideoDecoderOutputBuffer output) {
    long timeUs = times == null ? time[0] : times.shown(time[0], info[4] != 0);
    if (times != null && times.inDecodeOrder()) counts.reordered = true;
    output.init(timeUs, outputMode, null);
    if (!isAtLeastOutputStartTimeUs(timeUs)) {
      output.shouldBeSkipped = true;
      return null;
    }
    int width = info[0];
    int height = info[1];
    int yStride = (width + 15) & ~15;
    int uvStride = (((width + 1) / 2) + 15) & ~15;
    if (outputMode == C.VIDEO_OUTPUT_MODE_YUV || outputMode == C.VIDEO_OUTPUT_MODE_SURFACE_YUV) {
      if (!output.initForYuvFrame(width, height, yStride, uvStride, info[2])) {
        return new Error("Frame too large: " + width + "x" + height);
      }
      if (!nativeCopy(handle, output.data, yStride, uvStride)) return new Error("Couldn't convert the frame");
    } else {
      // No output yet: nothing to draw, just keep time.
      output.width = width;
      output.height = height;
    }
    return null;
  }

  /** Draws a decoded frame into [surface]. */
  public static long renderToSurface(VideoDecoderOutputBuffer frame, Surface surface, long showAtNs) throws Error {
    if (frame.data == null || frame.yuvStrides == null) return 0;
    long number = nativeRender(surface, frame.data, frame.width, frame.height, frame.yuvStrides[0], frame.yuvStrides[1], frame.colorspace, showAtNs);
    if (number < 0) throw new Error("Couldn't draw the frame");
    return number;
  }

  /** Gives [surface] room for [pictures], shown, waiting and being drawn. False: it keeps what it has. */
  static boolean makeRoom(Surface surface, int pictures) {
    return nativeMakeRoom(surface, pictures);
  }

  /** When the picture {@link #renderToSurface} gave this number appeared, or {@link ScreenWatch}'s PENDING or UNKNOWN. */
  static long shownAt(Surface surface, long frame) {
    return nativeShownAt(surface, frame);
  }

  @Override
  public void release() {
    super.release();
    if (handle != 0) {
      nativeRelease(handle);
      handle = 0;
    }
  }

  private static native boolean nativeHasDecoder(String name);

  private static native long nativeInit(String name, @Nullable byte[] extraData, int threads);

  private static native int nativeSend(long handle, ByteBuffer data, int size, long timeUs, boolean unshown);

  private static native int nativeEnd(long handle);

  private static native int nativeReceive(long handle, int[] info, long[] time);

  private static native boolean nativeCopy(long handle, ByteBuffer out, int yStride, int uvStride);

  private static native void nativeFlush(long handle);

  private static native void nativeRelease(long handle);

  private static native long nativeRender(
      Surface surface, ByteBuffer data, int width, int height, int yStride, int uvStride, int colorspace, long showAtNs);

  private static native boolean nativeMakeRoom(Surface surface, int pictures);

  private static native long nativeShownAt(Surface surface, long frame);
}
