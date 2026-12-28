using System.Collections.Concurrent;

namespace Nitrate.Companion.Partners;

/// <summary>
/// Playbacks an app is only restarting (another audio track, a conversion after a decoder failed): the
/// app says so just before Jellyfin hears the old stream stop, so that stop isn't taken for the end of
/// the playback. One said and never followed by a stop is forgotten after <see cref="Keep"/>.
/// </summary>
public class GoingOn
{
    /// <summary>How long the stop is waited for.</summary>
    public static readonly TimeSpan Keep = TimeSpan.FromSeconds(30);

    private readonly ConcurrentDictionary<(Guid User, Guid Item), (int Stops, DateTimeOffset Until)> _stops = new();
    private readonly TimeProvider _time;

    /// <summary>Initializes a new instance of the <see cref="GoingOn"/> class.</summary>
    public GoingOn(TimeProvider time) => _time = time;

    /// <summary>[user]'s next stop of [itemId] is a restart.</summary>
    public void Say(Guid user, Guid itemId)
    {
        var now = _time.GetUtcNow();
        _stops.AddOrUpdate((user, itemId), _ => (1, now + Keep), (_, old) => (old.Until > now ? old.Stops + 1 : 1, now + Keep));
    }

    /// <summary>[user]'s playback of [itemId] stopped: whether that was a restart (each one said covers one stop).</summary>
    public bool Take(Guid user, Guid itemId)
    {
        if (!_stops.TryRemove((user, itemId), out var said) || said.Until <= _time.GetUtcNow())
        {
            return false;
        }

        if (said.Stops > 1)
        {
            _stops[(user, itemId)] = (said.Stops - 1, said.Until);
        }

        return true;
    }
}
