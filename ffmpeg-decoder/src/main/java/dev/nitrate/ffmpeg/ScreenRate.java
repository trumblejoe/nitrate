package dev.nitrate.ffmpeg;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.SystemClock;
import android.view.Display;
import androidx.annotation.Nullable;

/** How long the screen's refresh lasts, looked up twice a second at most. Used on the playback thread only. */
final class ScreenRate {
  private static final long EVERY_MS = 500;

  @Nullable private final DisplayManager displays;
  private long refreshNs;
  private long readAtMs;

  ScreenRate(Context context) {
    displays = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
  }

  /** 0 when it can't be read. */
  long refreshNs() {
    long now = SystemClock.elapsedRealtime();
    if (refreshNs == 0 || now - readAtMs > EVERY_MS) {
      Display display = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
      float rate = display == null ? 0 : display.getRefreshRate();
      refreshNs = rate > 0 ? (long) (1e9 / rate) : 0;
      readAtMs = now;
    }
    return refreshNs;
  }
}
