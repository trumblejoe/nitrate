using System.Collections.Concurrent;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Session;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Hosting;
using Raven.Companion.Partners;
using Raven.Companion.Playlists;

namespace Raven.Companion.WatchLog;

/// <summary>
/// Writes <see cref="WatchLogBook"/> from Jellyfin's own events, whichever app they come from: playbacks
/// starting and stopping, with who each was for as it stopped, and every change to a watched mark, a play
/// count or a resume point with Jellyfin's reason for it. A playback moving on isn't written, only the
/// mark it may set. Registered before <see cref="GroupPlays"/> and <see cref="PlaylistSittings"/>, which
/// forget whom a playback was for as it stops.
/// </summary>
public class WatchLogRecorder : IHostedService
{
    private const int MostKnown = 5000;
    private static readonly TimeSpan Lately = TimeSpan.FromHours(12);

    private readonly WatchLogBook _log;
    private readonly ISessionManager _sessions;
    private readonly IUserDataManager _userData;
    private readonly GroupPlays _groups;
    private readonly PlaylistSittings _sittings;
    private readonly WatchSessions _live;
    private readonly TimeProvider _time;
    private readonly ConcurrentDictionary<(Guid User, Guid Item), OwnState> _known = new();
    private readonly ConcurrentDictionary<(Guid User, Guid Item), DateTimeOffset> _forGroup = new();

    /// <summary>Initializes a new instance of the <see cref="WatchLogRecorder"/> class.</summary>
    public WatchLogRecorder(WatchLogBook log, ISessionManager sessions, IUserDataManager userData, GroupPlays groups, PlaylistSittings sittings, WatchSessions live, TimeProvider time)
    {
        _log = log;
        _sessions = sessions;
        _userData = userData;
        _groups = groups;
        _sittings = sittings;
        _live = live;
        _time = time;
    }

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        _sessions.PlaybackStart += OnStart;
        _sessions.PlaybackStopped += OnStopped;
        _userData.UserDataSaved += OnSaved;
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public Task StopAsync(CancellationToken cancellationToken)
    {
        _sessions.PlaybackStart -= OnStart;
        _sessions.PlaybackStopped -= OnStopped;
        _userData.UserDataSaved -= OnSaved;
        return Task.CompletedTask;
    }

    /// <summary>[user]'s playback of [itemId] stopped: who it was for, and whether that looks wrong.</summary>
    public void Stopped(Guid user, Guid itemId, long? positionMs, bool completed, string? device, string? app)
    {
        var groups = _groups.For(user, itemId);
        var playlist = _sittings.For(user, itemId);
        var channel = _sittings.OnChannelNow(user, itemId);
        var now = _time.GetUtcNow();
        string? flag = null;
        if (groups is not null)
        {
            Forget(_forGroup);
            _forGroup[(user, itemId)] = now;
        }
        else if (playlist is null && !channel)
        {
            flag = _live.SessionOn(user, itemId) is not null ? WatchLogBook.InSession
                : _forGroup.TryGetValue((user, itemId), out var at) && now - at < Lately ? WatchLogBook.AfterGroup : null;
        }

        _log.Note(user, WatchLogBook.Stopped, itemId, e => e with
        {
            Device = device, App = app, GroupIds = groups, PlaylistId = playlist, PositionMs = positionMs, Completed = completed,
            Reason = channel ? "channel" : null, Flag = flag,
        });
    }

    /// <summary>[user]'s own state for [itemId] was saved as [after] for [reason].</summary>
    public void Saved(Guid user, Guid itemId, OwnState after, UserDataSaveReason reason)
    {
        Forget(_known);
        var before = _known.TryGetValue((user, itemId), out var b) ? b : null;
        _known[(user, itemId)] = after;
        // Every few seconds while it plays, and as it starts: only a mark it sets matters.
        var playing = reason is UserDataSaveReason.PlaybackProgress or UserDataSaveReason.PlaybackStart;
        // Thousands at once: said in one line (MarksKeeper), else they'd push everything else out.
        if (WatchLogBook.Cause == WatchLogBook.Restored)
        {
            return;
        }

        if (playing ? before is null || before.Played == after.Played : before == after || reason == UserDataSaveReason.UpdateUserRating)
        {
            return;
        }

        var cause = WatchLogBook.Cause;
        _log.Note(user, cause == WatchLogBook.PutBack ? WatchLogBook.PutBack : WatchLogBook.Changed, itemId, e => e with { Before = before, After = after, Reason = cause ?? reason.ToString() });
    }

    private static void Forget<T>(ConcurrentDictionary<(Guid User, Guid Item), T> kept)
    {
        if (kept.Count > MostKnown)
        {
            kept.Clear();
        }
    }

    private void OnStart(object? sender, PlaybackProgressEventArgs e)
    {
        try
        {
            if (e.Item is not Video item)
            {
                return;
            }

            foreach (var user in e.Users ?? new List<Jellyfin.Database.Implementations.Entities.User>())
            {
                _log.Note(user.Id, WatchLogBook.Started, item.Id, n => n with { Device = e.DeviceName, App = e.ClientName, PositionMs = Ms(e.PlaybackPositionTicks) });
            }
        }
        catch (Exception)
        {
            // Never in the way of playback.
        }
    }

    private void OnStopped(object? sender, PlaybackStopEventArgs e)
    {
        try
        {
            if (e.Item is not Video item)
            {
                return;
            }

            foreach (var user in e.Users ?? new List<Jellyfin.Database.Implementations.Entities.User>())
            {
                Stopped(user.Id, item.Id, Ms(e.PlaybackPositionTicks), e.PlayedToCompletion, e.DeviceName, e.ClientName);
            }
        }
        catch (Exception)
        {
            // Never in the way of playback.
        }
    }

    private void OnSaved(object? sender, UserDataSaveEventArgs e)
    {
        try
        {
            if (e.Item is Video item && e.UserData is { } data)
            {
                Saved(e.UserId, item.Id, OwnState.Of(data), e.SaveReason);
            }
        }
        catch (Exception)
        {
            // Never in the way of a save.
        }
    }

    private static long? Ms(long? ticks) => ticks / TimeSpan.TicksPerMillisecond;
}
