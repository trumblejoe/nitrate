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
 * When to hand each of Nitrate's pictures to the screen. Media3's renderer for software decoders hands
 * one over as soon as it's under 30 ms early, at no particular moment of the screen's refresh. With a
 * film at the screen's own rate two then land in one refresh, and as the screen takes one a refresh in
 * order, those waiting never get fewer: the picture trails the sound by a refresh or two, and once
 * there's no room to draw the next, pictures are dropped. So each is timed to a refresh, as Media3 does
 * for the device's own decoders ({@link VideoFrameReleaseHelper}), and one that has none of its own is
 * left out rather than made to wait. Used on the playback thread only.
 */
@UnstableApi
final class ScreenPace {
  /** The longest the playback thread waits for a picture's moment: it looks again every 10 ms anyway. */
  static final long LOOK_AHEAD_NS = 11_000_000;
  private static final long MAX_WAIT_NS = 20_000_000;
  private static final long REFRESH_RATE_EVERY_MS = 500;

  private final VideoFrameReleaseHelper helper;
  @Nullable private final DisplayManager displays;
  private long refreshNs;
  private long refreshReadAtMs;
  /** Pictures to show after leaving one out: more often than this and the times are wrong, not the screen. */
  static final int BETWEEN_LEAVING_OUT = 24;
  private int sinceLeftOut = BETWEEN_LEAVING_OUT;
  /** When the last picture was handed over, 0 for none since playing began. */
  private long lastHandedNs;
  /** When the picture in turn is to be handed over, 0 for at once. */
  private long handAtNs;

  ScreenPace(Context context) {
    helper = new VideoFrameReleaseHelper(context);
    // The app itself tells the screen the film's rate.
    helper.setChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
    displays = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
  }

  void started() {
    helper.onStarted();
    lastHandedNs = 0;
    handAtNs = 0;
  }

  void stopped() {
    helper.onStopped();
    handAtNs = 0;
  }

  void moved() {
    helper.onPositionReset();
    handAtNs = 0;
  }

  void speed(float speed) {
    helper.onPlaybackSpeed(speed);
  }

  /** The picture at [timeUs] is due in [earlyUs], counted from [elapsedRealtimeUs]: whether to draw it now. */
  boolean isTime(long timeUs, long earlyUs, long elapsedRealtimeUs) {
    long now = System.nanoTime();
    long dueNs = now + (earlyUs - (SystemClock.elapsedRealtime() * 1000 - elapsedRealtimeUs)) * 1000;
    handAtNs = helper.adjustReleaseTime(dueNs, timeUs, C.TIME_UNSET, 0);
    return handAtNs - now <= LOOK_AHEAD_NS;
  }

  /**
   * Whether to leave the picture in turn out: it would only wait behind the last one for the same refresh.
   * A film and a screen at nearly one rate need that now and then; a file whose times bunch up would lose
   * half its pictures, so never often.
   */
  boolean leaveOut() {
    if (sinceLeftOut < BETWEEN_LEAVING_OUT || handAtNs == 0 || lastHandedNs == 0) return false;
    if (!crowded(lastHandedNs, handAtNs, refreshNs())) return false;
    sinceLeftOut = 0;
    return true;
  }

  /** Waits for the picture's moment, a few milliseconds at most. */
  void await() {
    long waitNs = Math.min(handAtNs - System.nanoTime(), MAX_WAIT_NS);
    if (handAtNs != 0 && waitNs > 1_000_000) SystemClock.sleep(waitNs / 1_000_000);
  }

  void handed() {
    lastHandedNs = System.nanoTime();
    sinceLeftOut++;
    handAtNs = 0;
  }

  /** The next picture is to go at once: it's late already, or the first. */
  void atOnce() {
    handAtNs = 0;
  }

  /**
   * Pictures are handed over 80 % of a refresh ahead of the one they're for ([handAtNs]), so the refresh
   * before it falls 20 % of one before that: a last picture handed over later than that takes this one's.
   */
  static boolean crowded(long lastHandedNs, long handAtNs, long refreshNs) {
    return refreshNs > 0 && lastHandedNs > handAtNs - refreshNs / 5;
  }

  private long refreshNs() {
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
