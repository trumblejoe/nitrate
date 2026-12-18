using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaSegments;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Scanning;

namespace Nitrate.Companion.Openings;

/// <summary>
/// Makes opening clips (feature <c>openings</c>), the first of the overnight jobs
/// (<see cref="Overnight.OvernightWork"/>, which decides when work runs): for each show, a short,
/// silent 720p H.264 clip of its first season's opening (the intro marked for Skip Intro in one of
/// its first episodes), which the apps download once and loop behind the show's pages. Every show is
/// looked at once a night, in rank order (<see cref="Clips.TitleRankRules"/>: watched and acclaimed
/// first); past the storage cap, a show gives up its clip only to one ranked clearly above it.
/// </summary>
public sealed class OpeningMaker : Overnight.IOvernightJob
{
    private const string LogName = "Opening clips"; // English on purpose: the task's name in the log

    private readonly OpeningStore _store;
    private readonly ILibraryManager _library;
    private readonly IMediaSegmentManager _segments;
    private readonly ILogger<OpeningMaker> _log;
    private readonly Nitrate.Companion.Clips.FrameLooker _looker;
    private readonly Nitrate.Companion.Clips.TitleSwitches? _switches;
    private readonly Nitrate.Companion.Clips.TitleRanking _ranking;
    private readonly Nitrate.Companion.Clips.ClipFraming _framing;
    private DateOnly? _lookedOn;
    private Queue<Guid> _work = new();

    /// <summary>Initializes a new instance of the <see cref="OpeningMaker"/> class.</summary>
    public OpeningMaker(OpeningStore store, ILibraryManager library, IMediaSegmentManager segments, ILogger<OpeningMaker> log, Nitrate.Companion.Clips.FrameLooker? looker = null, Nitrate.Companion.Clips.TitleSwitches? switches = null, Nitrate.Companion.Clips.TitleRanking? ranking = null, Nitrate.Companion.Clips.ClipFraming? framing = null)
    {
        _framing = framing ?? new Nitrate.Companion.Clips.ClipFraming();
        _switches = switches;
        _ranking = ranking ?? new Nitrate.Companion.Clips.TitleRanking(new Dictionary<Guid, Nitrate.Companion.Clips.TitleRank>());
        _looker = looker ?? new Nitrate.Companion.Clips.FrameLooker(null);
        _store = store;
        _library = library;
        _segments = segments;
        _log = log;
    }

    /// <inheritdoc />
    public async Task<bool> StepAsync(Overnight.OvernightNight night, CancellationToken token)
    {
        var settings = _store.Settings;
        if (!settings.On)
        {
            return false;
        }

        // Once a night: every show, in the order they're made.
        if (_lookedOn != night.Date)
        {
            _lookedOn = night.Date;
            _ranking.Refresh(night.Date);
            _work = new Queue<Guid>(Order());
            if (_work.Count > 0)
            {
                TaskLog.Write(LogName, $"looking at {_work.Count} shows");
            }
        }

        if (!_work.TryDequeue(out var show))
        {
            return false;
        }

        if (_library.GetItemById(show) is Series series && _switches?.IsOff(series.Id) != true
            && !await LookAtAsync(series, settings, night, false, token).ConfigureAwait(false))
        {
            // Someone started playing: this show goes back to the front for later tonight.
            _work = new Queue<Guid>(new[] { series.Id }.Concat(_work));
        }

        return true;
    }

    /// <inheritdoc />
    public async Task<bool> MakeNowAsync(Guid title, Overnight.OvernightNight night, CancellationToken token)
    {
        var settings = _store.Settings;
        if (!settings.On || _switches?.IsOff(title) == true || _library.GetItemById(title) is not Series series)
        {
            return true;
        }

        TaskLog.Write(LogName, $"{series.Name}: made now, as asked");
        return await LookAtAsync(series, settings, night, true, token).ConfigureAwait(false);
    }

