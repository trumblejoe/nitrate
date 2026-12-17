using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Clips;
using Nitrate.Companion.Openings;
using Nitrate.Companion.Scanning;

namespace Nitrate.Companion.Moments;

/// <summary>
/// The rules for moments, apart from the server so they can be tested: where in a film or a show's
/// first episode a moment is looked for (early on, so nothing is spoiled), how many frames are
/// looked at, and the clip around the best one. Never a trailer: always the title's own file.
/// </summary>
public static class MomentRules
{
    /// <summary>How long a moment is (it loops).</summary>
    public static readonly TimeSpan ClipLength = TimeSpan.FromSeconds(20);

    /// <summary>How much of the moment comes before the frame it was chosen by.</summary>
    public static readonly TimeSpan Before = TimeSpan.FromSeconds(4);

    /// <summary>Frames looked at for a moment, spread through the part it may come from.</summary>
    public const int Candidates = 10;

    /// <summary>Of those, the best tried in turn until one passes the whole clip's check.</summary>
    public const int Tried = 3;

    /// <summary>No moment starts within this of one someone chose "Not this clip" for.</summary>
    public static readonly TimeSpan AwayFromRefused = TimeSpan.FromSeconds(90);

    /// <summary>A moment that couldn't be made is tried again after this long.</summary>
    public static readonly TimeSpan RetryAfter = TimeSpan.FromDays(7);

    /// <summary>
    /// The part of a file a moment may come from: a film's 8% to 35%, an episode's 10% to 40% (past
    /// the opening, well before the ending, so nothing is spoiled).
    /// </summary>
    public static (long StartMs, long EndMs) Window(long runtimeMs, bool film) =>
        film ? ((long)(runtimeMs * 0.08), (long)(runtimeMs * 0.35)) : ((long)(runtimeMs * 0.10), (long)(runtimeMs * 0.40));

    /// <summary>The frames looked at: <see cref="Candidates"/> spread evenly through the window, none near a refused moment.</summary>
    public static IReadOnlyList<long> Times(long runtimeMs, bool film, IReadOnlyList<long>? refused)
    {
        var (start, end) = Window(runtimeMs, film);
        if (end - start < (long)ClipLength.TotalMilliseconds)
        {
            return Array.Empty<long>();
        }

        var step = (end - start) / Candidates;
        return Enumerable.Range(0, Candidates)
            .Select(i => start + (step / 2) + (i * step))
            .Where(t => refused == null || refused.All(r => Math.Abs(ClipAround(t).StartMs - r) >= (long)AwayFromRefused.TotalMilliseconds))
            .ToList();
    }

    /// <summary>The clip around a frame at [ms].</summary>
    public static (long StartMs, long EndMs) ClipAround(long ms)
    {
        var start = Math.Max(0, ms - (long)Before.TotalMilliseconds);
        return (start, start + (long)ClipLength.TotalMilliseconds);
    }

    /// <summary>What a title's moment is made from, in order: a film itself; a show's first season's first episodes.</summary>
    public static IReadOnlyList<T> SourcesOf<T>(bool film, T title, IEnumerable<T> episodes, Func<T, int?> season, Func<T, int?> number) =>
        film ? new[] { title } : OpeningRules.EpisodesToTry(episodes, season, number);
}

/// <summary>
/// Makes moment clips (feature <c>momentclips</c>), an overnight job after the opening clips
/// (<see cref="Overnight.OvernightWork"/>): for each film and show, a short, silent 720p clip of a good
/// moment from early in the film, or in its first episode, chosen by what the frames show
/// (<see cref="FrameJudge"/>: a good shot, not a black frame or credits) and checked like every clip
/// (<see cref="ClipCheck"/>: no violence or nudity in its frames or its subtitles' cues). The apps
/// download it once and loop it behind the title. Those asked for first; past the storage cap, a
/// title asked for longer ago gives up its moment for one asked for since.
/// </summary>
public sealed class MomentMaker : Overnight.IOvernightJob
{
    private const string LogName = "Moments"; // English on purpose: the task's name in the log

    private readonly OpeningStore _store;
    private readonly ILibraryManager _library;
    private readonly ILogger<MomentMaker> _log;
    private readonly FrameLooker _looker;
    private readonly TitleSwitches? _switches;
    private DateOnly? _lookedOn;
    private Queue<Guid> _work = new();

