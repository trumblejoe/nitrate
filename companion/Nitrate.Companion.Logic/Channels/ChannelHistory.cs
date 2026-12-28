using Nitrate.Companion.Storage;

namespace Nitrate.Companion.Channels;

/// <summary>
/// What each person has watched on channels, apart from their own Watched marks: one history across
/// every channel, so a show carries on wherever it comes up. A channel starts a show or franchise
/// from its beginning for someone new to it, and goes on from here.
/// </summary>
public class ChannelHistory
{
    private const string Kind = "chwatched";
    private readonly CompanionDb? _db;
    private readonly TimeProvider _time;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, HashSet<Guid>> _known = new();

    /// <summary>Initializes a new instance of the <see cref="ChannelHistory"/> class ([db] null: in memory).</summary>
    public ChannelHistory(CompanionDb? db, TimeProvider time)
    {
        _db = db;
        _time = time;
    }

    /// <summary>What <paramref name="user"/> has watched to the end on channels.</summary>
    public IReadOnlySet<Guid> Watched(Guid user)
    {
        lock (_lock)
        {
            return Of(user).ToHashSet();
        }
    }

    /// <summary><paramref name="user"/> watched <paramref name="itemId"/> to the end on a channel.</summary>
    public void Add(Guid user, Guid itemId)
    {
        lock (_lock)
        {
            if (Of(user).Add(itemId))
            {
                _db?.PutRecord(Kind, user.ToString("N"), itemId.ToString("N"), "{}", _time.GetUtcNow().ToUnixTimeMilliseconds());
            }
        }
    }

    private HashSet<Guid> Of(Guid user)
    {
        if (!_known.TryGetValue(user, out var set))
        {
            set = (_db?.Records(Kind, user.ToString("N")) ?? new()).Select(r => Guid.TryParse(r.Key, out var id) ? id : Guid.Empty).Where(id => id != Guid.Empty).ToHashSet();
            _known[user] = set;
        }

        return set;
    }
}

/// <summary>Chooses what a program plays for whoever tunes in.</summary>
public static class ChannelPicks
{
    /// <summary>
    /// What <paramref name="scheduled"/> plays: itself when it's watched already (a repeat) or belongs to
    /// nothing with an order; else the show or franchise as if new to it: the first part not yet
    /// watched on channels. With none left, what's scheduled.
    /// </summary>
    public static Guid For(Guid scheduled, ChannelRun? run, Func<Guid, bool> watched, Func<Guid, bool> onChannels, Func<Guid, bool> canSee)
    {
        if (run is null || run.Order.Count < 2 || watched(scheduled))
        {
            return scheduled;
        }

        foreach (var part in run.Order)
        {
            if (!onChannels(part) && canSee(part))
            {
                return part;
            }
        }

        return scheduled;
    }
}
