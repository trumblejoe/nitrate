using Raven.Companion.Storage;

namespace Raven.Companion.Channels;

/// <summary>One way a channel is watched, with a place of its own in every show, film series and list on it.</summary>
/// <param name="Channel">The channel.</param>
/// <param name="Group">The watch group it's watched with (null: alone).</param>
public readonly record struct ChannelUse(Guid Channel, Guid? Group = null)
{
    /// <summary>What it's kept under.</summary>
    internal string Key => $"{Channel:N}|{(Group is { } g ? g.ToString("N") : string.Empty)}|";
}

/// <summary>
/// What each person has watched to its end on each channel, alone and with each watch group apart, and
/// apart from their own Watched marks: a show watched on one channel hasn't moved on another, nor for
/// the person themselves. What a channel plays for them follows from this alone (<see cref="ChannelPicks"/>).
/// </summary>
public class ChannelPlaces : Raven.Companion.Titles.IFollowsTitles
{
    private const string Kind = "chplace";
    private readonly CompanionDb? _db;
    private readonly TimeProvider _time;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, HashSet<(ChannelUse Use, Guid Item)>> _known = new();

    /// <summary>Initializes a new instance of the <see cref="ChannelPlaces"/> class ([db] null: in memory).</summary>
    public ChannelPlaces(CompanionDb? db, TimeProvider time)
    {
        _db = db;
        _time = time;
    }

    /// <summary>What <paramref name="user"/> has watched to its end in <paramref name="use"/>.</summary>
    public IReadOnlySet<Guid> Watched(Guid user, ChannelUse use)
    {
        lock (_lock)
        {
            return Of(user).Where(p => p.Use == use).Select(p => p.Item).ToHashSet();
        }
    }

    /// <summary><paramref name="user"/> watched <paramref name="itemId"/> to its end in <paramref name="use"/>.</summary>
    public void Add(Guid user, ChannelUse use, Guid itemId)
    {
        lock (_lock)
        {
            if (Of(user).Add((use, itemId)))
            {
                _db?.PutRecord(Kind, user.ToString("N"), use.Key + itemId.ToString("N"), "{}", _time.GetUtcNow().ToUnixTimeMilliseconds());
            }
        }
    }

    /// <summary><paramref name="user"/> starts <paramref name="items"/> over in <paramref name="use"/>: none of them watched there.</summary>
    public void Clear(Guid user, ChannelUse use, IEnumerable<Guid> items)
    {
        lock (_lock)
        {
            foreach (var item in items)
            {
                if (Of(user).Remove((use, item)))
                {
                    _db?.DeleteRecord(Kind, user.ToString("N"), use.Key + item.ToString("N"));
                }
            }
        }
    }

    /// <summary>The channel is gone, and everyone's places on it with it.</summary>
    public void Forget(Guid channel)
    {
        lock (_lock)
        {
            foreach (var places in _known.Values)
            {
                places.RemoveWhere(p => p.Use.Channel == channel);
            }

            _db?.Execute("DELETE FROM records WHERE kind = $kind AND key LIKE $key", ("$kind", Kind), ("$key", channel.ToString("N") + "|%"));
        }
    }

    /// <inheritdoc />
    public void MoveTitle(Guid from, Guid to)
    {
        lock (_lock)
        {
            _db?.Execute(
                "UPDATE OR REPLACE records SET key = replace(key, $f, $t) WHERE kind = $k AND key LIKE $p",
                ("$f", from.ToString("N")), ("$t", to.ToString("N")), ("$k", Kind), ("$p", "%|" + from.ToString("N")));
            foreach (var places in _known.Values)
            {
                foreach (var p in places.Where(p => p.Item == from).ToList())
                {
                    places.Remove(p);
                    places.Add((p.Use, to));
                }
            }
        }
    }

    private HashSet<(ChannelUse Use, Guid Item)> Of(Guid user)
    {
        if (!_known.TryGetValue(user, out var set))
        {
            _known[user] = set = (_db?.Records(Kind, user.ToString("N")) ?? new()).Select(r => Read(r.Key)).OfType<(ChannelUse, Guid)>().ToHashSet();
        }

        return set;
    }

    private static (ChannelUse Use, Guid Item)? Read(string key)
    {
        var parts = key.Split('|');
        return parts.Length == 3 && Guid.TryParse(parts[0], out var channel) && Guid.TryParse(parts[2], out var item)
            ? (new ChannelUse(channel, Guid.TryParse(parts[1], out var group) ? group : null), item)
            : null;
    }
}
