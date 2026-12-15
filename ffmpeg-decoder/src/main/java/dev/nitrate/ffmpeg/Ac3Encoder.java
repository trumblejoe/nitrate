package dev.nitrate.ffmpeg;

import androidx.annotation.Nullable;
import androidx.media3.decoder.ffmpeg.FfmpegLibrary;
import java.nio.ByteBuffer;

/**
 * Dolby Digital (AC-3) encoding over FFmpeg's own encoder (LGPL build, tools/build-ffmpeg.sh): sound
 * Nitrate has processed goes to the soundbar or receiver as Dolby Digital again. Fed one frame
 * ({@link #frameSize()} samples per channel, interleaved float) at a time; not thread-safe.
 */
public final class Ac3Encoder {
  /** The largest AC-3 frame: 640 kbps at 32 kHz. */
  public static final int MAX_FRAME_BYTES = 3840;

  private long handle;
  private final int frameSize;
  private final int channels;

  private Ac3Encoder(long handle, int channels) {
    this.handle = handle;
    this.channels = channels;
    this.frameSize = nativeFrameSize(handle);
  }

  /** Whether this build has the encoder (the native library loaded and built with it). */
  public static boolean isAvailable() {
    if (!FfmpegLibrary.isAvailable()) return false;
    try {
      return nativeHasEncoder();
    } catch (UnsatisfiedLinkError e) {
      return false;
    }
  }

  /** An encoder for 1, 2 or 6 channels at 32, 44.1 or 48 kHz; null when it can't be opened. */
  @Nullable
  public static Ac3Encoder open(int sampleRate, int channels, int bitrate) {
    if (!isAvailable()) return null;
    long handle = nativeOpen(sampleRate, channels, bitrate);
    return handle == 0 ? null : new Ac3Encoder(handle, channels);
  }

  /** Samples per channel each {@link #encode} takes (1536). */
  public int frameSize() {
    return frameSize;
  }

  public int channels() {
    return channels;
  }

  /**
   * Encodes {@link #frameSize()} interleaved float samples per channel from {@code pcm} (direct)
   * into {@code out} (direct, at least {@link #MAX_FRAME_BYTES}): the frame's size in bytes, 0 when
   * nothing came out yet, negative on failure. {@code out}'s position and limit are left alone.
   */
  public int encode(ByteBuffer pcm, ByteBuffer out) {
    if (handle == 0) return -1;
    return nativeEncode(handle, pcm, out, out.capacity());
  }

  public void release() {
    if (handle != 0) nativeRelease(handle);
    handle = 0;
  }

  private static native boolean nativeHasEncoder();

  private static native long nativeOpen(int sampleRate, int channels, int bitrate);

  private static native int nativeFrameSize(long handle);

  private static native int nativeEncode(long handle, ByteBuffer pcm, ByteBuffer out, int capacity);

  private static native void nativeRelease(long handle);
}
