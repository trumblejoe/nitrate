using System.Collections.Concurrent;
using Microsoft.Extensions.Logging.Abstractions;
using Nitrate.Companion.Tracks;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>New titles go through each part of the night's work as they arrive, never while someone is watching.</summary>
public class NewTitleWorkTests
{
    private static readonly TimeSpan Look = TimeSpan.FromMilliseconds(10);
    private static readonly TimeSpan Limit = TimeSpan.FromSeconds(20);
    private readonly ConcurrentQueue<string> _done = new();
    private readonly Guid _film = Guid.NewGuid();
    private volatile bool _playing;

    private NewTitleWork Work(params NewTitleWork.Part[] parts) => new(parts, () => _playing, Look, NullLogger.Instance);

    private NewTitleWork.Part Part(string name) => new(name, (ids, _) =>
    {
        _done.Enqueue(name + " " + ids.Count);
        return Task.CompletedTask;
    });

    [Fact]
    public async Task EveryPartRunsInOrderAndOneFailingStopsNoOther()
    {
        using var work = Work(Part("lines"), new("intros", (_, _) => throw new InvalidOperationException("unreadable")), Part("credits"));
        work.Add(new[] { _film, Guid.NewGuid() });
        await work.Working.WaitAsync(Limit);
        Assert.Equal(new[] { "lines 2", "credits 2" }, _done);

        // Later ones are read too.
        work.Add(new[] { Guid.NewGuid() });
        await work.Working.WaitAsync(Limit);
        Assert.Equal(new[] { "lines 2", "credits 2", "lines 1", "credits 1" }, _done);
    }

    [Fact]
    public async Task AReadStopsAsSomeoneStartsWatchingAndIsDoneAfterwards()
    {
        var started = new TaskCompletionSource();
        var stopped = new TaskCompletionSource();
        var runs = 0;
        using var work = Work(
            new("mix", async (_, token) =>
            {
                if (Interlocked.Increment(ref runs) > 1)
                {
                    _done.Enqueue("mix");
                    return;
                }

                started.SetResult();
                try
                {
                    await Task.Delay(Timeout.Infinite, token);
                }
                catch (OperationCanceledException)
                {
                    stopped.SetResult();
                    // As a reader killed part-way may say it.
                    throw new InvalidOperationException("ffmpeg exited");
                }
            }),
            Part("timing"));
        work.Add(new[] { _film });
        await started.Task.WaitAsync(Limit);
        _playing = true;
        await stopped.Task.WaitAsync(Limit);
        await Task.Delay(100);
        Assert.Equal(1, runs);
        Assert.Empty(_done);

        _playing = false;
        await work.Working.WaitAsync(Limit);
        Assert.Equal(new[] { "mix", "timing 1" }, _done);
    }

    [Fact]
    public async Task StoppingTheServerStopsTheRead()
    {
        var started = new TaskCompletionSource();
        using var work = Work(
            new("mix", async (_, token) =>
            {
                started.SetResult();
                await Task.Delay(Timeout.Infinite, token);
            }),
            Part("timing"));
        work.Add(new[] { _film });
        await started.Task.WaitAsync(Limit);
        await work.StopAsync(CancellationToken.None);
        Assert.True(work.Working.IsCompletedSuccessfully);
        work.Add(new[] { _film });
        Assert.Empty(_done);
    }
}
