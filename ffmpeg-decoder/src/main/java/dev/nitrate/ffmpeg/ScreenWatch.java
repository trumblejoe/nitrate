package dev.nitrate.ffmpeg;

import java.util.ArrayDeque;

/**
 * Follows each picture handed over until the screen shows it, for the playback report: handing them over
 * in time says nothing of when they appear. Android remembers the last eight. Used on the playback thread only.
 */
final class ScreenWatch {
  interface Screen {
    /** When picture [frame] appeared (System.nanoTime), {@link #PENDING} or {@link #UNKNOWN}. */
    long shownAt(long frame);
  }

  static final long PENDING = -2;
  static final long UNKNOWN = -1;
  /** Pictures after which one that still hasn't appeared never will. */
  private static final int GIVEN_UP_AFTER = 7;

  private final PictureCounts counts;
  /** Waiting to appear: the picture's number, its moment by the sound's clock, and when it was handed over. */
  private final ArrayDeque<long[]> waiting = new ArrayDeque<>();
  private long lastShownNs;
  private long lastDueNs;

  ScreenWatch(PictureCounts counts) {
    this.counts = counts;
  }

  /** Picture [frame] was handed over for [dueNs]; the screen refreshes every [refreshNs]. */
  void handed(long frame, long dueNs, long refreshNs, Screen screen) {
    if (frame <= 0) return;
    // Asked about a picture or two later, when there's an answer.
    while (!waiting.isEmpty()) {
      long[] next = waiting.peek();
      if (frame - next[0] < 2) break;
      long at = screen.shownAt(next[0]);
      if (at == PENDING && frame - next[0] < GIVEN_UP_AFTER) break;
      waiting.remove();
      if (at == UNKNOWN) lastShownNs = 0;
      else if (at <= 0) counts.neverOnScreen.incrementAndGet();
      else {
        counts.waitedNs.addAndGet(at - next[2]);
        appeared(at, next[1], refreshNs);
      }
    }
    waiting.add(new long[] {frame, dueNs, System.nanoTime()});
  }

  private void appeared(long atNs, long dueNs, long refreshNs) {
    boolean uneven = lastShownNs != 0 && refreshNs > 0
        && Math.abs((atNs - lastShownNs) - (dueNs - lastDueNs)) > refreshNs * 3 / 4;
    counts.appeared(atNs - dueNs, uneven);
    lastShownNs = atNs;
    lastDueNs = dueNs;
  }

  /** Playback stopped or moved, or the screen is another: what follows isn't measured against what came before. */
  void moved() {
    waiting.clear();
    lastShownNs = 0;
  }
}
