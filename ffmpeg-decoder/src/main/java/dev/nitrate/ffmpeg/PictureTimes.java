package dev.nitrate.ffmpeg;

import androidx.media3.common.C;
import java.util.ArrayDeque;

/**
 * When each decoded picture is shown, for files that store when it's decoded instead: VC-1 and MPEG-4 in
 * Matroska's Windows tracks (V_MS/VFW/FOURCC, as Blu-ray rips have VC-1) and AVI. Media3 hands those times
 * on as if they were for display, so a picture stored ahead of ones shown before it carries too early a
 * time: every other one or so came late, bunched with the next, and the film looked slow and behind its
 * sound. FFmpeg's own demuxer knows and works them out as here. Used on the decoding thread only.
 */
final class PictureTimes {
  /** More packets than any decoder holds at once. */
  private static final int MOST_WAITING = 64;

  private final ArrayDeque<Long> waiting = new ArrayDeque<>();
  private long lastSentUs = C.TIME_UNSET;
  private long lastOwnUs = C.TIME_UNSET;
  private long lastShownUs = C.TIME_UNSET;
  private long stepUs = 41_708;
  private boolean displayTimes;
  private boolean decodeOrder;

  /** A packet with this time goes to the decoder. */
  void sent(long timeUs) {
    if (lastSentUs != C.TIME_UNSET && timeUs < lastSentUs) displayTimes = true;
    if (lastSentUs != C.TIME_UNSET && timeUs > lastSentUs) stepUs = timeUs - lastSentUs;
    lastSentUs = timeUs;
    waiting.add(timeUs);
    if (waiting.size() > MOST_WAITING) waiting.remove();
  }

  /**
   * A picture comes out, in display order, with the time of its own packet; [between]: a B picture, which
   * no other refers to and is shown as soon as it's decoded. Returns when to show it.
   */
  long shown(long ownUs, boolean between) {
    // The packets' times only ever rose and yet the pictures' don't: they're in decoding order.
    if (!displayTimes && lastOwnUs != C.TIME_UNSET && ownUs < lastOwnUs) decodeOrder = true;
    lastOwnUs = ownUs;
    long timeUs = ownUs;
    if (decodeOrder && !between) {
      // One that others refer to is shown once the next such is decoded: at the next time along.
      long afterUs = lastShownUs != C.TIME_UNSET ? Math.max(lastShownUs, ownUs) : ownUs;
      timeUs = afterUs + stepUs;
      for (long t : waiting) {
        if (t > afterUs) {
          timeUs = t;
          break;
        }
      }
    }
    lastShownUs = timeUs;
    while (!waiting.isEmpty() && waiting.peek() < ownUs) waiting.remove();
    return timeUs;
  }

  boolean inDecodeOrder() {
    return decodeOrder;
  }

  /** Playback moved: what the file stores hasn't changed. */
  void flush() {
    waiting.clear();
    lastSentUs = C.TIME_UNSET;
    lastOwnUs = C.TIME_UNSET;
    lastShownUs = C.TIME_UNSET;
  }
}
