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

    /// <summary>A moment that couldn't be made is tried again after this long.</summary>
    public static readonly TimeSpan RetryAfter = TimeSpan.FromDays(7);

    /// <summary>
    /// The part of a file a moment may come from: a film's 8% to 35%, an episode's 10% to 40% (past
    /// the opening, well before the ending, so nothing is spoiled).
    /// </summary>
    public static (long StartMs, long EndMs) Window(long runtimeMs, bool film) =>
        film ? ((long)(runtimeMs * 0.08), (long)(runtimeMs * 0.35)) : ((long)(runtimeMs * 0.10), (long)(runtimeMs * 0.40));

    /// <summary>A film's moments besides its first: each from its own part of the window, so they differ.</summary>
    public const int FilmExtras = 4;

    /// <summary>How far apart a film's moments are at the closest (their starts).</summary>
    public static readonly TimeSpan Apart = TimeSpan.FromSeconds(60);

    /// <summary>
    /// The frames looked at: <see cref="Candidates"/> spread evenly through the window, or, for a film's
    /// extra moment [part] (0 to <see cref="FilmExtras"/> - 1), through that part of it.
    /// </summary>
    public static IReadOnlyList<long> Times(long runtimeMs, bool film, int? part = null)
    {
        var (start, end) = Window(runtimeMs, film);
        if (part is { } p)
        {
            var size = (end - start) / FilmExtras;
            (start, end) = (start + (p * size), start + ((p + 1) * size));
        }

        if (end - start < (long)ClipLength.TotalMilliseconds)
        {
            return Array.Empty<long>();
        }

        var step = (end - start) / Candidates;
        return Enumerable.Range(0, Candidates)
            .Select(i => start + (step / 2) + (i * step))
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
    /// A person is shown the latest moment they've reached (<see cref="TitleClipRules"/>), so these never spoil.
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

    /// <summary>Whether a moment around a frame at [at] would start too close to one already made (their starts, [others]).</summary>
    public static bool TooClose(long at, IEnumerable<long> others) =>
        others.Any(o => Math.Abs(ClipAround(at).StartMs - o) < (long)Apart.TotalMilliseconds);

    /// <summary>The key a film's extra moment [part] is kept under (stable, so it's found again).</summary>
    public static Guid ExtraKey(Guid film, int part)
    {
        var bytes = film.ToByteArray().Concat(BitConverter.GetBytes(part)).ToArray();
        return new Guid(System.Security.Cryptography.MD5.HashData(bytes));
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
/// (<see cref="ClipCheck"/>: no violence or nudity in its frames or its subtitles' cues). Then, once
/// every title's first moment is settled, a show's later moments, one from each of a few episodes
/// spread through it (<see cref="MomentRules.LaterSources{T}"/>), one at a time; a person is shown
/// only the latest one they've reached. The apps download a moment once and loop it behind the
/// title. A film gets <see cref="MomentRules.FilmExtras"/> more, each from its own part of the early
/// window and kept apart from the others, and the apps show a different one each visit. Titles are
/// made in rank order (<see cref="TitleRankRules"/>: watched and acclaimed first), and only the
/// first two tiers get later moments (a film's extra ones); past the storage cap, later moments of
/// the lowest-ranked titles give way to first ones, and a title gives up its moment only to one
/// ranked clearly above it.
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
    private readonly TitleRanking _ranking;
    private readonly ClipFraming _framing;
    private readonly Dictionary<Guid, DateTimeOffset> _makingNow = new();
    private DateOnly? _lookedOn;
    private Queue<Guid> _work = new();

    /// <summary>Initializes a new instance of the <see cref="MomentMaker"/> class.</summary>
    public MomentMaker(MomentStore store, ILibraryManager library, ILogger<MomentMaker> log, FrameLooker? looker = null, TitleSwitches? switches = null, TitleRanking? ranking = null, ClipFraming? framing = null)
    {
        _framing = framing ?? new ClipFraming();
        _switches = switches;
        _ranking = ranking ?? new TitleRanking(new Dictionary<Guid, TitleRank>());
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
            _ranking.Refresh(night.Date);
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
        else if (outcome == Outcome.Worked)
        {
            // Its later moments (a film's extra ones) wait until every title's first moment is settled.
            _work.Enqueue(title.Id);
        }
        else if (outcome == Outcome.Nothing)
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

        // Everything made before this Make now began is made again; a play stopping it carries on where it was.
        if (!_makingNow.TryGetValue(title, out var since))
        {
            since = DateTimeOffset.UtcNow;
            _makingNow[title] = since;
            TaskLog.Write(LogName, $"{item.Name}: made now, as asked");
        }

        if (_store.Get(title) is not { } first || first.At < since)
        {
            if (await LookAtAsync(item, settings, night, true, token).ConfigureAwait(false) == Outcome.Paused)
            {
                return false;
            }
        }

        {
            while (true)
            {
                var outcome = await LaterAsync(item, settings, night, token, since).ConfigureAwait(false);
                if (outcome == Outcome.Paused)
                {
                    return false;
                }

                if (outcome == Outcome.Nothing)
                {
                    break;
                }
            }
        }

        _makingNow.Remove(title);
        return true;
    }

    /// <summary>Films and shows in rank order; the library's gone ones forgotten.</summary>
    private List<Guid> Order()
    {
        var titles = _library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series }, Recursive = true, IsVirtualItem = false }).ToList();
        var present = titles.Select(t => t.Id).ToHashSet();
        _store.KeepOnly(present);
        _later.KeepOnly(_later.All
            .Where(e => e.Value.Owner is { } owner && present.Contains(owner) && _switches?.IsOff(owner) != true
                && (_library.GetItemById(e.Key) is Episode || (_library.GetItemById(owner) is Movie && Enumerable.Range(0, MomentRules.FilmExtras).Any(p => MomentRules.ExtraKey(owner, p) == e.Key))))
            .Select(e => e.Key)
            .ToHashSet());
        return TitleRankRules.InOrder(titles, t => _ranking.Of(t.Id))
            .Select(t => t.Id)
            .ToList();
    }

    // The title's first moment; [force]: made again whatever it was.
    private async Task<Outcome> LookAtAsync(BaseItem title, OpeningSettings settings, Overnight.OvernightNight night, bool force, CancellationToken token)
    {
        var sources = Sources(title);
        return await LookAtAsync(_store, title.Id, null, title, title is Movie, sources, force, () => RoomForFirst(title.Id, settings.MaxBytes), night, token).ConfigureAwait(false);
    }

    // One of the title's later moments that needs making (a show's, the first in airing order; a film's extra ones, in order), and those no longer wanted forgotten; [since]: Make now's, every one made before it made again.
    private async Task<Outcome> LaterAsync(BaseItem title, OpeningSettings settings, Overnight.OvernightNight night, CancellationToken token, DateTimeOffset? since = null)
    {
        if (_store.Get(title.Id)?.Status is null or OpeningStatus.Waiting)
        {
            return Outcome.Nothing;
        }

        // Only the first two tiers get later moments (a Make now, whatever its tier); those already made are kept until their room is wanted.
        if (since is null && !TitleRankRules.Full(_ranking.Of(title.Id).Tier))
        {
            return Outcome.Nothing;
        }

        // Each wanted later moment: its key, its source and, for a film, the part of the window it comes from.
        var wanted = new List<(Guid Key, BaseItem Source, int? Part)>();
        if (title is Movie)
        {
            if (!string.IsNullOrEmpty(title.Path) && File.Exists(title.Path) && (title.RunTimeTicks ?? 0) > 0)
            {
                wanted.AddRange(Enumerable.Range(0, MomentRules.FilmExtras).Select(p => (MomentRules.ExtraKey(title.Id, p), (BaseItem)title, (int?)p)));
            }
        }
        else
        {
            var episodes = EpisodesOf(title);
            var first = MomentRules.SourcesOf(false, title, episodes, e => e.ParentIndexNumber, e => e.IndexNumber);
            wanted.AddRange(MomentRules.LaterSources(episodes, first.ToList(), e => e.ParentIndexNumber, e => e.IndexNumber)
                .Where(e => !string.IsNullOrEmpty(e.Path) && File.Exists(e.Path) && (e.RunTimeTicks ?? 0) > 0)
                .Select(e => (e.Id, e, (int?)null)));
        }

        var keys = wanted.Select(w => w.Key).ToHashSet();
        foreach (var gone in _moments.LaterOf(title.Id).Select(l => l.Key).Where(k => !keys.Contains(k)).ToList())
        {
            _later.Forget(gone);
        }

        foreach (var (key, source, part) in wanted)
        {
            var old = _later.Get(key);
            var force = since is { } s && (old == null || old.At < s);
            var outcome = await LookAtAsync(_later, key, title.Id, title, title is Movie, new List<BaseItem> { source }, force, () => old?.Status == OpeningStatus.Ready || RoomForLater(title.Id, settings.MaxBytes), night, token, part).ConfigureAwait(false);
            if (outcome != Outcome.Nothing)
            {
                return outcome;
            }
        }

        return Outcome.Nothing;
    }

    // A first moment comes before the later ones of every title not ranked clearly above it (the lowest-ranked give way first), then other titles' first moments ranked clearly below it.
    private bool RoomForFirst(Guid title, long maxBytes)
    {
        var mine = _ranking.Of(title);
        while (_moments.Bytes >= maxBytes && LowestLater(r => !TitleRankRules.ClearlyAbove(r, mine)) is { } g)
        {
            _later.Drop(g.Key, g.Tier);
        }

        return _store.MakeRoom(title, maxBytes - _later.Bytes, mine, (k, _) => _ranking.Of(k));
    }

    // A later moment takes only the room of later moments of titles ranked clearly below its own.
    private bool RoomForLater(Guid owner, long maxBytes)
    {
        var mine = _ranking.Of(owner);
        while (_moments.Bytes >= maxBytes)
        {
            if (LowestLater(r => TitleRankRules.ClearlyAbove(mine, r)) is not { } g)
            {
                return false;
            }

            _later.Drop(g.Key, g.Tier);
        }

        return true;
    }

    // The ready later moment of the lowest-ranked title that [may] give way, and that title's tier.
    private (Guid Key, int Tier)? LowestLater(Func<TitleRank, bool> may) => _later.All
        .Where(e => e.Value.Status == OpeningStatus.Ready)
        .Select(e => (e.Key, Rank: e.Value.Owner is { } o ? _ranking.Of(o) : TitleRankRules.Unknown))
        .Where(e => may(e.Rank))
        .OrderByDescending(e => e.Rank.Tier)
        .ThenBy(e => e.Rank.Score)
        .ThenBy(e => e.Rank.Added)
        .Select(e => ((Guid, int)?)(e.Key, e.Rank.Tier))
        .FirstOrDefault();

    // [store]'s clip for [key] from [sources] (tried in order): Nothing when an administrator removed it, it's up to date, failed or was kept out within the week, or there's no room.
    private async Task<Outcome> LookAtAsync(OpeningStore store, Guid key, Guid? owner, BaseItem title, bool film, List<BaseItem> sources, bool force, Func<bool> room, Overnight.OvernightNight night, CancellationToken token, int? part = null)
    {
        var old = store.Get(key);
        if (old?.Status == OpeningStatus.Removed)
        {
            return Outcome.Nothing;
        }

        if (sources.Count == 0)
        {
            if (old?.Status != OpeningStatus.None)
            {
                store.Put(key, new OpeningClip(OpeningStatus.None, null, 0, null, string.Empty, DateTimeOffset.UtcNow, Owner: owner));
            }

            return Outcome.Nothing;
        }

        var version = Intros.IntroScanJob.VersionOf(sources[0]);
        if (!force && old?.Status == OpeningStatus.Ready && old.Version == version && old.Id is { } id && File.Exists(store.PathOf(id)))
        {
            // Made before clips were framed: where its people are is found now.
            await _framing.FrameKeptAsync(store, key, token).ConfigureAwait(false);
            return Outcome.Nothing;
        }

        if (!force && old?.Status is OpeningStatus.Failed or OpeningStatus.KeptOut && old.Version == version && DateTimeOffset.UtcNow - old.At < MomentRules.RetryAfter)
        {
            return Outcome.Nothing;
        }

        // Given up for room lately: not made again until its turn comes back (or its title moves up).
        if (!force && TitleRankRules.StillDropped(old?.Dropped, old?.DroppedTier, _ranking.Of(owner ?? key).Tier, DateTimeOffset.UtcNow))
        {
            return Outcome.Nothing;
        }

        if (!room())
        {
            return Outcome.Nothing;
        }

        return await MakeAsync(store, key, owner, title, film, sources, night, token, part).ConfigureAwait(false) ? Outcome.Worked : Outcome.Paused;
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

    private async Task<bool> MakeAsync(OpeningStore store, Guid key, Guid? owner, BaseItem title, bool film, List<BaseItem> sources, Overnight.OvernightNight night, CancellationToken token, int? part = null)
    {
        // A film's moments keep apart from each other, so each visit shows something different.
        var others = film && part != null
            ? _moments.LaterOf(title.Id).Where(l => l.Key != key).Select(l => l.Value).Append(_store.Get(title.Id))
                .Where(c => c is { Status: OpeningStatus.Ready }).Select(c => c!.StartMs).ToList()
            : new List<long>();
        string? problem = null;
        string? keptWhy = null;
        var version = Intros.IntroScanJob.VersionOf(sources[0]);
        var name = owner == null ? title.Name : film ? title.Name + " " + (part + 2) : title.Name + " " + TitleClipChoice.EpisodeLabel(sources[0]); // English on purpose: the log's own words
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
            foreach (var at in MomentRules.Times(runtime, film, part).Where(t => !MomentRules.TooClose(t, others)))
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
                var partFile = Path.Combine(store.Folder, id + ".part");
                var clip = new OpeningSource(source.Id, source.Path, start, end, version);
                var outcome = await night.FfmpegAsync(OpeningRules.Arguments(clip, picture, partFile), partFile, "a moment", token).ConfigureAwait(false);
                if (outcome.Paused)
                {
                    return false;
                }

                if (outcome.Bytes > 0)
                {
                    File.Move(partFile, store.PathOf(id), true);
                    var made = new OpeningClip(OpeningStatus.Ready, id, outcome.Bytes, source.Id, version, DateTimeOffset.UtcNow, Calm: look.Calm, StartMs: start, Owner: owner);
                    store.Put(key, await _framing.FramedAsync(made, store.PathOf(id), token).ConfigureAwait(false));
                    TaskLog.Write(LogName, $"{name}: made ({outcome.Bytes / 1024} KB)");
                    return true;
                }

                problem = outcome.Problem;
            }
        }

        var status = problem == null ? OpeningStatus.KeptOut : OpeningStatus.Failed;
        store.Put(key, new OpeningClip(status, null, 0, null, version, DateTimeOffset.UtcNow, problem ?? keptWhy, Owner: owner));
        TaskLog.Write(LogName, problem == null ? $"{name}: no moment passed the filter ({keptWhy ?? "violence or nudity"})" : $"{name}: couldn't be made ({problem})", warning: problem != null);
        if (problem != null)
        {
            _log.LogWarning("{Task}: {Title} couldn't be made: {Problem}", LogName, name, problem);
        }

        return true;
    }

    private void Requeue(Guid title) => _work = new Queue<Guid>(new[] { title }.Concat(_work.Where(t => t != title)));

    private static SourcePicture? PictureOf(BaseItem item)
    {
        var video = item.GetMediaStreams().FirstOrDefault(s => s.Type == MediaStreamType.Video);
        return video is null ? null : new SourcePicture(video.Height, video.RealFrameRate ?? video.AverageFrameRate, video.ColorTransfer, video.DvProfile);
    }
}

/// <summary>
/// Moments' own store: the same kind of records and files as opening clips, kept apart: each title's
/// first moment (kind <c>moments</c>, folder <c>moments/</c>) and its later ones (kind
/// <c>latermoments</c>, folder <c>moments/later/</c>): a show's kept by their episode, a film's extra
/// ones by <see cref="MomentRules.ExtraKey"/>. The cap and the switch are the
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

    /// <summary>Later moments: a show's by episode, a film's extra ones by <see cref="MomentRules.ExtraKey"/> (<see cref="OpeningClip.Owner"/>: the title).</summary>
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
            Later.Forget(episode);
        }
    }

    /// <summary>An administrator removes moment [id] of [title] (its first or a later one); false when it isn't one of the title's.</summary>
    public bool RemoveClip(Guid title, string id, DateTimeOffset now) =>
        Clips.RemoveClip(title, id, now)
        || (Later.Holding(id) is { } held && held.Clip.Owner == title && Later.RemoveClip(held.Key, id, now));

    /// <summary>The admin's Restore for [title]: its removed first and later moments are made again.</summary>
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
