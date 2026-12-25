package dev.nitrate.ffmpeg;

import android.content.Context;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Surface;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.CryptoConfig;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.VideoDecoderOutputBuffer;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.RendererCapabilities;
import androidx.media3.exoplayer.video.DecoderVideoRenderer;
import androidx.media3.exoplayer.video.VideoRendererEventListener;
import java.util.Objects;

/**
 * Plays video Nitrate decodes in software ({@link FfmpegVideoDecoder}). Added after the device's
 * own (MediaCodec) renderer, so it's only used when the device can't decode the video itself.
 * Software decoding keeps to 1080p; larger pictures are reported as beyond its means.
 */
@UnstableApi
public final class FfmpegVideoRenderer extends DecoderVideoRenderer {
  private static final int MAX_WIDTH = 1920;
  private static final int MAX_HEIGHT = 1088;
  /** Later than this, Media3 drops a picture. */
  private static final long MAX_LATE_US = 30_000;
  /** The longest playback waits for its cushion of pictures: any longer is felt, so it starts with what it has. */
  private static final long CUSHION_WAIT_MS = 400;

  private final PictureCounts counts;
  private final ScreenHold<Surface> screen = ScreenHold.ofSurface();
  private final ScreenPace pace;
  private final ScreenWatch watch;
  /** The screen last given room for pictures to wait on. */
  @Nullable private Surface roomFor;
  @Nullable private FfmpegVideoDecoder decoder;
  /** Where playback was at this look and the last, and when this look began. */
  private long positionUs = C.TIME_UNSET;
  private long lastPositionUs = C.TIME_UNSET;
  private long lookedAtUs;
  /** Playback here has its cushion of decoded pictures, or has started without it. */
  private boolean cushioned;
  /** When all but the cushion was ready, or 0. */
  private long waitingSinceMs;
  /** When this title, or the place moved to in it, began (elapsedRealtime); 0 while this renderer isn't the one in use. */
  private volatile long beganAtMs;

  public FfmpegVideoRenderer(Context context, long allowedJoiningTimeMs, @Nullable Handler eventHandler,
      @Nullable VideoRendererEventListener eventListener, int maxDroppedFramesToNotify, PictureCounts counts) {
    super(allowedJoiningTimeMs, eventHandler, eventListener, maxDroppedFramesToNotify);
    this.counts = counts;
    pace = new ScreenPace(context);
    watch = new ScreenWatch(counts);
  }

  @Override
  public String getName() {
    return "NitrateFfmpegVideoRenderer";
  }

