package dev.nitrate.ffmpeg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ScreenPaceTest {
  private static final long MS = 1_000_000;
  private static final double REFRESH = 1e9 / 23.976;

  @Test public void onePictureForEachRefresh() {
    long t = (long) REFRESH;
    // Handed over in time, a refresh apart: each has its own.
    assertEquals(false, ScreenPace.crowded(1_000 * MS, 1_000 * MS + t, t));
    // Timed to the same refresh.
    assertEquals(true, ScreenPace.crowded(1_000 * MS, 1_000 * MS, t));
    // The last came so late that it takes this one's refresh.
    assertEquals(true, ScreenPace.crowded(1_035 * MS, 1_000 * MS + t, t));
    // A 24 fps film at 60 Hz has refreshes to spare.
    assertEquals(false, ScreenPace.crowded(1_000 * MS, 1_033 * MS, (long) (1e9 / 60)));
    assertEquals(false, ScreenPace.crowded(1_000 * MS, 1_000 * MS, 0));
  }

  /** A film slightly faster than the screen, a hold-up now and then: what waits for the screen never builds up. */
  @Test public void nothingWaitsForTheScreen() {
    double film = REFRESH * 0.9995;
    long handedAt = 0;
    int waiting = 0;
    int left = 0;
    long shownRefresh = 0;
    for (int i = 1; i < 20_000; i++) {
      long refresh = Math.round(i * film / REFRESH);
      long handAt = (long) ((refresh - 0.8) * REFRESH);
      if (handedAt != 0 && ScreenPace.crowded(handedAt, handAt, (long) REFRESH)) {
        left++;
        continue;
      }
      handedAt = handAt + (i % 3_000 == 0 ? 36 * MS : MS);
      // The screen takes one waiting picture each refresh.
      long takenBy = (long) Math.ceil(handedAt / REFRESH);
      waiting = (int) Math.max(0, waiting - (takenBy - shownRefresh)) + 1;
      shownRefresh = takenBy;
      assertTrue("waiting " + waiting + " at " + i, waiting <= 1);
    }
    assertTrue("left out " + left, left >= 10 && left <= 20);
  }
}
