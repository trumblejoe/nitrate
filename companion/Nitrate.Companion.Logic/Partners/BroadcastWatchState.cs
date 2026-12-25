using Nitrate.Companion.Channels;

namespace Nitrate.Companion.Partners;

/// <summary>
/// Watched state with the household's broadcast channels among the titles a group can watch: a
/// channel's parts are its titles in the order they come round, and each opens on its day.
/// Everything else is <paramref name="inner"/>'s.
/// </summary>
/// <param name="inner">The library's own titles.</param>
/// <param name="channels">The channels.</param>
/// <param name="isAdmin">Whether an account is an administrator (they can watch every channel).</param>
public class BroadcastWatchState(IWatchState inner, ChannelHub channels, Func<Guid, bool> isAdmin) : IWatchState
{
    /// <inheritdoc />
    public bool IsBroadcast(Guid titleId) => channels.IsBroadcast(titleId);

    /// <inheritdoc />
    public (Guid Part, DateOnly Day, DateTimeOffset OpensAt)? NextToOpen(Guid titleId, Guid userId, int after)
    {
        var parts = Parts(titleId, userId);
        var today = channels.Today;
        for (var i = Math.Max(after + 1, 0); i < parts.Count; i++)
        {
            if (parts[i].Day > today)
            {
                return (parts[i].Id, parts[i].Day, channels.Opens(parts[i].Day));
            }
        }

        return null;
    }

    /// <inheritdoc />
    public ShowProgress Progress(Guid userId, Guid titleId) =>
        // Nothing watched before it was followed counts in it.
        IsBroadcast(titleId) && Order(titleId, userId) is var order ? new ShowProgress(Array.Empty<Guid>(), null, order.Count > 0 ? order[0] : null, order) : inner.Progress(userId, titleId);

    /// <inheritdoc />
    public bool Belongs(Guid titleId, Guid itemId, Guid userId) =>
        IsBroadcast(titleId) ? Parts(titleId, userId).Any(p => p.Id == itemId) : inner.Belongs(titleId, itemId, userId);

    /// <inheritdoc />
    public IReadOnlyList<Guid> Order(Guid titleId, Guid userId) =>
        IsBroadcast(titleId) ? Parts(titleId, userId).Select(p => p.Id).ToList() : inner.Order(titleId, userId);

    /// <inheritdoc />
    public string? Label(Guid itemId) => inner.Label(itemId);

    /// <inheritdoc />
    public long RuntimeMs(Guid itemId) => inner.RuntimeMs(itemId);

    /// <inheritdoc />
    public bool HiddenFrom(Guid titleId, Guid userId) => !IsBroadcast(titleId) && inner.HiddenFrom(titleId, userId);

    /// <inheritdoc />
    public int? Reach(Guid titleId, Guid userId, int parts)
    {
        if (!IsBroadcast(titleId))
        {
            return inner.Reach(titleId, userId, parts);
        }

        // Who a channel is for is an administrator's choice: a group never changes it.
        var theirs = Parts(titleId, userId).Count;
        return theirs >= parts ? null : theirs;
    }

    /// <inheritdoc />
    public void ShareWith(Guid titleId, Guid userId) => inner.ShareWith(titleId, userId);

    /// <inheritdoc />
    public void Unshare(Guid titleId, Guid userId) => inner.Unshare(titleId, userId);

    private IReadOnlyList<BroadcastPart> Parts(Guid titleId, Guid userId) => channels.Broadcast(titleId, userId, isAdmin(userId));
}
