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

    /// <summary>A show's later moments at most (one from each of these episodes), spread through it.</summary>
    public const int LaterPerShow = 12;

    /// <summary>
    /// The episodes a show's later moments come from: its regular seasons' episodes in airing order
    /// (specials only when there are no others), past the episodes its first moment is made from
    /// ([first]), every other one at the closest, at most <see cref="LaterPerShow"/>, spread evenly.
    /// A person is shown the latest moment they've reached (<see cref="Shown{T}"/>), so these never spoil.
    /// </summary>
    public static IReadOnlyList<T> LaterSources<T>(IEnumerable<T> episodes, IReadOnlyCollection<T> first, Func<T, int?> season, Func<T, int?> number)
    {
        var all = episodes.ToList();
        var regular = all.Any(e => season(e) is > 0) ? all.Where(e => season(e) is > 0) : all.Where(e => season(e) == 0);
        var rest = regular
            .Where(e => !first.Contains(e))
            .OrderBy(e => season(e) ?? int.MaxValue)
            .ThenBy(e => number(e) ?? int.MaxValue)
            .ToList();
        if (rest.Count <= 2 * LaterPerShow)
        {
            return rest.Where((_, i) => i % 2 == 1).ToList();
        }

        return Enumerable.Range(1, LaterPerShow).Select(k => rest[(int)((long)k * rest.Count / LaterPerShow) - 1]).ToList();
    }

    /// <summary>Whether someone has reached a later moment: watched its episode, or stopped past the moment's end in it.</summary>
    public static bool Reached(bool played, long positionMs, long clipStartMs) =>
        played || positionMs >= clipStartMs + (long)ClipLength.TotalMilliseconds;

    /// <summary>
    /// The moment someone is shown: of a show's moments (its first, always reached, and its later
    /// ones), the latest in the show that they've reached; null when none is.
    /// </summary>
    public static T? Shown<T>(IEnumerable<(T Clip, int Season, int Number, bool Reached)> moments)
        where T : class =>
        moments.Where(m => m.Reached).OrderBy(m => m.Season).ThenBy(m => m.Number).Select(m => m.Clip).LastOrDefault();

    /// <summary>What a title's moment is made from, in order: a film itself; a show's first season's first episodes.</summary>
    public static IReadOnlyList<T> SourcesOf<T>(bool film, T title, IEnumerable<T> episodes, Func<T, int?> season, Func<T, int?> number) =>
        film ? new[] { title } : OpeningRules.EpisodesToTry(episodes, season, number);
}

/// <summary>
/// Makes moment clips (feature <c>momentclips</c>), an overnight job after the opening clips
/// (<see cref="Overnight.OvernightWork"/>): for each film and show, a short, silent 720p clip of a good
/// moment from early in the film, or in its first episode, chosen by what the frames show
/// (<see cref="FrameJudge"/>: a good shot, not a black frame or credits) and checked like every clip
/// (<see cref="ClipCheck"/>: no violence or nudity in its frames or its subtitles' cues). Then, once
/// every title's first moment is settled, a show's later moments, one from each of a few episodes
/// spread through it (<see cref="MomentRules.LaterSources{T}"/>), one at a time; a person is shown
/// only the latest one they've reached. The apps download a moment once and loop it behind the
/// title. Those asked for first; past the storage cap, later moments give way to first ones, and a
/// title asked for longer ago gives up its moment for one asked for since.
/// </summary>
public sealed class MomentMaker : Overnight.IOvernightJob
{
    private const string LogName = "Moments"; // English on purpose: the task's name in the log

