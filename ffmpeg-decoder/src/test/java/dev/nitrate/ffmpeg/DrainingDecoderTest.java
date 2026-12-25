package dev.nitrate.ffmpeg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.C;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.DecoderOutputBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import org.junit.After;
import org.junit.Test;

/** The last pictures of a stream reach the player, however many the codec holds back. */
public class DrainingDecoderTest {
  private static final int BUFFERS = 4;
  private static final long LIMIT_MS = 10_000;

  private static final class Picture extends DecoderOutputBuffer {
    private FakeDecoder owner;

    @Override
    public void release() {
      owner.releaseOutputBuffer(this);
    }
  }

  /** Gives each picture [held] packets late, as a codec with that many extra threads does. */
  private static final class FakeDecoder extends DrainingDecoder<Picture, DecoderException> {
    private final int held;
    private final ArrayDeque<Long> inside = new ArrayDeque<>();
    private boolean ended;
    volatile int resets;
    volatile boolean failAtEnd;
    /** When set, the first of the last pictures waits here. */
    volatile CountDownLatch drainReached;
    volatile CountDownLatch drainGate;

    FakeDecoder(int held) {
      super(BUFFERS);
      this.held = held;
      List<Picture> outputs = new ArrayList<>();
      for (int i = 0; i < BUFFERS; i++) {
        Picture picture = new Picture();
        picture.owner = this;
        outputs.add(picture);
      }
      start(outputs, 16);
    }

    @Override
    public String getName() {
      return "fake";
    }

    @Override
    DecoderException decode(DecoderInputBuffer input, Picture output) {
      if (ended) return new DecoderException("A packet after the end");
      inside.add(input.timeUs);
      if (inside.size() > held) give(output);
      else output.shouldBeSkipped = true;
      return null;
    }

    @Override
    DecoderException startDraining() {
      ended = true;
      return failAtEnd ? new DecoderException("Failed at the end") : null;
    }

    @Override
    DecoderException drain(Picture output) {
      CountDownLatch gate = drainGate;
      if (gate != null) {
        drainReached.countDown();
        try {
          gate.await();
        } catch (InterruptedException e) {
          throw new IllegalStateException(e);
        }
      }
      if (inside.isEmpty()) output.addFlag(C.BUFFER_FLAG_END_OF_STREAM);
      else give(output);
      return null;
    }

    private void give(Picture output) {
      output.timeUs = inside.remove();
      output.shouldBeSkipped = !isAtLeastOutputStartTimeUs(output.timeUs);
    }

    @Override
    void reset() {
      inside.clear();
      ended = false;
      resets++;
    }

    @Override
    DecoderException unexpected(Throwable error) {
      return new DecoderException("Unexpected", error);
    }
  }

  private FakeDecoder decoder;

  @After
  public void release() {
    if (decoder != null) decoder.release();
  }

  private static boolean queue(FakeDecoder to, long timeUs, boolean end) throws DecoderException {
    DecoderInputBuffer input = to.dequeueInputBuffer();
    if (input == null) return false;
    if (end) input.addFlag(C.BUFFER_FLAG_END_OF_STREAM);
    else input.timeUs = timeUs;
    to.queueInputBuffer(input);
    return true;
  }

  /** Plays packets [from] until [to], then the end, as the renderer does: the times that came out. */
  private static List<Long> play(FakeDecoder decoder, long from, long to) throws Exception {
    List<Long> times = new ArrayList<>();
    long next = from;
    boolean ended = false;
    long deadline = System.currentTimeMillis() + LIMIT_MS;
    while (System.currentTimeMillis() < deadline) {
      Picture picture = decoder.dequeueOutputBuffer();
      if (picture != null) {
        boolean end = picture.isEndOfStream();
        if (!end) times.add(picture.timeUs);
        picture.release();
        if (end) return times;
        continue;
      }
      if (next < to) {
        if (queue(decoder, next, false)) next++;
      } else if (!ended) {
        ended = queue(decoder, 0, true);
      }
      Thread.sleep(0, 100_000);
    }
    throw new AssertionError("The end never came; so far " + times);
  }

