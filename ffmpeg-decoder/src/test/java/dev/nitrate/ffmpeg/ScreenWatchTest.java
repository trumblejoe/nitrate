package dev.nitrate.ffmpeg;

import static org.junit.Assert.assertEquals;

import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class ScreenWatchTest {
  private static final long MS = 1_000_000;
  private static final long REFRESH = 41_708_333;

  private final PictureCounts counts = new PictureCounts();
  private final ScreenWatch watch = new ScreenWatch(counts);
  private final Map<Long, Long> shown = new HashMap<>();

  private void hand(long frame) {
    watch.handed(frame, 1_000 * MS + frame * REFRESH, REFRESH, f -> shown.getOrDefault(f, ScreenWatch.PENDING));
  }

  @Test public void evenAndInTime() {
    for (long f = 1; f <= 30; f++) {
      shown.put(f, 1_010 * MS + f * REFRESH);
      hand(f);
    }
    assertEquals(28, counts.onScreen.get());
    assertEquals(0, counts.uneven.get());
    assertEquals(0, counts.neverOnScreen.get());
    assertEquals(10 * MS, counts.behindNs.get() / 28);
  }

  /** Two refreshes behind from the tenth on: one uneven step, and every later picture trails. */
  @Test public void aPictureThatTrails() {
    for (long f = 1; f <= 30; f++) {
      shown.put(f, 1_000 * MS + (f < 10 ? f : f + 2) * REFRESH);
      hand(f);
    }
    assertEquals(1, counts.uneven.get());
    assertEquals(2 * REFRESH, counts.worstBehindNs.get());
  }

  @Test public void onesThatNeverAppear() {
    for (long f = 1; f <= 30; f++) {
      if (f != 12) shown.put(f, 1_000 * MS + f * REFRESH);
      hand(f);
    }
    assertEquals(1, counts.neverOnScreen.get());
    assertEquals(27, counts.onScreen.get());
  }

  @Test public void aScreenThatCannotSay() {
    for (long f = 1; f <= 9; f++) watch.handed(f, f * REFRESH, REFRESH, x -> ScreenWatch.UNKNOWN);
    watch.handed(0, 0, REFRESH, x -> ScreenWatch.UNKNOWN);
    assertEquals(0, counts.onScreen.get() + counts.neverOnScreen.get());
  }
}
