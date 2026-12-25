package dev.nitrate.ffmpeg;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.SystemClock;
import android.view.Display;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.video.VideoFrameReleaseHelper;

/**
 * The moment each of Nitrate's pictures is to appear, as Media3 works it out for the device's own decoders
 * ({@link VideoFrameReleaseHelper}). Media3's renderer for software decoders gives the screen none, and the
 * screen then shows such pictures one a refresh in the order they came, never leaving one out: with a film
 * at the screen's own rate, once the picture trails the sound it does so for good. With a moment, the screen
 * shows each one then, and passes over one whose successor is due. Used on the playback thread only.
 */
@UnstableApi
final class ScreenPace {
  /** Pictures the screen has room for: on it, waiting for it, and the one being drawn. */
  static final int ROOM = 6;
  /** Without that room, handing one over sooner would make the playback thread wait for some. */
  private static final long SHORT_LEAD_NS = 20_000_000;
  /** As Media3 does for the device's decoders, at the least. */
  private static final long LEAST_LEAD_NS = 50_000_000;
  private static final long REFRESH_RATE_EVERY_MS = 500;

  private final VideoFrameReleaseHelper helper;
  @Nullable private final DisplayManager displays;
  private boolean roomy;
  private long refreshNs;
  private long refreshReadAtMs;
  /** The picture in turn: its moment on the screen, 0 for at once, and by the sound's clock, 0 when not known. */
  private long showAtNs;
  private long dueNs;

  ScreenPace(Context context) {
    helper = new VideoFrameReleaseHelper(context);
    // The app itself tells the screen the film's rate.
    helper.setChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
    displays = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
  }

  void started() {
    helper.onStarted();
    atOnce();
  }

  void stopped() {
    helper.onStopped();
    atOnce();
  }

  void moved() {
    helper.onPositionReset();
    atOnce();
  }

  void speed(float speed) {
    helper.onPlaybackSpeed(speed);
  }

  /** The picture at [timeUs] is due in [earlyUs], counted from [elapsedRealtimeUs]: whether to hand it over now. */
  boolean isTime(long timeUs, long earlyUs, long elapsedRealtimeUs) {
    long now = System.nanoTime();
    dueNs = now + (earlyUs - (SystemClock.elapsedRealtime() * 1000 - elapsedRealtimeUs)) * 1000;
    showAtNs = helper.adjustReleaseTime(dueNs, timeUs, C.TIME_UNSET, 0);
    return showAtNs - now <= leadNs(refreshNs(), roomy);
  }

  /** Whether the screen now drawn to took {@link #ROOM}. */
  void room(boolean has) {
    roomy = has;
  }

  /**
   * How long before its moment a picture is handed over; the screen keeps it until then. Android collects
   * pictures once a refresh, up to nearly two before they appear, at a point no app is told: one that comes
   * just after it leaves the last picture up for two refreshes and is then passed over for the next.
   */
  static long leadNs(long refreshNs, boolean roomy) {
    return roomy ? Math.max(LEAST_LEAD_NS, refreshNs * 5 / 2) : SHORT_LEAD_NS;
  }

  /** The picture in turn is to go at once: it's late already, or the first. */
  void atOnce() {
    showAtNs = 0;
    dueNs = 0;
  }

  /** When the picture in turn is to appear (System.nanoTime). */
  long showAtNs() {
    return showAtNs != 0 ? showAtNs : System.nanoTime();
  }

  long dueNs() {
    return dueNs;
  }

  long refreshNs() {
    long now = SystemClock.elapsedRealtime();
    if (refreshNs == 0 || now - refreshReadAtMs > REFRESH_RATE_EVERY_MS) {
      Display display = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
      float rate = display == null ? 0 : display.getRefreshRate();
      refreshNs = rate > 0 ? (long) (1e9 / rate) : 0;
      refreshReadAtMs = now;
    }
    return refreshNs;
  }
}