  private static List<Long> times(long from, long to) {
    List<Long> all = new ArrayList<>();
    for (long t = from; t < to; t++) all.add(t);
    return all;
  }

  @Test
  public void everyPictureComesOutBeforeTheEnd() throws Exception {
    // None held, some, more than there are buffers, and more than there are packets.
    for (int held : new int[] {0, 1, 3, BUFFERS * 3, 100}) {
      decoder = new FakeDecoder(held);
      assertEquals("held " + held, times(0, 30), play(decoder, 0, 30));
      decoder.release();
    }
  }

  /** Waits, as the player does, until [count] pictures are ready or the stream has given all it has. */
  private static boolean waits(FakeDecoder decoder, int count) throws Exception {
    long deadline = System.currentTimeMillis() + LIMIT_MS;
    while (!decoder.hasWaiting(count) && System.currentTimeMillis() < deadline) Thread.sleep(1);
    return decoder.hasWaiting(count);
  }

  @Test
  public void playbackCanWaitForPictures() throws Exception {
    decoder = new FakeDecoder(0);
    assertFalse(decoder.hasWaiting(1));
    for (int i = 0; i < 3; i++) queue(decoder, i, false);
    assertTrue(waits(decoder, 3));
    assertFalse(decoder.hasWaiting(4));
    decoder.flush();
    assertFalse(decoder.hasWaiting(1));
  }

  @Test
  public void aStreamThatEndsSoonIsNotWaitedFor() throws Exception {
    decoder = new FakeDecoder(1);
    queue(decoder, 0, false);
    queue(decoder, 0, true);
    assertTrue(waits(decoder, 100));
  }

  @Test
  public void anEmptyStreamJustEnds() throws Exception {
    decoder = new FakeDecoder(3);
    assertEquals(times(0, 0), play(decoder, 0, 0));
  }

  @Test
  public void lastPicturesBeforeTheStartAreLeftOut() throws Exception {
    decoder = new FakeDecoder(8);
    decoder.setOutputStartTimeUs(25);
    assertEquals(times(25, 30), play(decoder, 0, 30));
  }

  @Test
  public void playsAgainAfterTheEnd() throws Exception {
    decoder = new FakeDecoder(5);
    play(decoder, 0, 10);
    decoder.flush();
    decoder.setOutputStartTimeUs(100);
    assertEquals(times(100, 120), play(decoder, 100, 120));
    assertEquals(1, decoder.resets);
    // Without a flush in between, too.
    assertEquals(times(200, 210), play(decoder, 200, 210));
    assertEquals(2, decoder.resets);
  }

  @Test
  public void seekingWhileTheLastPicturesComeOutForgetsThem() throws Exception {
    decoder = new FakeDecoder(3);
    decoder.drainReached = new CountDownLatch(1);
    decoder.drainGate = new CountDownLatch(1);
    for (int i = 0; i < 3; i++) assertTrue(queue(decoder, i, false));
    assertTrue(queue(decoder, 0, true));
    decoder.drainReached.await();
    decoder.flush();
    CountDownLatch gate = decoder.drainGate;
    decoder.drainGate = null;
    gate.countDown();
    assertEquals(times(50, 60), play(decoder, 50, 60));
  }

  @Test
  public void releasingWithTheLastPicturesUnreadDoesNotHang() throws Exception {
    decoder = new FakeDecoder(20);
    long deadline = System.currentTimeMillis() + LIMIT_MS;
    for (int i = 0; i < 20 && System.currentTimeMillis() < deadline; ) {
      if (queue(decoder, i, false)) i++;
    }
    while (!queue(decoder, 0, true) && System.currentTimeMillis() < deadline) Thread.sleep(1);
    Thread done = new Thread(decoder::release);
    done.start();
    done.join(LIMIT_MS);
    assertTrue(!done.isAlive());
  }

  @Test
  public void aFailureAtTheEndIsReported() {
    decoder = new FakeDecoder(3);
    decoder.failAtEnd = true;
    DecoderException error = assertThrows(DecoderException.class, () -> play(decoder, 0, 5));
    assertEquals("Failed at the end", error.getMessage());
  }
}
