using Microsoft.Extensions.Logging.Abstractions;
using Raven.Companion.Scanning;
using Xunit;

namespace Raven.Companion.Tests;

public class TaskRunTests
{
    [Fact]
    public async Task TheGateTellsTheRunHowLongEachReadWaitedAndRead()
    {
        var gate = new ReadGate();
        var run = new TaskRun("Test", NullLogger.Instance, TimeSpan.FromMinutes(2));
        // Another task holds the gate first, until this one has waited for it a while.
        var other = Task.Run(() => gate.RunAsync(async () =>
        {
            while (gate.Waiting == 0)
            {
                await Task.Delay(5);
            }

            await Task.Delay(150);
        }));
        while (!gate.Busy)
        {
            await Task.Delay(5);
        }

        using (var title = run.Title("Episode 1", null, CancellationToken.None))
        {
            await gate.RunAsync(() => Task.Delay(100, title.Token), title.Token);
            Assert.Equal(1, title.Reads);
            Assert.True(title.Held >= TimeSpan.FromMilliseconds(90), "the read was timed");
        }

        await other;
        Assert.True(run.Waiting >= TimeSpan.FromMilliseconds(100), $"waited {run.Waiting}");
        Assert.True(run.Reading >= TimeSpan.FromMilliseconds(90), $"read {run.Reading}");
        Assert.Equal("Episode 1", run.Slowest?.Name);
        run.Finish();
    }

    [Fact]
    public async Task ATitleReadingPastItsLimitIsStoppedButWaitingDoesNotCount()
    {
        var gate = new ReadGate();
        var run = new TaskRun("Test", NullLogger.Instance, TimeSpan.FromMinutes(2));

        // Waiting 2 s for the gate, then reading 10 ms, is within a 1 s limit (wide, for a busy build machine).
        var other = Task.Run(() => gate.RunAsync(() => Task.Delay(2000)));
        while (!gate.Busy)
        {
            await Task.Delay(5);
        }

        using (var quick = run.Title("Quick", null, CancellationToken.None, limit: TimeSpan.FromSeconds(1)))
        {
            await gate.RunAsync(() => Task.Delay(10, quick.Token), quick.Token);
            Assert.False(quick.TimedOut);
        }

        await other;

        // A read that hangs is stopped at the limit, as a time-out rather than the run being cancelled.
        using var hung = run.Title("Hung", null, CancellationToken.None, limit: TimeSpan.FromMilliseconds(150));
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => gate.RunAsync(() => Task.Delay(TimeSpan.FromSeconds(30), hung.Token), hung.Token));
        Assert.True(hung.TimedOut);
        Assert.StartsWith("stopped after", hung.TimedOutWhy.English, StringComparison.Ordinal);
        Assert.False(gate.Busy);
    }

    [Fact]
    public void TheSummarySaysWhatTheRunDid()
    {
        var run = new TaskRun("Credit scenes", NullLogger.Instance, TimeSpan.FromMinutes(5))
        {
            Looked = 3853, AlreadyDone = 3812, Read = 41, Failed = 2, Later = 640,
        };
        run.Count("seasons compared", 4);
        var summary = run.Summary();
        Assert.StartsWith("3,853 looked at, 3,812 already done, 41 read, 2 failed, 640 wait for later nights, 4 seasons compared; ", summary, StringComparison.Ordinal);
        Assert.Contains("reading", summary, StringComparison.Ordinal);
        Assert.Contains("waiting for other tasks", summary, StringComparison.Ordinal);
        run.Finish();
    }

    [Fact]
    public void ALargeFileGetsLongerToRead()
    {
        Assert.Equal(TaskRun.FileLimit, TaskRun.LimitFor(4_000_000_000));
        // 80 GB at the slowest speed allowed: over an hour.
        Assert.True(TaskRun.LimitFor(80_000_000_000) > TimeSpan.FromHours(1));
        Assert.Equal(TimeSpan.FromMinutes(2), TaskRun.SlowAfter(TimeSpan.FromMinutes(2), 1_000_000_000));
        Assert.Equal("48 s", TaskRun.Duration(TimeSpan.FromSeconds(48)));
        Assert.Equal("6.1 min", TaskRun.Duration(TimeSpan.FromMinutes(6.1)));
        Assert.Equal("1 h 52 min", TaskRun.Duration(TimeSpan.FromMinutes(112)));
    }
}
