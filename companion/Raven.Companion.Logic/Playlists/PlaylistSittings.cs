using System.Collections.Concurrent;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Session;
using Microsoft.Extensions.Hosting;
using Raven.Companion.Partners;

namespace Raven.Companion.Playlists;

/// <summary>A playback that is a sitting of a playlist, kept until it stops.</summary>
/// <param name="UserId">Who's watching.</param>
/// <param name="ItemId">What.</param>
/// <param name="PlaylistId">The playlist it's watched from.</param>
/// <param name="Before">Their own state before it started.</param>
/// <param name="At">When it was said.</param>
/// <param name="Broadcast">Watched on the playlist's broadcast schedule, rather than at their own pace.</param>
/// <param name="Channel">Watched on a channel, not from a playlist: it moves their place on that channel (<see cref="Raven.Companion.Channels.ChannelPlaces"/>); <paramref name="PlaylistId"/> is the channel.</param>
/// <param name="Rewatch">Watched in a rewatch: <paramref name="PlaylistId"/> is the show.</param>
/// <param name="List">Watched from this watchlist of theirs: <paramref name="PlaylistId"/> is the title on it.</param>
public record PlaylistSittingState(Guid UserId, Guid ItemId, Guid PlaylistId, OwnState Before, DateTimeOffset At, bool Broadcast = false, bool Channel = false, bool Rewatch = false, string? List = null);

/// <summary>
/// Keeps a playlist sitting out of the person's own watch state and in the playlist's own record (and,
/// likewise, what's watched on a channel out of it and in their place on that channel).
/// The app says, as a playback starts, that it's a sitting of a playlist (with the person's own state
/// from before); when Jellyfin says it stopped (whichever app, and even if the app was closed
/// meanwhile and the server ended the session), the playlist's record moves on (watched, or where it
/// left off) and then the person's own state is put back as it was. Kept in memory (handed over
/// between logic versions); one not stopped within <see cref="Keep"/> is forgotten.
/// </summary>
public class PlaylistSittings : IHostedService
{
    /// <summary>How long a sitting is waited for to stop.</summary>
    public static readonly TimeSpan Keep = TimeSpan.FromHours(12);

    private readonly ISessionManager _sessions;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly IUserDataManager _userData;
    private readonly PlaylistRecordBook _book;
    private readonly TimeProvider _time;
    private readonly Raven.Companion.Channels.ChannelPlaces? _channels;
    private readonly GoingOn _goingOn;
    private readonly Raven.Companion.WatchLog.WatchLogBook? _log;
    private readonly ConcurrentDictionary<(Guid User, Guid Item), PlaylistSittingState> _sittings = new();

