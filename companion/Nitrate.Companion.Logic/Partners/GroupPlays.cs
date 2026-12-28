using System.Collections.Concurrent;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Session;
using Microsoft.Extensions.Hosting;

namespace Nitrate.Companion.Partners;

/// <summary>Someone's own watch state for a title, as it was before a playback.</summary>
/// <param name="Played">Watched.</param>
/// <param name="PositionMs">Their resume point, ms.</param>
/// <param name="PlayCount">How many times they'd played it.</param>
/// <param name="LastPlayedMs">When they last played it, epoch ms.</param>
public record OwnState(bool Played, long PositionMs, int PlayCount, long? LastPlayedMs)
{
    /// <summary>What Jellyfin keeps in [data].</summary>
    public static OwnState Of(MediaBrowser.Controller.Entities.UserItemData data) => new(
        data.Played,
        data.PlaybackPositionTicks / TimeSpan.TicksPerMillisecond,
        data.PlayCount,
        data.LastPlayedDate is { } d ? new DateTimeOffset(DateTime.SpecifyKind(d, DateTimeKind.Utc)).ToUnixTimeMilliseconds() : null);

    /// <summary>As Jellyfin's own Watched ([played]) or Unwatched leaves it at [nowMs].</summary>
    public OwnState Marked(bool played, long nowMs) =>
        played ? new OwnState(true, 0, Math.Max(PlayCount, 1), LastPlayedMs ?? nowMs) : new OwnState(false, 0, 0, null);
}

/// <summary>A playback watched for groups, kept until it stops.</summary>
/// <param name="UserId">Who's watching.</param>
/// <param name="ItemId">What.</param>
/// <param name="GroupIds">The groups it's watched for.</param>
/// <param name="Before">Their own state before it started.</param>
/// <param name="At">When it was said.</param>
/// <param name="Record">The group whose record moves on as it stops: it plays on a device that isn't Nitrate, so no app there does it. Null: the app does.</param>
/// <param name="Present">With <paramref name="Record"/>, the members watching in the same room.</param>
public record GroupPlayState(Guid UserId, Guid ItemId, IReadOnlyList<Guid> GroupIds, OwnState Before, DateTimeOffset At, GroupRef? Record = null, IReadOnlyList<Guid>? Present = null);

/// <summary>
/// Keeps a group watch out of the person's own history. Every playback reports to Jellyfin under
/// the person's account, and Jellyfin marks it played, moves its resume point, play count and
/// last-played date; for a playback watched for a group (said by the app as it starts, with the
/// person's own state from before), that state is put back when Jellyfin says the playback
/// stopped, whichever app or device it was and even if the app was closed meanwhile. The group's
/// side is its own record and resume point, written by the app, or here for a playback sent to a device that isn't Nitrate. Kept in memory (handed over between logic versions);
/// one not stopped within <see cref="Keep"/> is forgotten.
/// </summary>
public class GroupPlays : IHostedService
{
    /// <summary>How long a group playback is waited for to stop.</summary>
    public static readonly TimeSpan Keep = TimeSpan.FromHours(12);

    /// <summary>Less than this in, a part isn't worth resuming (as in the apps).</summary>
    public const long ResumeFromMs = 30_000;

    private readonly PartnerHub? _partners;
    private readonly ISessionManager _sessions;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly IUserDataManager _userData;
    private readonly TimeProvider _time;
    private readonly GoingOn _goingOn;
    private readonly Nitrate.Companion.WatchLog.WatchLogBook? _log;
    private readonly ConcurrentDictionary<(Guid User, Guid Item), GroupPlayState> _plays = new();

    /// <summary>Initializes a new instance of the <see cref="GroupPlays"/> class.</summary>
    public GroupPlays(ISessionManager sessions, ILibraryManager library, IUserManager users, IUserDataManager userData, TimeProvider time, Nitrate.Companion.WatchLog.WatchLogBook? log = null, PartnerHub? partners = null)
    {
        _partners = partners;
        _log = log;
        _sessions = sessions;
        _library = library;
        _users = users;
        _userData = userData;
        _time = time;
        _goingOn = new GoingOn(time);
    }

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        _sessions.PlaybackStopped += OnStopped;
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public Task StopAsync(CancellationToken cancellationToken)
    {
        _sessions.PlaybackStopped -= OnStopped;
        return Task.CompletedTask;
    }

    /// <summary>
    /// [user] is watching [itemId] for [groupIds], their own state before it being [before]. Said again
    /// for the same playback (the groups changed), the state from the first time is kept. With [record], that group's
    /// record moves on as it stops (<see cref="Count"/>), for those [present] too.
    /// </summary>
    public void Playing(Guid user, Guid itemId, IReadOnlyList<Guid> groupIds, OwnState before, GroupRef? record = null, IReadOnlyList<Guid>? present = null)
    {
        Prune();
        _plays.AddOrUpdate(
            (user, itemId),
            _ => new GroupPlayState(user, itemId, groupIds, before, _time.GetUtcNow(), record, present),
            (_, old) => old with { GroupIds = groupIds, At = _time.GetUtcNow(), Record = record, Present = present });
        _log?.Note(user, Nitrate.Companion.WatchLog.WatchLogBook.Said, itemId, e => e with { GroupIds = groupIds, Before = before });
    }

    /// <summary>[user]'s next stop of [itemId] is only a restart (another track, a conversion): the playback goes on after it.</summary>
    public void GoesOn(Guid user, Guid itemId)
    {
        _goingOn.Say(user, itemId);
        _log?.Note(user, Nitrate.Companion.WatchLog.WatchLogBook.GoesOn, itemId);
    }