  @Override
  public @RendererCapabilities.Capabilities int supportsFormat(Format format) {
    if (!FfmpegVideoDecoder.supports(format.sampleMimeType)) {
      return RendererCapabilities.create(FfmpegVideoDecoder.codecName(format.sampleMimeType) == null
          ? C.FORMAT_UNSUPPORTED_TYPE : C.FORMAT_UNSUPPORTED_SUBTYPE);
    }
    if (format.cryptoType != C.CRYPTO_TYPE_NONE) return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_DRM);
    boolean fits = (format.width == Format.NO_VALUE || format.width <= MAX_WIDTH)
        && (format.height == Format.NO_VALUE || format.height <= MAX_HEIGHT);
    return RendererCapabilities.create(
        fits ? C.FORMAT_HANDLED : C.FORMAT_EXCEEDS_CAPABILITIES,
        ADAPTIVE_SEAMLESS,
        TUNNELING_NOT_SUPPORTED);
  }

  @Override
  protected FfmpegVideoDecoder createDecoder(Format format, @Nullable CryptoConfig cryptoConfig)
      throws FfmpegVideoDecoder.Error {
    FfmpegVideoDecoder created = new FfmpegVideoDecoder(format, threads(), counts);
    decoder = created;
    return created;
  }

  /**
   * Decoding threads: one per core, up to 8. Android counts only the cores awake at that moment
   * (a box at rest parks some), so the cores the chip has are read too, and the larger used: the
   * decoder's threads start as the film does, when every core is wanted.
   */
  static int threads() {
    int online = Runtime.getRuntime().availableProcessors();
    return Math.max(1, Math.min(Math.max(online, possibleCores()), 8));
  }

  /** The cores the chip has ("0-7" in /sys/devices/system/cpu/possible → 8), or 0 when it can't be read. */
  static int possibleCores() {
    try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/sys/devices/system/cpu/possible"))) {
      return countCores(r.readLine());
    } catch (Exception e) {
      return 0;
    }
  }

  /** Counts a kernel CPU list: "0-3,6" → 5. */
  static int countCores(@Nullable String list) {
    if (list == null) return 0;
    int count = 0;
    for (String part : list.trim().split(",")) {
      if (part.isEmpty()) continue;
      int dash = part.indexOf('-');
      try {
        count += dash < 0 ? 1 : Integer.parseInt(part.substring(dash + 1).trim()) - Integer.parseInt(part.substring(0, dash).trim()) + 1;
      } catch (NumberFormatException e) {
        return 0;
      }
    }
    return count;
  }

  @Override
  protected void onEnabled(boolean joining, boolean mayRenderStartOfStream) throws ExoPlaybackException {
    super.onEnabled(joining, mayRenderStartOfStream);
    cushioned = false;
    waitingSinceMs = 0;
    beganAtMs = SystemClock.elapsedRealtime();
  }

  @Override
  protected void onDisabled() {
    beganAtMs = 0;
    super.onDisabled();
  }

  /** How long ago the title, or the place moved to in it, began playing here; -1 when it isn't decoded here. Any thread. */
  public long sinceBeganMs() {
    long began = beganAtMs;
    return began == 0 ? -1 : SystemClock.elapsedRealtime() - began;
  }

  /**
   * Media3 is ready with one picture drawn. The first seconds are the hardest (the download, the page and
   * the decoder all want the processor), so a title starts with a cushion of decoded pictures instead.
   * Moving about in it doesn't wait for one: a skip is to feel immediate.
   */
  @Override
  public boolean isReady() {
    if (!super.isReady()) return false;
    if (cushioned || getState() == STATE_STARTED || decoder == null) return true;
    long now = SystemClock.elapsedRealtime();
    if (waitingSinceMs == 0) waitingSinceMs = now;
    cushioned = decoder.hasWaiting(FfmpegVideoDecoder.CUSHION) || now - waitingSinceMs >= CUSHION_WAIT_MS;
    if (cushioned) {
      counts.cushionMs = now - waitingSinceMs;
      counts.cushion = decoder.waiting();
      counts.firstPictureMs = waitingSinceMs - beganAtMs;
    }
    return cushioned;
  }

  @Override
  protected void onStarted() {
    super.onStarted();
    cushioned = true;
    pace.started();
  }

  @Override
  protected void onStopped() {
    pace.stopped();
    watch.moved();
    super.onStopped();
  }

  @Override
  protected void onPositionReset(long positionUs, boolean joining, boolean sampleStreamIsResetToKeyFrame) throws ExoPlaybackException {
    super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame);
    pace.moved();
    watch.moved();
    this.positionUs = C.TIME_UNSET;
    beganAtMs = SystemClock.elapsedRealtime();
  }

  @Override
  public void setPlaybackSpeed(float currentPlaybackSpeed, float targetPlaybackSpeed) throws ExoPlaybackException {
    super.setPlaybackSpeed(currentPlaybackSpeed, targetPlaybackSpeed);
    pace.speed(currentPlaybackSpeed);
  }

  @Override
  public void render(long positionUs, long elapsedRealtimeUs) throws ExoPlaybackException {
    lastPositionUs = this.positionUs;
    this.positionUs = positionUs;
    lookedAtUs = elapsedRealtimeUs;
    super.render(positionUs, elapsedRealtimeUs);
  }

  /**
   * Media3's own rule for showing a late picture so that the screen isn't still for long, which is
   * counted, as Media3 says nothing of it; and otherwise whether the picture's moment has come
   * ({@link ScreenPace}), which can be earlier than Media3's 30 ms ahead.
   */
  @Override
  protected boolean shouldForceRenderOutputBuffer(long earlyUs, long elapsedSinceLastRenderUs) {
    boolean force = super.shouldForceRenderOutputBuffer(earlyUs, elapsedSinceLastRenderUs);
    if (force) {
      counts.late.incrementAndGet();
      counts.behind(-earlyUs);
      pace.atOnce();
      return true;
    }
    // Too late (Media3 drops it), or playback hasn't got going yet.
    if (earlyUs < -MAX_LATE_US || lastPositionUs == C.TIME_UNSET || lastPositionUs == positionUs) {
      pace.atOnce();
      return false;
    }
    return pace.isTime(positionUs + earlyUs, earlyUs, lookedAtUs);
  }

  @Override
  protected boolean shouldDropOutputBuffer(long earlyUs, long elapsedRealtimeUs) {
    boolean drop = super.shouldDropOutputBuffer(earlyUs, elapsedRealtimeUs);
    if (drop) counts.behind(-earlyUs);
    return drop;
  }

  @Override
  protected void renderOutputBufferToSurface(VideoDecoderOutputBuffer outputBuffer, Surface surface)
      throws FfmpegVideoDecoder.Error {
    long start = System.nanoTime();
    try {
      Surface to = screen.on(surface);
      if (to != roomFor) {
        pace.room(FfmpegVideoDecoder.makeRoom(to, ScreenPace.ROOM));
        roomFor = to;
      }
      long frame = FfmpegVideoDecoder.renderToSurface(outputBuffer, to, pace.showAtNs());
      counts.drawn(System.nanoTime() - start);
      // Only pictures with a moment of their own are measured against it.
      if (pace.dueNs() == 0) watch.moved();
      else watch.handed(frame, pace.dueNs(), pace.refreshNs(), f -> FfmpegVideoDecoder.shownAt(to, f));
      pace.atOnce();
    } finally {
      outputBuffer.release();
    }
  }

  /** The player gave another screen, or took this one away: someone else may want it. */
  @Override
  public void handleMessage(int messageType, @Nullable Object message) throws ExoPlaybackException {
    if (messageType == MSG_SET_VIDEO_OUTPUT) {
      screen.letGo();
      watch.moved();
    }
    super.handleMessage(messageType, message);
  }

  /** Done with, whether for good or for another format: the device's own decoder may be next. */
  @Override
  protected void releaseDecoder() {
    super.releaseDecoder();
    decoder = null;
    screen.letGo();
  }

  @Override
  protected void setDecoderOutputMode(@C.VideoOutputMode int outputMode) {
    if (decoder != null) decoder.setOutputMode(outputMode);
  }

  @Override
  protected DecoderReuseEvaluation canReuseDecoder(String decoderName, Format oldFormat, Format newFormat) {
    boolean same = Objects.equals(oldFormat.sampleMimeType, newFormat.sampleMimeType)
        && oldFormat.initializationDataEquals(newFormat);
    return new DecoderReuseEvaluation(decoderName, oldFormat, newFormat,
        same ? DecoderReuseEvaluation.REUSE_RESULT_YES_WITHOUT_RECONFIGURATION : DecoderReuseEvaluation.REUSE_RESULT_NO,
        same ? 0 : DecoderReuseEvaluation.DISCARD_REASON_INITIALIZATION_DATA_CHANGED);
  }
}
