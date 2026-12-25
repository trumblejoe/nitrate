package dev.nitrate.ffmpeg;

import android.os.Process;
import androidx.annotation.GuardedBy;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.Decoder;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.DecoderOutputBuffer;
import java.util.ArrayDeque;
import java.util.concurrent.Executor;

/**
 * A decoder with its own thread and buffers, for codecs that give pictures some packets late (to
 * put them in display order, or because several threads each hold one). While packets come in, each
 * gives at most one picture. When the stream ends, every picture the codec still holds is handed
 * out before the end is announced. Media3's SimpleDecoder gives one output per input and never
 * asks the codec at the end, so those last pictures would be lost.
 *
 * <p>The codec itself ({@link #decode}, {@link #startDraining}, {@link #drain}, {@link #reset}) is
 * only used on the decoding thread.
 */
@UnstableApi
abstract class DrainingDecoder<O extends DecoderOutputBuffer, E extends DecoderException>
    implements Decoder<DecoderInputBuffer, O, E> {

  private final Object lock = new Object();
  private final Thread thread = new Thread(this::run, "Nitrate:VideoDecoder");
  private final int inputBufferCount;

  @GuardedBy("lock") private final ArrayDeque<DecoderInputBuffer> freeInputs = new ArrayDeque<>();
  @GuardedBy("lock") private final ArrayDeque<DecoderInputBuffer> queuedInputs = new ArrayDeque<>();
  @GuardedBy("lock") private final ArrayDeque<O> freeOutputs = new ArrayDeque<>();
  @GuardedBy("lock") private final ArrayDeque<O> queuedOutputs = new ArrayDeque<>();
  @GuardedBy("lock") @Nullable private DecoderInputBuffer dequeuedInput;
  @GuardedBy("lock") @Nullable private E failure;
  /** Flushed since the codec was last used: it's reset before its next packet. */
  @GuardedBy("lock") private boolean flushed;
  /** The end of the stream was reached: the codec is giving its last pictures. */
  @GuardedBy("lock") private boolean draining;
  @GuardedBy("lock") private boolean released;
  @GuardedBy("lock") private int skippedOutputs;
  @GuardedBy("lock") private long outputStartTimeUs = C.TIME_UNSET;
  @GuardedBy("lock") @Nullable private Callback callback;
  @GuardedBy("lock") @Nullable private Executor callbackExecutor;

  /** The codec was told the stream ended, and takes no packet until it's reset (decoding thread only). */
  private boolean codecEnded;

  DrainingDecoder(int inputBuffers) {
    inputBufferCount = inputBuffers;
    for (int i = 0; i < inputBuffers; i++) {
      freeInputs.add(new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT));
    }
  }

  /** Starts decoding into [outputs]; called once, when the codec is open. */
  final void start(Iterable<O> outputs, int inputSize) {
    synchronized (lock) {
      for (O output : outputs) freeOutputs.add(output);
      for (DecoderInputBuffer input : freeInputs) input.ensureSpaceForWrite(inputSize);
    }
    thread.start();
  }

  /**
   * Gives the codec one packet and fills [output] with a picture, or marks it {@code
   * shouldBeSkipped} when none is ready.
   */
  @Nullable
  abstract E decode(DecoderInputBuffer input, O output);

  /** Tells the codec the stream has ended. */
  @Nullable
  abstract E startDraining();

  /**
   * Fills [output] with the next picture the codec still holds (marked {@code shouldBeSkipped} if
   * it isn't to be shown), or flags it as the end of the stream when there are none left.
   */
  @Nullable
  abstract E drain(O output);

  /** Forgets everything given to the codec so far. */
  abstract void reset();

  /** Wraps something thrown while decoding. */
  abstract E unexpected(Throwable error);

  /** Whether a picture at [timeUs] is to be shown, or comes before where playback starts. */
  final boolean isAtLeastOutputStartTimeUs(long timeUs) {
    synchronized (lock) {
      return outputStartTimeUs == C.TIME_UNSET || timeUs >= outputStartTimeUs;
    }
  }

  @Override
  public final void setOutputStartTimeUs(long timeUs) {
    synchronized (lock) {
      if (freeInputs.size() != inputBufferCount && !flushed) throw new IllegalStateException();
      outputStartTimeUs = timeUs;
    }
  }

  @Override
  public final void setCallback(@Nullable Callback callback, Executor executor) {
    synchronized (lock) {
      this.callback = callback;
      callbackExecutor = executor;
    }
  }

  @Nullable
  @Override
  public final DecoderInputBuffer dequeueInputBuffer() throws E {
    synchronized (lock) {
      throwFailure();
      if (dequeuedInput != null) throw new IllegalStateException();
      dequeuedInput = freeInputs.pollLast();
      return dequeuedInput;
    }
  }

  @Override
  public final void queueInputBuffer(DecoderInputBuffer input) throws E {
    synchronized (lock) {
      throwFailure();
      if (input != dequeuedInput) throw new IllegalArgumentException();
      dequeuedInput = null;
      queuedInputs.add(input);
      lock.notifyAll();
    }
  }

  @Nullable
  @Override
  public final O dequeueOutputBuffer() throws E {
    synchronized (lock) {
      throwFailure();
      return queuedOutputs.poll();
    }
  }

  /** Whether [count] pictures are decoded and waiting, or all there are before the end of the stream. */
  final boolean hasWaiting(int count) {
    synchronized (lock) {
      return queuedOutputs.size() >= count || (!queuedOutputs.isEmpty() && queuedOutputs.getLast().isEndOfStream());
    }
  }

  /** The pictures decoded and waiting. */
  final int waiting() {
    synchronized (lock) {
      return queuedOutputs.size();
    }
  }

  /** Takes back a buffer that has been shown or skipped. */
  final void releaseOutputBuffer(O output) {
    synchronized (lock) {
      output.clear();
      freeOutputs.add(output);
      lock.notifyAll();
    }
  }

  @Override
  public final void flush() {
    synchronized (lock) {
      flushed = true;
      draining = false;
      skippedOutputs = 0;
      if (dequeuedInput != null) freeInput(dequeuedInput);
      dequeuedInput = null;
      while (!queuedInputs.isEmpty()) freeInput(queuedInputs.remove());
      while (!queuedOutputs.isEmpty()) queuedOutputs.remove().release();
    }
  }

  /** Stops the decoding thread; the codec can be closed once this returns. */
  @Override
  public void release() {
    synchronized (lock) {
      released = true;
      lock.notifyAll();
    }
    boolean interrupted = false;
    while (true) {
      try {
        thread.join();
        break;
      } catch (InterruptedException e) {
        // The codec mustn't be closed under the thread using it, so keep waiting.
        interrupted = true;
      }
    }
    if (interrupted) Thread.currentThread().interrupt();
  }

  private void run() {
    // As the codec's own threads have from the player's: at the usual priority, whatever else the app is
    // doing (a page being built, memory being cleared) takes its turn from the picture.
    Process.setThreadPriority(Process.THREAD_PRIORITY_VIDEO);
    try {
      while (step()) {}
    } catch (InterruptedException e) {
      throw new IllegalStateException(e); // Nothing interrupts this thread.
    }
  }

  /** Takes one packet, or one of the last pictures; false when decoding is over. */
  private boolean step() throws InterruptedException {
    @Nullable DecoderInputBuffer input;
    O output;
    boolean reset;
    synchronized (lock) {
      while (!released && (freeOutputs.isEmpty() || (!draining && queuedInputs.isEmpty()))) lock.wait();
      if (released) return false;
      input = draining ? null : queuedInputs.remove();
      output = freeOutputs.removeLast();
      reset = flushed;
      flushed = false;
    }

    boolean ending = input != null && input.isEndOfStream();
    @Nullable E error;
    try {
      if (input != null && (reset || codecEnded)) {
        reset();
        codecEnded = false;
      }
      if (input == null) {
        error = drain(output);
      } else if (ending) {
        codecEnded = true;
        error = startDraining();
      } else {
        error = decode(input, output);
      }
    } catch (RuntimeException | OutOfMemoryError e) {
      error = unexpected(e);
    }

    synchronized (lock) {
      if (error != null) {
        failure = error;
        notifyCallback(true);
        return false;
      }
      if (flushed) {
        output.release();
      } else if (ending) {
        draining = true;
        output.release();
      } else if (output.shouldBeSkipped) {
        skippedOutputs++;
        output.release();
      } else {
        if (output.isEndOfStream()) draining = false;
        output.skippedOutputBufferCount = skippedOutputs;
        skippedOutputs = 0;
        queuedOutputs.add(output);
        notifyCallback(true);
      }
      if (input != null) {
        freeInput(input);
        notifyCallback(false);
      }
    }
    return true;
  }

  @GuardedBy("lock")
  private void freeInput(DecoderInputBuffer input) {
    input.clear();
    freeInputs.add(input);
  }

  @GuardedBy("lock")
  private void throwFailure() throws E {
    if (failure != null) throw failure;
  }

  @GuardedBy("lock")
  private void notifyCallback(boolean output) {
    Callback to = callback;
    if (to == null || callbackExecutor == null) return;
    callbackExecutor.execute(output ? to::onOutputBufferAvailable : to::onInputBufferAvailable);
  }
}
