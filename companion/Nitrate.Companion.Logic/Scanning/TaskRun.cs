using System.Diagnostics;
using System.Globalization;
using System.Text;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.Scanning;

/// <summary>
/// One run of a nightly file-reading task, for its log: a line when it starts and a summary when it
/// ends (titles looked at, already done, read, failed, left for later nights; time reading files and
/// time waiting for the other tasks' reads; the slowest title), a warning for each title that took
/// unusually long, and a limit on how long one title may read before it is stopped and counted as a
/// failure, so a file that hangs can't hold up every task. The file-reading gate
/// (<see cref="ReadGate"/>) reports each read to the run and title in progress.
/// </summary>
public sealed class TaskRun
{
    /// <summary>A title may read for at least this long before it is stopped (see <see cref="LimitFor"/>).</summary>
    public static readonly TimeSpan FileLimit = TimeSpan.FromMinutes(20);

    /// <summary>The slowest reading speed allowed before a title is stopped: a large file gets longer than <see cref="FileLimit"/>.</summary>
    public const double SlowestBytesPerSecond = 20_000_000;

    /// <summary>A title reading slower than this (and past the task's own threshold) is named as slow.</summary>
    public const double SlowBytesPerSecond = 100_000_000;

    private static readonly AsyncLocal<TaskRun?> CurrentRun = new();
    private static readonly AsyncLocal<TitleRead?> CurrentTitle = new();

    private readonly string _task;
    private readonly ILogger _log;
    private readonly TimeSpan _slowAfter;
    private readonly Stopwatch _clock = Stopwatch.StartNew();
    private readonly SortedDictionary<string, int> _counts = new(StringComparer.Ordinal);
    private readonly object _lock = new();

    /// <summary>Starts a run of [task] (its log prefix, "Credit scenes"), naming a title slow past [slowAfter].</summary>
    public TaskRun(string task, ILogger log, TimeSpan slowAfter)
    {
        _task = task;
        _log = log;
        _slowAfter = slowAfter;
        CurrentRun.Value = this;
        _log.LogInformation("{Task}: started", task);
        TaskLog.Write(task, "started");
    }

    /// <summary>A line about one title ([text], without the task's prefix), in Jellyfin's log and the Activity tab.</summary>
    public void Note(string text, bool warning = false)
    {
        if (warning)
        {
            _log.LogWarning("{Task}: {Text}", _task, text);
        }
        else
        {
            _log.LogInformation("{Task}: {Text}", _task, text);
        }

        TaskLog.Write(_task, text, warning);
    }

    /// <summary>Titles looked at.</summary>
    public int Looked { get; set; }

    /// <summary>Titles already done for their current file (nothing read).</summary>
    public int AlreadyDone { get; set; }

    /// <summary>Titles read.</summary>
    public int Read { get; set; }

    /// <summary>Titles that couldn't be read (they wait a day, a week, then a month).</summary>
    public int Failed { get; set; }

    /// <summary>Titles left for later nights.</summary>
    public int Later { get; set; }

    /// <summary>Time spent reading files.</summary>
    public TimeSpan Reading { get; private set; }

    /// <summary>Time spent waiting for the other tasks' reads.</summary>
    public TimeSpan Waiting { get; private set; }

    /// <summary>The slowest title and how long it read.</summary>
    public (string Name, TimeSpan Took)? Slowest { get; private set; }

    /// <summary>The run in progress where this code runs, if any.</summary>
    public static TaskRun? Current => CurrentRun.Value;

    /// <summary>The title being read where this code runs, if any.</summary>
    public static TitleRead? CurrentTitleRead => CurrentTitle.Value;

    /// <summary>How long a title of [fileBytes] may read: <see cref="FileLimit"/>, or longer for a file too large to read in that time at <see cref="SlowestBytesPerSecond"/>.</summary>
    public static TimeSpan LimitFor(long fileBytes) =>
        TimeSpan.FromSeconds(Math.Max(FileLimit.TotalSeconds, fileBytes / SlowestBytesPerSecond));

    /// <summary>How long a title of [fileBytes] may read before it's named as slow: [slowAfter], or longer for a large file.</summary>
    public static TimeSpan SlowAfter(TimeSpan slowAfter, long fileBytes) =>
        TimeSpan.FromSeconds(Math.Max(slowAfter.TotalSeconds, fileBytes / SlowBytesPerSecond));

    /// <summary>The size of the file at [path], or 0 when it can't be told.</summary>
    public static long SizeOf(string? path)
    {
        try
        {
            return string.IsNullOrEmpty(path) ? 0 : new FileInfo(path).Length;
        }
        catch (IOException)
        {
            return 0;
        }
        catch (UnauthorizedAccessException)
        {
            return 0;
        }
    }

    /// <summary>Counts one more of something this task reports in its summary ("with an intro").</summary>
    public void Count(string what, int by = 1)
    {
        lock (_lock)
        {
            _counts[what] = _counts.GetValueOrDefault(what) + by;
        }
    }

    /// <summary>
    /// Starts reading one title ([name] as the log says it, its file [path]): its reads are timed and
    /// limited through <see cref="TitleRead.Token"/>, which the title's reading must use. Dispose it
    /// when the title is done. [limit] replaces <see cref="LimitFor"/> (tests).
    /// </summary>
    public TitleRead Title(string name, string? path, CancellationToken cancellationToken, TimeSpan? limit = null)
    {
        var size = SizeOf(path);
        var title = new TitleRead(this, name, limit ?? LimitFor(size), SlowAfter(_slowAfter, size), cancellationToken);
        CurrentTitle.Value = title;
        return title;
    }

