using System.Collections.Concurrent;

namespace Raven.Companion.Partners;

/// <summary>
/// Titles' orders kept until what they were read from changes: a big playlist of shows takes the
/// library a while, and play waits for it. The groups' list, read as Home opens, leaves them ready.
/// </summary>
public class KeptOrders
{
    private readonly ConcurrentDictionary<(Guid Title, Guid User), (object Stamp, IReadOnlyList<Guid> Order)> _kept = new();

    /// <summary>The order kept for a title as someone sees it, when nothing has changed since (<paramref name="stamp"/>); else null.</summary>
    public IReadOnlyList<Guid>? Find(Guid title, Guid user, object stamp) =>
        _kept.TryGetValue((title, user), out var hit) && hit.Stamp.Equals(stamp) ? hit.Order : null;

    /// <summary>The kept order, or what <paramref name="read"/> gives, kept with the stamp taken before reading: a change meanwhile has it read again.</summary>
    public IReadOnlyList<Guid> Get(Guid title, Guid user, object stamp, Func<IReadOnlyList<Guid>> read)
    {
        if (Find(title, user, stamp) is { } order)
        {
            return order;
        }

        var fresh = read();
        _kept[(title, user)] = (stamp, fresh);
        return fresh;
    }
}
