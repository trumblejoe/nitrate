using Nitrate.Companion.Partners;

namespace Nitrate.Companion.Playlists;

/// <summary>What broadcast dates are worked out from.</summary>
public interface IBroadcastLibrary
{
    /// <summary>What a playlist, collection or show holds, in its own order (whole shows as their episodes), each with the day it came out.</summary>
    IReadOnlyList<BroadcastTitle> Titles(Guid titleId);
}

/// <summary>
/// The broadcast schedule of a playlist or show: each title on its original weekday and time of
/// year, from a start year on (<see cref="BroadcastDates"/>). Nothing is kept here: who follows one
/// is said by their own record of the playlist (<see cref="PlaylistRecord.StartYear"/>) or by their
/// watch group's schedule (<see cref="GroupSchedule.Broadcasts"/>), so everyone and every group has
/// their own start and their own place in it.
/// </summary>
public class BroadcastSchedules
{
    /// <summary>The start years taken.</summary>
    public const int FirstYear = 1950, LastYear = 2200;

    /// <summary>How long worked-out dates are kept before the library is read again: a page and its cards ask one after another.</summary>
    private static readonly TimeSpan KeptFor = TimeSpan.FromMinutes(5);

    private readonly IBroadcastLibrary _library;
    private readonly IWatchState _watch;
    private readonly TimeProvider _time;
    private readonly TimeZoneInfo _tz;
    private readonly Dictionary<Guid, (DateTimeOffset At, IReadOnlyList<BroadcastTitle> Titles)> _titles = new();

    /// <summary>Initializes a new instance of the <see cref="BroadcastSchedules"/> class.</summary>
    public BroadcastSchedules(IBroadcastLibrary library, IWatchState watch, TimeProvider time, TimeZoneInfo? tz = null)
    {
        _library = library;
        _watch = watch;
        _time = time;
        _tz = tz ?? TimeZoneInfo.Local;
    }

    /// <summary>Gets today where the server is: titles come round as their day begins there.</summary>
    public DateOnly Today => DateOnly.FromDateTime(TimeZoneInfo.ConvertTime(_time.GetUtcNow(), _tz).DateTime);

    /// <summary>When a day begins where the server is.</summary>
    public DateTimeOffset Opens(DateOnly day)
    {
        var wall = day.ToDateTime(TimeOnly.MinValue);
        // A clock change can skip the moment itself: the first one after it.
        while (_tz.IsInvalidTime(wall))
        {
            wall = wall.AddMinutes(30);
        }

        return new DateTimeOffset(wall, _tz.GetUtcOffset(wall));
    }

    /// <summary>Whether a title runs roughly in release order, with enough release dates known, so it has dates to follow (a single film has none).</summary>
    public bool Suits(Guid titleId) => Titles(titleId) is { Count: > 1 } titles && BroadcastDates.Suits(titles);

    /// <summary>
    /// What <paramref name="userId"/> can watch of the title, each with its day, in the order they
    /// come round. The dates go by the whole title, so everyone following it from one year has the
    /// same ones; empty for anyone it isn't open to.
    /// </summary>
    public IReadOnlyList<BroadcastPart> Parts(Guid titleId, int startYear, Guid userId)
    {
        var theirs = _watch.Order(titleId, userId).ToHashSet();
        return theirs.Count == 0 ? Array.Empty<BroadcastPart>() : BroadcastDates.Place(Titles(titleId), startYear).Where(p => theirs.Contains(p.Id)).ToList();
    }

    /// <summary>The title's parts in the order they come round; one with no day of its own goes last.</summary>
    public IReadOnlyList<Guid> Order(Guid titleId, int startYear, Guid userId) =>
        Parts(titleId, startYear, userId).Select(p => p.Id).Concat(_watch.Order(titleId, userId)).Distinct().ToList();

    /// <summary>The first part past place <paramref name="after"/> in <see cref="Order"/> whose day hasn't come (null: none).</summary>
    public BroadcastPart? NextToOpen(Guid titleId, int startYear, Guid userId, int after)
    {
        var today = Today;
        return Parts(titleId, startYear, userId).Skip(Math.Max(after + 1, 0)).FirstOrDefault(p => p.Day > today);
    }

    private IReadOnlyList<BroadcastTitle> Titles(Guid titleId)
    {
        var now = _time.GetUtcNow();
        lock (_titles)
        {
            if (_titles.TryGetValue(titleId, out var hit) && now - hit.At < KeptFor)
            {
                return hit.Titles;
            }
        }

        // Outside the lock: it reads the library.
        var titles = _library.Titles(titleId);
        lock (_titles)
        {
            foreach (var old in _titles.Where(p => now - p.Value.At >= KeptFor).Select(p => p.Key).ToList())
            {
                _titles.Remove(old);
            }

            _titles[titleId] = (now, titles);
        }

        return titles;
    }
}