    /// <summary>Initializes a new instance of the <see cref="MomentMaker"/> class.</summary>
    public MomentMaker(MomentStore store, ILibraryManager library, ILogger<MomentMaker> log, FrameLooker? looker = null, TitleSwitches? switches = null)
    {
        _switches = switches;
        _store = store.Clips;
        _library = library;
        _log = log;
        _looker = looker ?? new FrameLooker(null);
    }

    /// <inheritdoc />
    public async Task<bool> StepAsync(Overnight.OvernightNight night, CancellationToken token)
    {
        var settings = _store.Settings;
        if (!settings.On)
        {
            return false;
        }

        if (_lookedOn != night.Date)
        {
            _lookedOn = night.Date;
            _work = new Queue<Guid>(Order());
            if (_work.Count > 0)
            {
                TaskLog.Write(LogName, $"looking at {_work.Count} titles");
            }
        }

        if (!_work.TryDequeue(out var id))
        {
            return false;
        }

        if (_library.GetItemById(id) is { } title and (Movie or Series) && _switches?.IsOff(title.Id) != true
            && !await LookAtAsync(title, settings, night, false, token).ConfigureAwait(false))
        {
            Requeue(title.Id);
        }

        return true;
    }

    /// <inheritdoc />
    public async Task<bool> MakeNowAsync(Guid title, Overnight.OvernightNight night, CancellationToken token)
    {
        var settings = _store.Settings;
        if (!settings.On || _switches?.IsOff(title) == true || _library.GetItemById(title) is not { } item || item is not (Movie or Series))
        {
            return true;
        }

        TaskLog.Write(LogName, $"{item.Name}: made now, as asked");
        return await LookAtAsync(item, settings, night, true, token).ConfigureAwait(false);
    }

