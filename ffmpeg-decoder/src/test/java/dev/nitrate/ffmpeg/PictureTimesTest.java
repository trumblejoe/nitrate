package dev.nitrate.ffmpeg;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class PictureTimesTest {
  private final PictureTimes times = new PictureTimes();

  /** Pictures in display order ("I0 B2 B3 I1": its kind and its packet's time), the packets sent as they're needed. */
  private List<Long> shown(long[] sent, String pictures) {
    List<Long> out = new ArrayList<>();
    int next = 0;
    for (String p : pictures.split(" ")) {
      // The decoder is a picture behind, and its threads some more.
      while (next < sent.length && next < out.size() + 4) times.sent(sent[next++]);
      out.add(times.shown(Long.parseLong(p.substring(1)), p.charAt(0) == 'B'));
    }
    return out;
  }

  @Test public void decodingTimesBecomeDisplayTimes() {
    assertEquals(Arrays.asList(0L, 2L, 3L, 4L, 5L, 6L, 7L, 8L), shown(new long[] {0, 1, 2, 3, 4, 5, 6, 7, 8}, "I0 B2 P1 B4 P3 B6 P5 P7"));
    assertEquals(true, times.inDecodeOrder());
    // After a jump it's still known, from the first picture on.
    times.flush();
    assertEquals(Arrays.asList(101L, 102L, 103L, 104L, 105L), shown(new long[] {100, 101, 102, 103, 104, 105}, "I100 B102 P101 B104 P103"));
  }

  @Test public void aLostPacketDoesNotShiftTheRest() {
    assertEquals(Arrays.asList(0L, 2L, 3L, 6L, 7L, 8L), shown(new long[] {0, 1, 2, 3, 4, 5, 6, 7, 8}, "I0 B2 P1 B6 P5 B8"));
  }

  @Test public void displayTimesStayAsTheyAre() {
    assertEquals(Arrays.asList(0L, 1L, 2L, 3L, 4L), shown(new long[] {0, 2, 1, 4, 3}, "I0 B1 P2 B3 P4"));
    assertEquals(false, times.inDecodeOrder());
  }

  @Test public void aFileWithoutBPicturesStaysAsItIs() {
    assertEquals(Arrays.asList(0L, 1L, 2L, 3L), shown(new long[] {0, 1, 2, 3}, "I0 P1 P2 P3"));
    assertEquals(false, times.inDecodeOrder());
  }
}
