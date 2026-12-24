package dev.nitrate.ffmpeg;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class ScreenHoldTest {
  private final List<String> did = new ArrayList<>();
  private final ScreenHold<String> hold = new ScreenHold<>(s -> { did.add("copy " + s); return s + "'"; }, s -> did.add("close " + s));

  @Test public void oneHandleForEachScreenGivenBackWhenItChangesOrTheDecoderGoes() {
    String tv = "tv";
    String other = "other";
    assertEquals("tv'", hold.on(tv));
    assertEquals("tv'", hold.on(tv));
    assertEquals("other'", hold.on(other));
    hold.letGo();
    hold.letGo();
    assertEquals("tv'", hold.on(tv));
    assertEquals(Arrays.asList("copy tv", "close tv'", "copy other", "close other'", "copy tv"), did);
  }
}