    /// <summary>Films and shows, those asked for most recently first, then the rest newest added first; the library's gone ones forgotten.</summary>
    private List<Guid> Order()
    {
        var titles = _library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series }, Recursive = true, IsVirtualItem = false }).ToList();
        _store.KeepOnly(titles.Select(t => t.Id).ToHashSet());
        var all = _store.All;
        return titles
            .OrderByDescending(t => all.GetValueOrDefault(t.Id)?.Asked ?? DateTimeOffset.MinValue)
            .ThenByDescending(t => t.DateCreated)
            .Select(t => t.Id)
            .ToList();
    }

    // False when stopped because someone played; [force]: made again whatever it was.
    private async Task<bool> LookAtAsync(BaseItem title, OpeningSettings settings, Overnight.OvernightNight night, bool force, CancellationToken token)
    {
        var old = _store.Get(title.Id);
        var sources = Sources(title);
        if (sources.Count == 0)
        {
            if (old?.Status != OpeningStatus.None)
            {
                _store.Put(title.Id, new OpeningClip(OpeningStatus.None, null, 0, null, string.Empty, DateTimeOffset.UtcNow, Refused: old?.Refused));
            }

            return true;
        }

        var version = Intros.IntroScanJob.VersionOf(sources[0]);
        if (!force && old?.Status == OpeningStatus.Ready && old.Version == version && old.Id is { } id && File.Exists(_store.PathOf(id)))
        {
            return true;
        }

        if (!force && old?.Status is OpeningStatus.Failed or OpeningStatus.KeptOut && old.Version == version && DateTimeOffset.UtcNow - old.At < MomentRules.RetryAfter)
        {
            return true;
        }

        if (!_store.MakeRoom(title.Id, settings.MaxBytes))
        {
            return true;
        }

        return await MakeAsync(title, sources, old?.Refused, night, token).ConfigureAwait(false);
    }

    private List<BaseItem> Sources(BaseItem title)
    {
        var film = title is Movie;
        var episodes = film ? new List<BaseItem>() : _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Episode },
            Recursive = true,
            IsVirtualItem = false,
            AncestorIds = new[] { title.Id },
        }).ToList();
        return MomentRules.SourcesOf(film, title, episodes, e => e.ParentIndexNumber, e => e.IndexNumber)
            .Where(s => !string.IsNullOrEmpty(s.Path) && File.Exists(s.Path) && (s.RunTimeTicks ?? 0) > 0)
            .ToList();
    }

    private async Task<bool> MakeAsync(BaseItem title, List<BaseItem> sources, IReadOnlyList<long>? refused, Overnight.OvernightNight night, CancellationToken token)
    {
        string? problem = null;
        string? keptWhy = null;
        var version = Intros.IntroScanJob.VersionOf(sources[0]);
        foreach (var source in sources)
        {
            var picture = PictureOf(source);
            if (picture is null || OpeningRules.Unusable(picture) is not null)
            {
                problem = picture is null ? "no video stream" : OpeningRules.Unusable(picture); // English on purpose: shown on the admin's dashboard and in the log
                continue;
            }

            var hdr = OpeningRules.IsHdr(picture);
            var runtime = (source.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;
            var ready = await _looker.PrepareAsync(token).ConfigureAwait(false);
            if (ready != null)
            {
                problem = ready;
                break;
            }

            // The frames looked at, best moment first; none kept out.
            var looked = new List<(long At, double Good)>();
            foreach (var at in MomentRules.Times(runtime, title is Movie, refused))
            {
                if (night.Playing())
                {
                    return false;
                }

                FrameVerdict? verdict;
                using (await FileReading.Gate.EnterAsync(token).ConfigureAwait(false))
                {
                    verdict = await _looker.LookAtAsync(source.Path, at, hdr, token).ConfigureAwait(false);
                }

                if (verdict is { KeptOut: false })
                {
                    looked.Add((at, verdict.Good));
                }
                else if (verdict != null)
                {
                    keptWhy ??= FrameLooker.WhyOf(verdict, at);
                }
            }

            foreach (var (at, _) in looked.OrderByDescending(l => l.Good).Take(MomentRules.Tried))
            {
                var (start, end) = MomentRules.ClipAround(at);
                var look = await ClipCheck.CheckAsync(_looker, source, source.Path, start, end, hdr, night.Playing, token).ConfigureAwait(false);
                if (look.Paused)
                {
                    return false;
                }

                if (look.KeptOut || look.Problem != null)
                {
                    problem = look.Problem ?? problem;
                    keptWhy ??= look.Why;
                    continue;
                }

                var id = Guid.NewGuid().ToString("N");
                var part = Path.Combine(_store.Folder, id + ".part");
                var clip = new OpeningSource(source.Id, source.Path, start, end, version);
                var outcome = await night.FfmpegAsync(OpeningRules.Arguments(clip, picture, part), part, "a moment", token).ConfigureAwait(false);
                if (outcome.Paused)
                {
                    return false;
                }

                if (outcome.Bytes > 0)
                {
                    File.Move(part, _store.PathOf(id), true);
                    _store.Put(title.Id, new OpeningClip(OpeningStatus.Ready, id, outcome.Bytes, source.Id, version, DateTimeOffset.UtcNow, Calm: look.Calm, StartMs: start, Refused: refused));
                    TaskLog.Write(LogName, $"{title.Name}: made ({outcome.Bytes / 1024} KB)");
                    return true;
                }

                problem = outcome.Problem;
            }
        }

        var status = problem == null ? OpeningStatus.KeptOut : OpeningStatus.Failed;
        _store.Put(title.Id, new OpeningClip(status, null, 0, null, version, DateTimeOffset.UtcNow, problem ?? keptWhy, Refused: refused));
        TaskLog.Write(LogName, problem == null ? $"{title.Name}: no moment passed the filter ({keptWhy ?? "violence or nudity"})" : $"{title.Name}: couldn't be made ({problem})", warning: problem != null);
        if (problem != null)
        {
            _log.LogWarning("{Task}: {Title} couldn't be made: {Problem}", LogName, title.Name, problem);
        }

        return true;
    }

    private void Requeue(Guid title) => _work = new Queue<Guid>(new[] { title }.Concat(_work));

    private static SourcePicture? PictureOf(BaseItem item)
    {
        var video = item.GetMediaStreams().FirstOrDefault(s => s.Type == MediaStreamType.Video);
        return video is null ? null : new SourcePicture(video.Height, video.RealFrameRate ?? video.AverageFrameRate, video.ColorTransfer, video.DvProfile);
    }
}

/// <summary>Moments' own store: the same kind of records and files as opening clips, kept apart (kind <c>moments</c>, folder <c>moments/</c>).</summary>
public sealed class MomentStore
{
    /// <summary>Initializes a new instance of the <see cref="MomentStore"/> class.</summary>
    public MomentStore(Nitrate.Companion.Storage.CompanionDb? db, string folder)
    {
        Clips = new OpeningStore(db, folder, "moments", new OpeningSettings(On: true, MaxMegabytes: DefaultMegabytes));
    }

    /// <summary>The default space for moments (a moment takes about 2 to 4 MB).</summary>
    public const int DefaultMegabytes = 1024;

    /// <summary>The moments, kept like opening clips.</summary>
    public OpeningStore Clips { get; }
}