    private readonly MomentStore _moments;
    private readonly OpeningStore _store;
    private readonly OpeningStore _later;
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
        _moments = store;
        _store = store.Clips;
        _later = store.Later;
        _library = library;
        _log = log;
        _looker = looker ?? new FrameLooker(null);
    }

    private enum Outcome
    {
        /// <summary>Nothing needed making.</summary>
        Nothing,

        /// <summary>A clip was made or tried.</summary>
        Worked,

        /// <summary>Stopped because someone played.</summary>
        Paused,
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

        if (_library.GetItemById(id) is not { } title || title is not (Movie or Series) || _switches?.IsOff(title.Id) == true)
        {
            return true;
        }

        var outcome = await LookAtAsync(title, settings, night, false, token).ConfigureAwait(false);
        if (outcome == Outcome.Paused)
        {
            Requeue(title.Id);
        }
        else if (outcome == Outcome.Worked && title is Series)
        {
            // Its later moments wait until every title's first moment is settled.
            _work.Enqueue(title.Id);
        }
        else if (outcome == Outcome.Nothing && title is Series)
        {
            switch (await LaterAsync(title, settings, night, token).ConfigureAwait(false))
            {
                case Outcome.Paused:
                    Requeue(title.Id);
                    break;
                case Outcome.Worked:
                    _work.Enqueue(title.Id);
                    break;
            }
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
        if (await LookAtAsync(item, settings, night, true, token).ConfigureAwait(false) == Outcome.Paused)
        {
            return false;
        }

        // Its later moments come with the night's work, the title first in line.
        if (item is Series)
        {
            Requeue(item.Id);
        }

        return true;
    }

    /// <summary>Films and shows, those asked for most recently first, then the rest newest added first; the library's gone ones forgotten.</summary>
    private List<Guid> Order()
    {
        var titles = _library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series }, Recursive = true, IsVirtualItem = false }).ToList();
        var present = titles.Select(t => t.Id).ToHashSet();
        _store.KeepOnly(present);
        _later.KeepOnly(_later.All
            .Where(e => e.Value.Owner is { } owner && present.Contains(owner) && _switches?.IsOff(owner) != true && _library.GetItemById(e.Key) is Episode)
            .Select(e => e.Key)
            .ToHashSet());
        var all = _store.All;
        return titles
            .OrderByDescending(t => all.GetValueOrDefault(t.Id)?.Asked ?? DateTimeOffset.MinValue)
            .ThenByDescending(t => t.DateCreated)
            .Select(t => t.Id)
            .ToList();
    }

    // The title's first moment; [force]: made again whatever it was.
    private async Task<Outcome> LookAtAsync(BaseItem title, OpeningSettings settings, Overnight.OvernightNight night, bool force, CancellationToken token)
    {
        var sources = Sources(title);
        return await LookAtAsync(_store, title.Id, null, title, title is Movie, sources, force, () => RoomForFirst(title.Id, settings.MaxBytes), night, token).ConfigureAwait(false);
    }

    // One of the show's later moments that needs making (the first in airing order), and those no longer wanted forgotten.
    private async Task<Outcome> LaterAsync(BaseItem show, OpeningSettings settings, Overnight.OvernightNight night, CancellationToken token)
    {
        if (_store.Get(show.Id)?.Status is null or OpeningStatus.Waiting)
        {
            return Outcome.Nothing;
        }

        var episodes = EpisodesOf(show);
        var first = MomentRules.SourcesOf(false, show, episodes, e => e.ParentIndexNumber, e => e.IndexNumber);
        var wanted = MomentRules.LaterSources(episodes, first.ToList(), e => e.ParentIndexNumber, e => e.IndexNumber)
            .Where(e => !string.IsNullOrEmpty(e.Path) && File.Exists(e.Path) && (e.RunTimeTicks ?? 0) > 0)
            .ToList();
        var ids = wanted.Select(e => e.Id).ToHashSet();
        foreach (var gone in _moments.LaterOf(show.Id).Select(l => l.Key).Where(k => !ids.Contains(k)).ToList())
        {
            _later.Remove(gone);
        }

        foreach (var episode in wanted)
        {
            var outcome = await LookAtAsync(_later, episode.Id, show.Id, show, false, new List<BaseItem> { episode }, false, () => _moments.Bytes < settings.MaxBytes, night, token).ConfigureAwait(false);
            if (outcome != Outcome.Nothing)
            {
                return outcome;
            }
        }

        return Outcome.Nothing;
    }

    // A first moment comes before any show's later ones: those of the shows asked for longest ago give way, then other titles' first moments as before.
    private bool RoomForFirst(Guid title, long maxBytes)
    {
        while (_moments.Bytes >= maxBytes)
        {
            var asked = _store.All;
            var giving = _later.All
                .Where(e => e.Value.Status == OpeningStatus.Ready)
                .OrderBy(e => e.Value.Owner is { } o ? asked.GetValueOrDefault(o)?.Asked ?? DateTimeOffset.MinValue : DateTimeOffset.MinValue)
                .Select(e => (Guid?)e.Key)
                .FirstOrDefault();
            if (giving is not { } g)
            {
                break;
            }

            _later.Remove(g);
        }

        return _store.MakeRoom(title, maxBytes - _later.Bytes);
    }

    // [store]'s clip for [key] from [sources] (tried in order): Nothing when it's up to date, or failed or was kept out within the week, or there's no room.
    private async Task<Outcome> LookAtAsync(OpeningStore store, Guid key, Guid? owner, BaseItem title, bool film, List<BaseItem> sources, bool force, Func<bool> room, Overnight.OvernightNight night, CancellationToken token)
    {
        var old = store.Get(key);
        if (sources.Count == 0)
        {
            if (old?.Status != OpeningStatus.None)
            {
                store.Put(key, new OpeningClip(OpeningStatus.None, null, 0, null, string.Empty, DateTimeOffset.UtcNow, Refused: old?.Refused, Owner: owner));
            }

            return Outcome.Nothing;
        }

        var version = Intros.IntroScanJob.VersionOf(sources[0]);
        if (!force && old?.Status == OpeningStatus.Ready && old.Version == version && old.Id is { } id && File.Exists(store.PathOf(id)))
        {
            return Outcome.Nothing;
        }

        if (!force && old?.Status is OpeningStatus.Failed or OpeningStatus.KeptOut && old.Version == version && DateTimeOffset.UtcNow - old.At < MomentRules.RetryAfter)
        {
            return Outcome.Nothing;
        }

        if (!room())
        {
            return Outcome.Nothing;
        }

        return await MakeAsync(store, key, owner, title, film, sources, old?.Refused, night, token).ConfigureAwait(false) ? Outcome.Worked : Outcome.Paused;
    }

    private List<BaseItem> EpisodesOf(BaseItem show) => _library.GetItemList(new InternalItemsQuery
    {
        IncludeItemTypes = new[] { BaseItemKind.Episode },
        Recursive = true,
        IsVirtualItem = false,
        AncestorIds = new[] { show.Id },
    }).ToList();

    private List<BaseItem> Sources(BaseItem title)
    {
        var film = title is Movie;
        var episodes = film ? new List<BaseItem>() : EpisodesOf(title);
        return MomentRules.SourcesOf(film, title, episodes, e => e.ParentIndexNumber, e => e.IndexNumber)
            .Where(s => !string.IsNullOrEmpty(s.Path) && File.Exists(s.Path) && (s.RunTimeTicks ?? 0) > 0)
            .ToList();
    }

    private async Task<bool> MakeAsync(OpeningStore store, Guid key, Guid? owner, BaseItem title, bool film, List<BaseItem> sources, IReadOnlyList<long>? refused, Overnight.OvernightNight night, CancellationToken token)
    {
        string? problem = null;
        string? keptWhy = null;
        var version = Intros.IntroScanJob.VersionOf(sources[0]);
        var name = owner == null ? title.Name : title.Name + " " + EpisodeLabel(sources[0]); // English on purpose: the log's own words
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
            foreach (var at in MomentRules.Times(runtime, film, refused))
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
                Directory.CreateDirectory(store.Folder);
                var part = Path.Combine(store.Folder, id + ".part");
                var clip = new OpeningSource(source.Id, source.Path, start, end, version);
                var outcome = await night.FfmpegAsync(OpeningRules.Arguments(clip, picture, part), part, "a moment", token).ConfigureAwait(false);
                if (outcome.Paused)
                {
                    return false;
                }

                if (outcome.Bytes > 0)
                {
                    File.Move(part, store.PathOf(id), true);
                    store.Put(key, new OpeningClip(OpeningStatus.Ready, id, outcome.Bytes, source.Id, version, DateTimeOffset.UtcNow, Calm: look.Calm, StartMs: start, Refused: refused, Owner: owner));
                    TaskLog.Write(LogName, $"{name}: made ({outcome.Bytes / 1024} KB)");
                    return true;
                }

                problem = outcome.Problem;
            }
        }

        var status = problem == null ? OpeningStatus.KeptOut : OpeningStatus.Failed;
        store.Put(key, new OpeningClip(status, null, 0, null, version, DateTimeOffset.UtcNow, problem ?? keptWhy, Refused: refused, Owner: owner));
        TaskLog.Write(LogName, problem == null ? $"{name}: no moment passed the filter ({keptWhy ?? "violence or nudity"})" : $"{name}: couldn't be made ({problem})", warning: problem != null);
        if (problem != null)
        {
            _log.LogWarning("{Task}: {Title} couldn't be made: {Problem}", LogName, name, problem);
        }

        return true;
    }

    /// <summary>The usual season and episode shorthand ("S1E2") of an episode.</summary>
    public static string EpisodeLabel(BaseItem episode) =>
        "S" + (episode.ParentIndexNumber ?? 0) + "E" + (episode.IndexNumber ?? 0); // English on purpose: the usual season and episode shorthand, the same in every language Nitrate may add

    private void Requeue(Guid title) => _work = new Queue<Guid>(new[] { title }.Concat(_work.Where(t => t != title)));

    private static SourcePicture? PictureOf(BaseItem item)
    {
        var video = item.GetMediaStreams().FirstOrDefault(s => s.Type == MediaStreamType.Video);
        return video is null ? null : new SourcePicture(video.Height, video.RealFrameRate ?? video.AverageFrameRate, video.ColorTransfer, video.DvProfile);
    }
}

