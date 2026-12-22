using MediaBrowser.Model.Tasks;
using Microsoft.Extensions.Logging.Abstractions;
using Nitrate.Companion.Scanning;
using Nitrate.Companion.Tracks;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>The nightly file-reading tasks stop while anyone is watching and carry on afterwards.</summary>
public class QuietTaskTests
{
    private static readonly TimeSpan Limit = TimeSpan.FromSeconds(20);
    private volatile bool _watching;

    private QuietTask Quiet(Func<CancellationToken, Task> run) => new(
        SmartCollectionTriggerTests.Fake.Of<IScheduledTask>(f => f.Answers["ExecuteAsync"] = args => run((CancellationToken)args![1]!)),
        () => _watching,
        TimeSpan.FromMilliseconds(10),
        NullLogger.Instance);

    [Fact]
    public async Task ItStopsAsSomeoneStartsWatchingAndCarriesOnAfterwards()
    {
        var started = new TaskCompletionSource();
        var stopped = new TaskCompletionSource();
        var runs = 0;
        var task = Quiet(async token =>
        {
            if (Interlocked.Increment(ref runs) > 1)
            {
                return;
            }

            started.SetResult();
            using var registration = token.Register(() => stopped.TrySetResult());
            await Task.Delay(Timeout.Infinite, token);
        }).ExecuteAsync(new Progress<double>(), default);
        await started.Task.WaitAsync(Limit);
        _watching = true;
        await stopped.Task.WaitAsync(Limit);
        await Task.Delay(100);
        Assert.False(task.IsCompleted);
        Assert.Equal(1, runs);
        _watching = false;
        await task.WaitAsync(Limit);
        Assert.Equal(2, runs);
    }

    [Fact]
    public async Task StoppingTheTaskStopsItEvenWhileItWaits()
    {
        _watching = true;
        using var stop = new CancellationTokenSource();
        var task = Quiet(_ => Task.CompletedTask).ExecuteAsync(new Progress<double>(), stop.Token);
        await stop.CancelAsync();
        await Assert.ThrowsAnyAsync<OperationCanceledException>(() => task.WaitAsync(Limit));
    }

    [Fact]
    public async Task ATaskThatFailsStillFails() =>
        await Assert.ThrowsAsync<InvalidOperationException>(() => Quiet(_ => throw new InvalidOperationException()).ExecuteAsync(new Progress<double>(), default).WaitAsync(Limit));

    [Fact]
    public void SomethingLeftPausedIsNotBeingWatched()
    {
        var now = DateTime.UtcNow;
        Assert.True(NewTitleWork.IsWatched(false, null, now));
        Assert.True(NewTitleWork.IsWatched(true, null, now));
        Assert.True(NewTitleWork.IsWatched(true, now.AddMinutes(-9), now));
        Assert.False(NewTitleWork.IsWatched(true, now.AddMinutes(-11), now));
    }
}