    /// <summary>The shows in rank order; the library's gone ones forgotten.</summary>
    private List<Guid> Order()
    {
        var shows = _library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.Series }, Recursive = true }).OfType<Series>().ToList();
        _store.KeepOnly(shows.Select(s => s.Id).ToHashSet());
        return Nitrate.Companion.Clips.TitleRankRules.InOrder(shows, s => _ranking.Of(s.Id))
            .Select(s => s.Id)
            .ToList();
    }

    /// <summary>Looks at [series]: its clip made, made again ([force]: whatever it was), or left as it is; false when stopped because someone played.</summary>
    private async Task<bool> LookAtAsync(Series series, OpeningSettings settings, Overnight.OvernightNight night, bool force, CancellationToken token)
    {
        var old = _store.Get(series.Id);

        // Removed by an administrator: nothing in its place until Restore, whatever else changes.
        if (old?.Status == OpeningStatus.Removed)
        {
            return true;
        }

        var sources = await SourcesAsync(series, token).ConfigureAwait(false);
        if (sources.Count == 0)
        {
            if (old?.Status != OpeningStatus.None)
            {
                _store.Put(series.Id, new OpeningClip(OpeningStatus.None, null, 0, null, string.Empty, DateTimeOffset.UtcNow));
            }

            return true;
        }

        var version = OpeningRules.VersionOf(sources[0]);
        if (!force && old?.Status == OpeningStatus.Ready && old.Version == version && old.Id is { } id && File.Exists(_store.PathOf(id)))
        {
            // Made before clips were framed: where its people are is found now.
            await _framing.FrameKeptAsync(_store, series.Id, token).ConfigureAwait(false);
            return true;
        }

        if (!force && old?.Status == OpeningStatus.Failed && old.Version == version && DateTimeOffset.UtcNow - old.At < OpeningRules.RetryAfter)
        {
            return true;
        }

        // Kept out by the filter: not made again from the same episode until made again on purpose.
        if (!force && old?.Status == OpeningStatus.KeptOut && old.Version == version)
        {
            return true;
        }

        // Given up for room lately: not made again until its turn comes back (or it moves up).
        var rank = _ranking.Of(series.Id);
        if (!force && Nitrate.Companion.Clips.TitleRankRules.StillDropped(old?.Dropped, old?.DroppedTier, rank.Tier, DateTimeOffset.UtcNow))
        {
            return true;
        }

        if (!_store.MakeRoom(series.Id, settings.MaxBytes, rank, (k, _) => _ranking.Of(k)))
        {
            return true;
        }

        return await MakeAsync(series, sources, night, token).ConfigureAwait(false);
    }

    /// <summary>The openings [series]'s clip may be cut from, in order: its first season's first episodes' marked intros.</summary>
    private async Task<List<OpeningSource>> SourcesAsync(Series series, CancellationToken token)
    {
        var episodes = _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Episode },
            Recursive = true,
            IsVirtualItem = false,
            AncestorIds = new[] { series.Id },
        }).OfType<Episode>().Where(e => !string.IsNullOrEmpty(e.Path)).ToList();
        var sources = new List<OpeningSource>();
        foreach (var e in OpeningRules.EpisodesToTry(episodes, e => e.ParentIndexNumber, e => e.IndexNumber))
        {
            token.ThrowIfCancellationRequested();
            var marks = await _segments.GetSegmentsAsync(e, new[] { MediaSegmentType.Intro }, _library.GetLibraryOptions(e), true).ConfigureAwait(false);
            if (OpeningRules.Opening(marks.Select(m => (m.StartTicks / TimeSpan.TicksPerMillisecond, m.EndTicks / TimeSpan.TicksPerMillisecond))) is { } o)
            {
                sources.Add(new OpeningSource(e.Id, e.Path, o.StartMs, o.EndMs, Intros.IntroScanJob.VersionOf(e)));
            }
        }

        return sources;
    }

    /// <summary>Makes [series]'s clip from the first of [sources] that makes one; false when stopped because someone played.</summary>
    private async Task<bool> MakeAsync(Series series, List<OpeningSource> sources, Overnight.OvernightNight night, CancellationToken token)
    {
        string? problem = null;
        var keptOut = false;
        string? keptWhy = null;
        foreach (var source in sources)
        {
            var picture = PictureOf(source.Episode);
            if (picture is null || OpeningRules.Unusable(picture) is { } why)
            {
                problem = picture is null ? "no video stream" : OpeningRules.Unusable(picture); // English on purpose: shown on the admin's dashboard and in the log
                continue;
            }

            if (!File.Exists(source.Path))
            {
                problem = "the file isn't on disk"; // English on purpose: shown on the admin's dashboard and in the log
                continue;
            }

            // Every clip's frames and cues are checked first (violence, nudity): one kept out isn't made.
            var episode = _library.GetItemById(source.Episode);
            var length = Math.Min(source.EndMs - source.StartMs, (long)OpeningRules.ClipLength.TotalMilliseconds);
            var look = episode is null
                ? new Nitrate.Companion.Clips.ClipLook(false, false, false, 0, "the episode is gone") // English on purpose: shown on the admin's dashboard and in the log
                : await Nitrate.Companion.Clips.ClipCheck.CheckAsync(_looker, episode, source.Path, source.StartMs, source.StartMs + length, OpeningRules.IsHdr(picture), night.Playing, token).ConfigureAwait(false);
            if (look.Paused)
            {
                return false;
            }

            if (look.Problem != null || look.KeptOut)
            {
                problem = look.Problem ?? problem;
                keptOut |= look.KeptOut;
                keptWhy ??= look.Why;
                continue;
            }

            var id = Guid.NewGuid().ToString("N");
            var part = Path.Combine(_store.Folder, id + ".part");
            var outcome = await night.FfmpegAsync(OpeningRules.Arguments(source, picture, part), part, "the opening", token).ConfigureAwait(false);
            if (outcome.Paused)
            {
                return false;
            }

            if (outcome.Bytes > 0)
            {
                File.Move(part, _store.PathOf(id), true);
                var made = new OpeningClip(OpeningStatus.Ready, id, outcome.Bytes, source.Episode, OpeningRules.VersionOf(source), DateTimeOffset.UtcNow, Calm: look.Calm, StartMs: source.StartMs);
                _store.Put(series.Id, await _framing.FramedAsync(made, _store.PathOf(id), token).ConfigureAwait(false));
                TaskLog.Write(LogName, $"{series.Name}: made ({outcome.Bytes / 1024} KB)");
                return true;
            }

            problem = outcome.Problem;
        }

        if (keptOut && problem == null)
        {
            _store.Put(series.Id, new OpeningClip(OpeningStatus.KeptOut, null, 0, null, OpeningRules.VersionOf(sources[0]), DateTimeOffset.UtcNow, keptWhy));
            TaskLog.Write(LogName, $"{series.Name}: left out by the filter ({keptWhy ?? "violence or nudity"})");
            return true;
        }

        _store.Put(series.Id, new OpeningClip(OpeningStatus.Failed, null, 0, null, OpeningRules.VersionOf(sources[0]), DateTimeOffset.UtcNow, problem));
        TaskLog.Write(LogName, $"{series.Name}: couldn't be made ({problem})", warning: true);
        _log.LogWarning("{Task}: {Series} couldn't be made: {Problem}", LogName, series.Name, problem);
        return true;
    }

    private SourcePicture? PictureOf(Guid episode)
    {
        var video = _library.GetItemById(episode)?.GetMediaStreams().FirstOrDefault(s => s.Type == MediaStreamType.Video);
        return video is null ? null : new SourcePicture(video.Height, video.RealFrameRate ?? video.AverageFrameRate, video.ColorTransfer, video.DvProfile);
    }
}
