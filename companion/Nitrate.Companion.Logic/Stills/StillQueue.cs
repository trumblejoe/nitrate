namespace Nitrate.Companion.Stills;

/// <summary>What was just watched and waits for its pictures: one title per person and show, the last one.</summary>
public sealed class StillQueue(TimeProvider time, TimeSpan after)
{
    private readonly object _lock = new();
    private readonly Dictionary<(Guid User, Guid Owner), Waiting> _waiting = new();

    /// <summary>A title waiting: whose, which, how far they got (null: to its end), and when they stopped.</summary>
    public sealed record Waiting(Guid User, Guid Item, long? UntilMs, DateTimeOffset At);

    /// <summary>[user] stopped watching [item] of [owner].</summary>
    public void Add(Guid user, Guid owner, Guid item, long? untilMs)
    {
        lock (_lock)
        {
            _waiting[(user, owner)] = new Waiting(user, item, untilMs, time.GetUtcNow());
        }
    }

    /// <summary>Those stopped long enough ago, whose show isn't being gone on with ([watching]); taken off the list.</summary>
    public IReadOnlyList<Waiting> Due(Func<Guid, Guid, bool> watching)
    {
        lock (_lock)
        {
            var due = _waiting.Where(w => time.GetUtcNow() - w.Value.At >= after && !watching(w.Key.User, w.Key.Owner)).ToList();
            due.ForEach(d => _waiting.Remove(d.Key));
            return due.Select(d => d.Value).ToList();
        }
    }
}