    /// <summary>Adds a read the gate timed: [waited] for the gate, [held] reading.</summary>
    internal void Timed(TimeSpan waited, TimeSpan held)
    {
        lock (_lock)
        {
            Waiting += waited;
            Reading += held;
        }
    }

    /// <summary>A title is done: names it when slow, and keeps the slowest.</summary>
    internal void Done(TitleRead title)
    {
        if (CurrentTitle.Value == title)
        {
            CurrentTitle.Value = null;
        }

        if (title.Held > title.SlowAfter)
        {
            _log.LogWarning("{Task}: {Name} took {Minutes:0.0} min to read", _task, title.Name, title.Held.TotalMinutes);
            TaskLog.Write(_task, title.Name + " took " + title.Held.TotalMinutes.ToString("0.0", CultureInfo.InvariantCulture) + " min to read", warning: true);
        }

        lock (_lock)
        {
            if (title.Held > TimeSpan.Zero && (Slowest == null || title.Held > Slowest.Value.Took))
            {
                Slowest = (title.Name, title.Held);
            }
        }
    }

    /// <summary>The summary line's words, as <see cref="Finish"/> logs them.</summary>
    public string Summary()
    {
        var parts = new List<string>
        {
            Number(Looked) + " looked at",
            Number(AlreadyDone) + " already done",
            Number(Read) + " read",
        };
        if (Failed > 0)
        {
            parts.Add(Number(Failed) + " failed");
        }

        if (Later > 0)
        {
            parts.Add(Number(Later) + " wait for later nights");
        }

        lock (_lock)
        {
            parts.AddRange(_counts.Select(c => Number(c.Value) + " " + c.Key));
        }

        var text = new StringBuilder(string.Join(", ", parts));
        text.Append("; ").Append(Duration(Reading)).Append(" reading, ").Append(Duration(Waiting)).Append(" waiting for other tasks, ")
            .Append(Duration(_clock.Elapsed)).Append(" in all");
        if (Slowest is { } slow)
        {
            text.Append("; slowest: ").Append(slow.Name).Append(" (").Append(Duration(slow.Took)).Append(')');
        }

        return text.ToString();
    }

    /// <summary>Logs the summary and ends the run.</summary>
    public void Finish()
    {
        if (CurrentRun.Value == this)
        {
            CurrentRun.Value = null;
        }

        var summary = Summary();
        _log.LogInformation("{Task}: finished: {Summary}", _task, summary);
        TaskLog.Write(_task, "finished: " + summary);
    }

    /// <summary>A time as the log says it: "48 s", "6.1 min", "1 h 52 min".</summary>
    public static string Duration(TimeSpan t) => t.TotalSeconds < 60
        ? Math.Round(t.TotalSeconds).ToString(CultureInfo.InvariantCulture) + " s"
        : t.TotalMinutes < 60
            ? t.TotalMinutes.ToString("0.0", CultureInfo.InvariantCulture) + " min"
            : ((int)t.TotalHours).ToString(CultureInfo.InvariantCulture) + " h " + t.Minutes.ToString(CultureInfo.InvariantCulture) + " min";

    private static string Number(int n) => n.ToString("N0", CultureInfo.InvariantCulture);
}

/// <summary>
/// One title being read in a <see cref="TaskRun"/>: its reads use <see cref="Token"/>, which is
/// cancelled when the title has spent its limit reading (time waiting for the gate doesn't count).
/// </summary>
public sealed class TitleRead : IDisposable
{
    private readonly TaskRun _run;
    private readonly TimeSpan _limit;
    private readonly CancellationTokenSource _cancel;
    private readonly CancellationToken _outer;

    internal TitleRead(TaskRun run, string name, TimeSpan limit, TimeSpan slowAfter, CancellationToken cancellationToken)
    {
        _run = run;
        Name = name;
        _limit = limit;
        SlowAfter = slowAfter;
        _outer = cancellationToken;
        _cancel = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
    }

    /// <summary>The title as the log names it.</summary>
    public string Name { get; }

    /// <summary>Past this, the title is named as slow.</summary>
    public TimeSpan SlowAfter { get; }

    /// <summary>Time spent reading this title so far.</summary>
    public TimeSpan Held { get; private set; }

    /// <summary>How many reads this title made (0: nothing needed reading).</summary>
    public int Reads { get; private set; }

    /// <summary>The token the title's reads use: cancelled with the run, or when the title is over its limit.</summary>
    public CancellationToken Token => _cancel.Token;

    /// <summary>Whether the title was stopped for reading too long (not because the run was cancelled).</summary>
    public bool TimedOut => _cancel.IsCancellationRequested && !_outer.IsCancellationRequested;

    /// <summary>Why the title was stopped, for its failure and the log.</summary>
    public Said TimedOutWhy => Said.It("read_stopped_after", "stopped after " + TaskRun.Duration(_limit) + " of reading", Math.Max(1, (int)Math.Round(_limit.TotalMinutes)));

    /// <summary>A read has the gate: the limit's clock runs while it reads.</summary>
    internal void Entered()
    {
        Reads++;
        var left = _limit - Held;
        if (left <= TimeSpan.Zero)
        {
            _cancel.Cancel();
        }
        else
        {
            _cancel.CancelAfter(left);
        }
    }

    /// <summary>A read gave the gate back after [held].</summary>
    internal void Left(TimeSpan held)
    {
        Held += held;
        if (!_cancel.IsCancellationRequested)
        {
            _cancel.CancelAfter(Timeout.InfiniteTimeSpan);
        }
    }

    /// <inheritdoc />
    public void Dispose()
    {
        _run.Done(this);
        _cancel.Dispose();
    }
}