/// <summary>
/// Moments' own store: the same kind of records and files as opening clips, kept apart: each title's
/// first moment (kind <c>moments</c>, folder <c>moments/</c>) and shows' later moments, kept by their
/// episode (kind <c>latermoments</c>, folder <c>moments/later/</c>). The cap and the switch are the
/// first moments' settings, for both.
/// </summary>
public sealed class MomentStore
{
    /// <summary>Initializes a new instance of the <see cref="MomentStore"/> class.</summary>
    public MomentStore(Nitrate.Companion.Storage.CompanionDb? db, string folder)
    {
        var defaults = new OpeningSettings(On: true, MaxMegabytes: DefaultMegabytes);
        Clips = new OpeningStore(db, folder, "moments", defaults);
        Later = new OpeningStore(db, Path.Combine(folder, "later"), "latermoments", defaults);
    }

    /// <summary>Shows' later moments, by episode (<see cref="OpeningClip.Owner"/>: the show).</summary>
    public OpeningStore Later { get; }

    /// <summary>What every moment takes on disk together.</summary>
    public long Bytes => Clips.Bytes + Later.Bytes;

    /// <summary>The path of moment [id] (a first or a later one), when it's kept.</summary>
    public string? FileOf(string id) => Clips.FileOf(id) ?? Later.FileOf(id);