    /// <summary>Initializes a new instance of the <see cref="PlaylistSittings"/> class.</summary>
    public PlaylistSittings(ISessionManager sessions, ILibraryManager library, IUserManager users, IUserDataManager userData, PlaylistRecordBook book, TimeProvider time, Raven.Companion.Channels.ChannelPlaces? channels = null, Raven.Companion.WatchLog.WatchLogBook? log = null)
    {
        _log = log;
        _channels = channels;
        _sessions = sessions;
        _library = library;
        _users = users;
        _userData = userData;
        _book = book;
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
    /// [user]'s playback of [itemId] is a sitting of [playlistId] (on its broadcast schedule with [broadcast]), their own state before it being
    /// [before]; with [rewatch], [playlistId] is a show watched again; with [list], a title on that watchlist of theirs. Said again for the same playback, the state from the first time is kept.
    /// </summary>
    public void Playing(Guid user, Guid itemId, Guid playlistId, OwnState before, bool broadcast = false, bool rewatch = false, string? list = null)
    {
        Prune();
        _sittings.AddOrUpdate(
            (user, itemId),
            _ => new PlaylistSittingState(user, itemId, playlistId, before, _time.GetUtcNow(), broadcast, Rewatch: rewatch, List: list),
            (_, old) => old with { PlaylistId = playlistId, Broadcast = broadcast, Channel = false, Rewatch = rewatch, List = list, At = _time.GetUtcNow() });
        _log?.Note(user, Raven.Companion.WatchLog.WatchLogBook.Said, itemId, e => e with { PlaylistId = playlistId, Before = before });
    }

    /// <summary>[user]'s playback of [itemId] is on channel [channel], watched alone (with a group, <see cref="WatchSessions"/> keeps it); their own state before it being [before] (kept from the first time it's said).</summary>
    public void OnChannel(Guid user, Guid itemId, Guid channel, OwnState before)
    {
        Prune();
        _sittings.AddOrUpdate(
            (user, itemId),
            _ => new PlaylistSittingState(user, itemId, channel, before, _time.GetUtcNow(), Channel: true),
            (_, old) => old with { PlaylistId = channel, Broadcast = false, Channel = true, Rewatch = false, List = null, At = _time.GetUtcNow() });
        _log?.Note(user, Raven.Companion.WatchLog.WatchLogBook.Said, itemId, e => e with { Reason = "channel", Before = before });
    }

    /// <summary>[user]'s next stop of [itemId] is only a restart (another track, a conversion): the playback goes on after it.</summary>
    public void GoesOn(Guid user, Guid itemId) => _goingOn.Say(user, itemId);

    /// <summary>[user]'s playback of [itemId] is theirs after all: nothing is put back or recorded.</summary>
    public void NotInPlaylist(Guid user, Guid itemId) => _sittings.TryRemove((user, itemId), out _);

    /// <summary>The playlist [user]'s playback of [itemId] is a sitting of, if it is.</summary>
    public Guid? For(Guid user, Guid itemId) =>
        _sittings.TryGetValue((user, itemId), out var s) && !s.Channel && _time.GetUtcNow() - s.At < Keep ? s.PlaylistId : null;

    /// <summary>Whether [user]'s playback of [itemId] is part of a rewatch or from a watchlist: a viewing of their own, unlike a playlist's (their diary says it so).</summary>
    public bool OwnViewing(Guid user, Guid itemId) => _sittings.TryGetValue((user, itemId), out var s) && (s.Rewatch || s.List is not null) && _time.GetUtcNow() - s.At < Keep;

    /// <summary>
    /// Whether what [sitting] played also counts as the person's own: an episode reached in a rewatch that they
    /// hadn't watched before (a new one). Nothing is put back then; the rewatch moves on all the same.
    /// </summary>
    public static bool CountsAsOwn(PlaylistSittingState sitting) => sitting.Rewatch && !sitting.Before.Played;

    /// <summary>Whether [user]'s playback of [itemId] is on a channel.</summary>
    public bool OnChannelNow(Guid user, Guid itemId) => _sittings.TryGetValue((user, itemId), out var s) && s.Channel && _time.GetUtcNow() - s.At < Keep;

    /// <summary>Everything kept, for the next logic.</summary>
    public IReadOnlyList<PlaylistSittingState> ExportState() => _sittings.Values.ToList();

    /// <summary>Takes what the previous logic kept.</summary>
    public void ImportState(IEnumerable<PlaylistSittingState> sittings)
    {
        foreach (var s in sittings)
        {
            _sittings[(s.UserId, s.ItemId)] = s;
        }
    }

    /// <summary>
    /// [user]'s sitting of [itemId] stopped at [positionMs] ([ended]: played to the end): the playlist's
    /// record moves on, then their own state is put back. False when it wasn't a sitting.
    /// </summary>
    public bool Stopped(Guid user, Guid itemId, long positionMs, bool ended)
    {
        // Only a restart: kept for the stop that ends it.
        var found = _goingOn.Take(user, itemId) ? _sittings.TryGetValue((user, itemId), out var sitting) : _sittings.TryRemove((user, itemId), out sitting);
        if (!found || sitting is null || _time.GetUtcNow() - sitting.At >= Keep)
        {
            return false;
        }

        var item = _library.GetItemById(itemId);
        var runtime = item?.RunTimeTicks is { } t ? t / TimeSpan.TicksPerMillisecond : (long?)null;
        // The record first: an app waiting for the own state to come back then reads it moved on.
        if (!sitting.Channel)
        {
            _book.Stopped(user, sitting.PlaylistId, itemId, positionMs, runtime, ended, _time.GetUtcNow().ToUnixTimeMilliseconds(), sitting.Broadcast, sitting.Rewatch, sitting.List);
        }
        else if (ended || (runtime is > 0 && positionMs >= runtime.Value * PlaylistRules.WatchedShare))
        {
            _channels?.Add(user, new Raven.Companion.Channels.ChannelUse(sitting.PlaylistId), itemId);
        }

        if (CountsAsOwn(sitting))
        {
            return true;
        }

        if (_users.GetUserById(user) is { } person && item is not null && _userData.GetUserData(person, item) is { } data)
        {
            GroupPlays.Apply(data, sitting.Before);
            Raven.Companion.WatchLog.WatchLogBook.Saving(Raven.Companion.WatchLog.WatchLogBook.PutBack, () => _userData.SaveUserData(person, item, data, MediaBrowser.Model.Entities.UserDataSaveReason.UpdateUserData, CancellationToken.None));
        }

        return true;
    }

    private void OnStopped(object? sender, PlaybackStopEventArgs e)
    {
        try
        {
            if (e.Item is null)
            {
                return;
            }

            var position = (e.PlaybackPositionTicks ?? 0) / TimeSpan.TicksPerMillisecond;
            foreach (var user in e.Users ?? new List<Jellyfin.Database.Implementations.Entities.User>())
            {
                Stopped(user.Id, e.Item.Id, position, e.PlayedToCompletion);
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
        foreach (var (key, s) in _sittings)
        {
            if (now - s.At >= Keep)
            {
                _sittings.TryRemove(key, out _);
            }
        }
    }
}