    /// <summary>[user]'s playback of [itemId] is theirs after all ("Change" to just them): nothing is put back.</summary>
    public void NotForGroups(Guid user, Guid itemId)
    {
        _plays.TryRemove((user, itemId), out _);
        _log?.Note(user, Nitrate.Companion.WatchLog.WatchLogBook.Said, itemId);
    }

    /// <summary>The groups [user]'s playback of [itemId] is watched for, if it is.</summary>
    public IReadOnlyList<Guid>? For(Guid user, Guid itemId) =>
        _plays.TryGetValue((user, itemId), out var p) && _time.GetUtcNow() - p.At < Keep ? p.GroupIds : null;

    /// <summary>Everything kept, for the next logic.</summary>
    public IReadOnlyList<GroupPlayState> ExportState() => _plays.Values.ToList();

    /// <summary>Takes what the previous logic kept.</summary>
    public void ImportState(IEnumerable<GroupPlayState> plays)
    {
        foreach (var p in plays)
        {
            _plays[(p.UserId, p.ItemId)] = p;
        }
    }

    /// <summary>
    /// Puts [user]'s own state for [itemId] back as it was before their group playback (and forgets the
    /// playback, unless it goes on: <see cref="GoesOn"/>). False when there was none.
    /// </summary>
    public bool Restore(Guid user, Guid itemId)
    {
        var found = _goingOn.Take(user, itemId) ? _plays.TryGetValue((user, itemId), out var play) : _plays.TryRemove((user, itemId), out play);
        if (!found || play is null || _time.GetUtcNow() - play.At >= Keep)
        {
            return false;
        }

        if (_users.GetUserById(user) is not { } person || _library.GetItemById(itemId) is not { } item || _userData.GetUserData(person, item) is not { } data)
        {
            return false;
        }

        Apply(data, play.Before);
        Nitrate.Companion.WatchLog.WatchLogBook.Saving(Nitrate.Companion.WatchLog.WatchLogBook.PutBack, () => _userData.SaveUserData(person, item, data, MediaBrowser.Model.Entities.UserDataSaveReason.UpdateUserData, CancellationToken.None));
        return true;
    }

    /// <summary>
    /// [user]'s group playback of [itemId] stopped at [positionMs] of [runtimeMs] ([ended]: played to the end): where
    /// it was said to be recorded here, watched for the group (and those in the room), else the group's resume point.
    /// Before <see cref="Restore"/>, which forgets it. False when there was nothing to record.
    /// </summary>
    public bool Count(Guid user, Guid itemId, long positionMs, long? runtimeMs, bool ended)
    {
        if (_partners is null || !_plays.TryGetValue((user, itemId), out var play) || play.Record is not { } group || _time.GetUtcNow() - play.At >= Keep)
        {
            return false;
        }

        try
        {
            if (ended || (runtimeMs is > 0 && positionMs >= runtimeMs.Value * Nitrate.Companion.Playlists.PlaylistRules.WatchedShare))
            {
                if (play.Present is { Count: > 0 } present)
                {
                    _partners.WatchedWith(user, group, new[] { itemId }, present.ToList());
                }
                else
                {
                    _partners.Mark(user, new[] { group }, new[] { itemId });
                }

                _log?.Note(user, Nitrate.Companion.WatchLog.WatchLogBook.GroupMarked, itemId, e => e with { GroupIds = play.GroupIds });
            }
            else if (positionMs >= ResumeFromMs)
            {
                _partners.SetResume(user, group, itemId, positionMs);
                _log?.Note(user, Nitrate.Companion.WatchLog.WatchLogBook.GroupResume, itemId, e => e with { GroupIds = play.GroupIds, PositionMs = positionMs });
            }
            else
            {
                return false;
            }

            return true;
        }
        catch (PartnerException)
        {
            // The group, or the title in it, is gone meanwhile: nothing to count it in.
            return false;
        }
    }

    /// <summary>[before] laid over [data] (only what a playback changes: watched, resume point, play count, last played).</summary>
    public static void Apply(MediaBrowser.Controller.Entities.UserItemData data, OwnState before)
    {
        data.Played = before.Played;
        data.PlaybackPositionTicks = Math.Max(0, before.PositionMs) * TimeSpan.TicksPerMillisecond;
        data.PlayCount = Math.Max(0, before.PlayCount);
        data.LastPlayedDate = before.LastPlayedMs is { } ms ? DateTimeOffset.FromUnixTimeMilliseconds(ms).UtcDateTime : null;
    }

    private void OnStopped(object? sender, PlaybackStopEventArgs e)
    {
        try
        {
            if (e.Item is null)
            {
                return;
            }

            foreach (var user in e.Users ?? new List<Jellyfin.Database.Implementations.Entities.User>())
            {
                try
                {
                    Count(user.Id, e.Item.Id, (e.PlaybackPositionTicks ?? 0) / TimeSpan.TicksPerMillisecond, e.Item.RunTimeTicks / TimeSpan.TicksPerMillisecond, e.PlayedToCompletion);
                }
                finally
                {
                    // Their own state is put back whatever became of the group's.
                    Restore(user.Id, e.Item.Id);
                }
            }
        }
        catch (Exception)
        {
            // Never in the way of playback.
        }
    }

    private void Prune()
    {
        var now = _time.GetUtcNow();
        foreach (var (key, play) in _plays)
        {
            if (now - play.At >= Keep)
            {
                _plays.TryRemove(key, out _);
            }
        }
    }
}