    /// <summary>[show]'s later moments, by episode.</summary>
    public IReadOnlyList<KeyValuePair<Guid, OpeningClip>> LaterOf(Guid show) =>
        Later.All.Where(e => e.Value.Owner == show).ToList();

    /// <summary>Forgets [show]'s later moments (the title turned off).</summary>
    public void DropLater(Guid show)
    {
        foreach (var (episode, _) in LaterOf(show))
        {
            Later.Remove(episode);
        }
    }

    /// <summary>"Not this clip" for moment [id] of [title] (its first or a later one); false when it isn't one of the title's.</summary>
    public bool Refuse(Guid title, string id, DateTimeOffset now) =>
        Clips.Refuse(title, id, now)
        || (Later.Holding(id) is { } held && held.Clip.Owner == title && Later.Refuse(held.Key, id, now));

    /// <summary>The admin's Restore for [title]: what "Not this clip" took from its first and later moments is made again.</summary>
    public void Restore(Guid title)
    {
        Clips.Restore(title);
        foreach (var (episode, _) in LaterOf(title))
        {
            Later.Restore(episode);
        }
    }

    /// <summary>The default space for moments (a moment takes about 2 to 4 MB).</summary>
    public const int DefaultMegabytes = 1024;

    /// <summary>The moments, kept like opening clips.</summary>
    public OpeningStore Clips { get; }
}
