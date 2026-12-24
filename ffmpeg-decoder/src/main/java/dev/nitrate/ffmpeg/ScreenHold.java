package dev.nitrate.ffmpeg;

import android.os.Parcel;
import android.view.Surface;
import androidx.annotation.Nullable;

/**
 * Nitrate's own handle on the screen it draws to. Drawing a picture takes the screen for this app's
 * processor, and Android gives it back only when the handle that drew is gone, with no call to do it
 * sooner. Drawn through the player's own Surface, which lives as long as the player's view, the screen
 * stayed taken: every device decoder after Nitrate's failed to start on it ("Failed to connect to
 * surface, err -22"). So pictures are drawn through a copy, let go of with the decoder.
 * Used on the playback thread only.
 */
final class ScreenHold<S> {
  interface Copier<S> {
    S copy(S screen);
  }

  interface Closer<S> {
    void close(S copy);
  }

  private final Copier<S> copier;
  private final Closer<S> closer;
  @Nullable private S screen;
  @Nullable private S copy;

  ScreenHold(Copier<S> copier, Closer<S> closer) {
    this.copier = copier;
    this.closer = closer;
  }

  static ScreenHold<Surface> ofSurface() {
    return new ScreenHold<>(ScreenHold::copyOf, Surface::release);
  }

  /** The handle to draw to [to] with: the same one until the screen changes. */
  S on(S to) {
    if (screen != to || copy == null) {
      letGo();
      copy = copier.copy(to);
      screen = to;
    }
    return copy;
  }

  /** Gives the screen back, for another decoder to take. */
  void letGo() {
    S held = copy;
    copy = null;
    screen = null;
    if (held != null) closer.close(held);
  }

  /** Another handle on the same screen: what Android makes when a Surface is handed to another process. */
  private static Surface copyOf(Surface surface) {
    Parcel parcel = Parcel.obtain();
    try {
      surface.writeToParcel(parcel, 0);
      parcel.setDataPosition(0);
      return Surface.CREATOR.createFromParcel(parcel);
    } finally {
      parcel.recycle();
    }
  }
}
