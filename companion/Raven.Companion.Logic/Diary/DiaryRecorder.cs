using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Session;
using Microsoft.Extensions.Hosting;

namespace Raven.Companion.Diary;

/// <summary>
/// Writes the diary as people watch, in any app: when playback of a film or episode stops having
/// reached the end. Jellyfin says so itself (<see cref="PlaybackStopEventArgs.PlayedToCompletion"/>): the
/// title's Watched mark can't tell, as one watched before keeps it when it's opened and stopped at once.
/// Registered before <see cref="Raven.Companion.Partners.GroupPlays"/> and
/// <see cref="Raven.Companion.Playlists.PlaylistSittings"/> (LogicServices): they forget whom a playback
/// was for as it stops, and are told in the order they started.
/// </summary>
public class DiaryRecorder : IHostedService
{
    private readonly DiaryHub _diary;
    private readonly ISessionManager _sessions;
    private readonly Raven.Companion.Partners.GroupPlays _groupPlays;
    private readonly Raven.Companion.Playlists.PlaylistSittings _sittings;

    /// <summary>Initializes a new instance of the <see cref="DiaryRecorder"/> class.</summary>
    public DiaryRecorder(DiaryHub diary, ISessionManager sessions, Raven.Companion.Partners.GroupPlays groupPlays, Raven.Companion.Playlists.PlaylistSittings sittings)
    {
        _sittings = sittings;
        _groupPlays = groupPlays;
        _diary = diary;
        _sessions = sessions;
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

    /// <summary>The library's details of a title, as the diary keeps them (null: not a film or episode).</summary>
    public static DiaryTitle? Describe(BaseItem item) => item switch
    {
        Episode e => new DiaryTitle(e.Id, "Episode", e.Name, e.SeriesId, e.SeriesName, e.ParentIndexNumber, e.IndexNumber, e.ProductionYear, Runtime(e), e.Genres ?? Array.Empty<string>()),
        Movie m => new DiaryTitle(m.Id, "Movie", m.Name, null, null, null, null, m.ProductionYear, Runtime(m), m.Genres ?? Array.Empty<string>()),
        _ => null,
    };

    private static long? Runtime(BaseItem item) => item.RunTimeTicks is { } t ? t / TimeSpan.TicksPerMillisecond : null;

    private void OnStopped(object? sender, PlaybackStopEventArgs e)
    {
        try
        {
            if (Plugin.Instance?.Configuration.EnableDiary ?? true)
            {
                Stopped(e);
            }
        }
        catch (Exception)
        {
            // Never in the way of playback.
        }
    }

    /// <summary>A playback stopped: one entry for each person watching, when it reached the end.</summary>
    public void Stopped(PlaybackStopEventArgs e)
    {
        if (!e.PlayedToCompletion || e.Item is null || Describe(e.Item) is not { } title)
        {
            return;
        }

        foreach (var user in e.Users ?? new List<Jellyfin.Database.Implementations.Entities.User>())
        {
            // Watched for groups: kept as a group watch, apart from the person's own; a playlist sitting says which; a rewatch, or something from a watchlist, is a viewing of their own.
            var playlist = _sittings.OwnViewing(user.Id, e.Item.Id) ? null : _sittings.For(user.Id, e.Item.Id);
            _diary.Finished(user.Id, title, _groupPlays.For(user.Id, e.Item.Id), playlist);
        }
    }
}
