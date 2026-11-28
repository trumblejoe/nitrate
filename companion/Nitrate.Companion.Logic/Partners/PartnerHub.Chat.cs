namespace Nitrate.Companion.Partners;

/// <summary>Who an Individual thread can be shared with (<see cref="Nitrate.Companion.Insights.SoloThreads"/>).</summary>
public partial class PartnerHub : Nitrate.Companion.Insights.IChatPeople
{
    /// <inheritdoc />
    public IReadOnlyCollection<Guid> GroupsOf(Guid user)
    {
        lock (_lock)
        {
            return _state.Groups.Where(g => g.Members.Contains(user)).Select(g => g.Id).ToHashSet();
        }
    }

    /// <inheritdoc />
    public bool Knows(Guid caller, Guid other)
    {
        if (_directory.NameOf(other) is null)
        {
            return false;
        }

        if (!IsPrivate(other))
        {
            return true;
        }

        lock (_lock)
        {
            return SharesGroup(caller, other);
        }
    }

    /// <inheritdoc />
    public Guid? FindAny(string name) => _directory.Find(name)?.Id;
}
