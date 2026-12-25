package dev.nitrate.ffmpeg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.Random;
import org.junit.Test;

public class ScreenPaceTest {
  private static final double MS = 1e6;
  private static final double FILM = 1e9 / 23.976;

  /**
   * Pictures lost (percent) by Android's own rules (BufferQueueConsumer::acquireBuffer): each refresh, [phase]
   * after it, the system collects the pictures whose moment is before the one it's preparing ([ahead] later);
   * of several it shows the last. The playback thread looks about every 10 ms.
   */
  private static double lost(double refresh, double lead, double phase, double ahead) {
    Random random = new Random(1);
    ArrayDeque<double[]> queue = new ArrayDeque<>();
    int pictures = 1_500;
    int lost = 0;
    int next = 3;
    double look = 0;
    double collect = phase;
    while (next < pictures) {
      if (look <= collect) {
        double showAt = Math.rint(next * FILM / refresh) * refresh - 0.8 * refresh;
        if (showAt - look <= lead) {
          double drawing = 2.6 * MS + random.nextDouble() * 1.5 * MS + (random.nextInt(50) == 0 ? 15 * MS : 0);
          queue.add(new double[] {look + drawing, showAt});
          next++;
        }
        look += 10 * MS + random.nextDouble() * 1.5 * MS;
      } else {
        int due = 0;
        for (double[] p : queue) if (p[0] <= collect && p[1] <= collect + ahead) due++;
        for (Iterator<double[]> i = queue.iterator(); due > 0; due--) {
          i.next();
          i.remove();
          if (due > 1) lost++;
        }
        collect += refresh;
      }
    }
    return 100.0 * lost / pictures;
  }

  private static double worst(double refresh, double lead) {
    double worst = 0;
    for (double ahead = 0.4; ahead <= 1.75; ahead += 0.15) {
      for (double phase = 0; phase < 1; phase += 0.05) {
        worst = Math.max(worst, lost(refresh, lead, phase * refresh, ahead * refresh));
      }
    }
    return worst;
  }

  /** Wherever in its refresh the screen collects pictures, none come too late for it. */
  @Test public void picturesAreThereInTime() {
    for (double hz : new double[] {23.976, 50, 59.94}) {
      double refresh = 1e9 / hz;
      double lost = worst(refresh, ScreenPace.leadNs((long) refresh, true));
      assertTrue(hz + " Hz: " + lost + " % lost", lost < 0.5);
    }
  }

  /** What 20 ms ahead did on a Fire TV at 23.976 Hz: about a tenth of the pictures never appeared. */
  @Test public void handedOverJustInTimeSomeAreLost() {
    assertTrue(worst(FILM, 20 * MS) > 8);
  }

  @Test public void withoutRoomTheyWaitHere() {
    assertEquals(20_000_000, ScreenPace.leadNs((long) FILM, false));
  }
}
