package dev.nitrate.ffmpeg;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * How well Nitrate's decoder keeps up, counted as it plays, for the playback report. The player's
 * own count of dropped pictures doesn't show it: a decoder slower than about ten pictures a second
 * has every late picture shown (Media3 won't leave the screen still for longer than a tenth of a
 * second), so the film falls behind its sound with none dropped. Written on the decoding and
 * playback threads, read on any.
 */
public final class PictureCounts {
  /** Pictures drawn, on time or late. */
  public final AtomicInteger shown = new AtomicInteger();
  /** Those of them drawn though they were more than 30 ms late. */
  public final AtomicInteger late = new AtomicInteger();
  /** The furthest any picture was behind the sound, drawn or dropped. */
  public final AtomicLong worstLateUs = new AtomicLong();
  /** Pictures decoded, and the time the decoding thread was busy with them (converting included). */
  public final AtomicInteger decoded = new AtomicInteger();
  public final AtomicLong decodeNs = new AtomicLong();
  /** The longest one picture kept it busy. */
  public final AtomicLong worstDecodeNs = new AtomicLong();
  /** Time spent copying pictures to the screen, and the longest one took: long means no room for it there. */
  public final AtomicLong drawNs = new AtomicLong();
  public final AtomicLong worstDrawNs = new AtomicLong();
  /** Pictures left out because the screen had no refresh for them ({@link ScreenPace}). */
  public final AtomicInteger leftOut = new AtomicInteger();
  /** Pictures coded as interlaced, whatever the file says it is: VC-1 decodes those one at a time. */
  public final AtomicInteger interlaced = new AtomicInteger();

  /** The file stores decoding times, put in display order here ({@link PictureTimes}). */
  public volatile boolean reordered;

  /** A new title: starts again from nothing. */
  public void reset() {
    shown.set(0);
    late.set(0);
    worstLateUs.set(0);
    decoded.set(0);
    decodeNs.set(0);
    worstDecodeNs.set(0);
    drawNs.set(0);
    worstDrawNs.set(0);
    leftOut.set(0);
    interlaced.set(0);
    reordered = false;
  }

  void behind(long lateUs) {
    raise(worstLateUs, lateUs);
  }

  /** The decoding thread was busy for [ns], giving a picture or not. */
  void busy(long ns, boolean picture, boolean isInterlaced) {
    decodeNs.addAndGet(ns);
    raise(worstDecodeNs, ns);
    if (picture) decoded.incrementAndGet();
    if (picture && isInterlaced) interlaced.incrementAndGet();
  }

  void drawn(long ns) {
    shown.incrementAndGet();
    drawNs.addAndGet(ns);
    raise(worstDrawNs, ns);
  }

  private static void raise(AtomicLong most, long value) {
    long before = most.get();
    while (value > before && !most.compareAndSet(before, value)) before = most.get();
  }
}
