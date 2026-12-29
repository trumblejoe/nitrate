using System.Globalization;
using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaSegments;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Credits;
using Nitrate.Companion.Intros;
using Nitrate.Companion.Skips;

namespace Nitrate.Companion.Api;

/// <summary>One library's skip marks.</summary>
/// <param name="Id">The library.</param>
/// <param name="Name">Its name.</param>
/// <param name="Films">Films in it.</param>
/// <param name="Shows">Shows in it.</param>
/// <param name="Episodes">Episodes in it (with a file).</param>
/// <param name="Intros">Its episodes' intros (null without episodes).</param>
/// <param name="Recaps">Recaps found.</param>
/// <param name="Credits">Its films' and episodes' final credits.</param>
/// <param name="Off">The Companion is switched off among the library's media segment providers: what it finds is never handed to the apps.</param>
/// <param name="WithScenes">Films and episodes with a scene during or after their credits.</param>
public record SkipLibrary(Guid Id, string Name, int Films, int Shows, int Episodes, SkipCounts? Intros, int Recaps, SkipCounts Credits, bool Off, int WithScenes = 0);

/// <summary>A library the skip marks pages list before anything in it is counted.</summary>
/// <param name="Id">The library.</param>
/// <param name="Name">Its name.</param>
/// <param name="Off">The Companion is switched off among the library's media segment providers.</param>
public record SkipLibraryName(Guid Id, string Name, bool Off);

/// <summary>A show or film by name only, before anything in it is counted.</summary>
/// <param name="Id">The show or film.</param>
/// <param name="Name">Its name.</param>
/// <param name="Year">Its year.</param>
/// <param name="Show">A show (else a film).</param>
public record SkipTitleName(Guid Id, string Name, int? Year, bool Show);

/// <summary>
/// What a show or film has had found, without counting: at least one intro, recap, final credits or
/// scene in the credits (marks reported wrong don't count).
/// </summary>
/// <param name="Id">The show or film.</param>
/// <param name="Intro">An intro found.</param>
/// <param name="Recap">A recap found.</param>
/// <param name="Credits">Final credits found.</param>
/// <param name="Scenes">A scene in the credits found.</param>
public record SkipFinds(Guid Id, bool Intro, bool Recap, bool Credits, bool Scenes)
{
    /// <summary>Whether anything was found.</summary>
    public bool Any => Intro || Recap || Credits || Scenes;

    /// <summary>What [id]'s episodes (or the film itself) have had found, from their kept results.</summary>
    public static SkipFinds Of(Guid id, IEnumerable<IntroResult?> intros, IEnumerable<CreditResult?> credits)
    {
        var found = intros.Where(r => r != null).Select(r => r!.Effective()).ToList();
        var read = credits.Where(r => r != null).Select(r => r!.Effective()).ToList();
        return new SkipFinds(
            id,
            found.Any(r => r.Intro != null),
            found.Any(r => r.Recap != null),
            read.Any(r => r.OutroStartMs != null),
            read.Any(r => r.Skips.Count > 0));
    }
}

/// <summary>Every library's skip marks.</summary>
/// <param name="Libraries">Each library with films or episodes.</param>
/// <param name="CreditEpisodesWaiting">Episodes whose credits aren't read yet (a night reads them for <paramref name="CreditHoursPerNight"/>, newest first).</param>
/// <param name="CreditHoursPerNight">How long a night spends on episodes' credits.</param>
public record SkipOverview(IReadOnlyList<SkipLibrary> Libraries, int CreditEpisodesWaiting, double CreditHoursPerNight);

/// <summary>A show or film in the list of titles.</summary>
/// <param name="Id">The show or film.</param>
/// <param name="Name">Its name.</param>
/// <param name="Year">Its year.</param>
/// <param name="Show">A show (else a film).</param>
/// <param name="Episodes">Its episodes with a file (1 for a film).</param>
/// <param name="Intros">Its episodes' intros (null for a film).</param>
/// <param name="Recaps">Recaps found.</param>
/// <param name="Credits">Final credits.</param>
/// <param name="WithScenes">Its episodes (or the film) with a scene during or after the credits.</param>
public record SkipTitle(Guid Id, string Name, int? Year, bool Show, int Episodes, SkipCounts? Intros, int Recaps, SkipCounts Credits, int WithScenes = 0);

/// <summary>A segment Jellyfin holds for a title now, from any provider (what the apps are given).</summary>
/// <param name="Kind">Intro, Outro, Recap, Preview or Commercial.</param>
/// <param name="StartMs">Where it starts.</param>
/// <param name="EndMs">Where it ends.</param>
public record SkipSegment(string Kind, long StartMs, long EndMs);

/// <summary>One episode's (or a film's) skip marks.</summary>
/// <param name="Id">The episode or film.</param>
/// <param name="Season">Its season number.</param>
/// <param name="Number">Its episode number.</param>
/// <param name="Name">Its name.</param>
/// <param name="RuntimeMs">How long it runs.</param>
/// <param name="Intro">Its intro (null for a film).</param>
/// <param name="Recap">Its recap (null for a film).</param>
/// <param name="Credits">Its final credits.</param>
/// <param name="Scenes">Scenes found during or after the credits, in order.</param>
/// <param name="Held">The segments Jellyfin holds for it now (any provider), as the apps get them.</param>
/// <param name="Path">Its file.</param>
public record SkipEpisode(Guid Id, int? Season, int? Number, string Name, long RuntimeMs, SkipMark? Intro, SkipMark? Recap, SkipMark Credits, IReadOnlyList<SkipScene> Scenes, IReadOnlyList<SkipSegment> Held, string? Path);

/// <summary>A scene during or after a title's credits.</summary>
/// <param name="CreditsStartMs">Where the stretch of credits before it starts.</param>
/// <param name="SceneStartMs">Where the scene starts.</param>
/// <param name="AfterCredits">After the credits (the last one), rather than during them.</param>
/// <param name="Spoken">The subtitles have someone speaking in it.</param>
public record SkipScene(long CreditsStartMs, long SceneStartMs, bool AfterCredits, bool Spoken);

/// <summary>One season of a show (as compared: with the specials that aired in it).</summary>
/// <param name="Number">Its number (null: specials not placed in a season).</param>
/// <param name="Name">"Season 1", "Specials".</param>
/// <param name="Intros">Its intros.</param>
/// <param name="Recaps">Recaps found.</param>
/// <param name="Credits">Its final credits.</param>
/// <param name="Episodes">Its episodes.</param>
/// <param name="WithScenes">Its episodes with a scene during or after the credits.</param>
public record SkipSeason(int? Number, string Name, SkipCounts Intros, int Recaps, SkipCounts Credits, IReadOnlyList<SkipEpisode> Episodes, int WithScenes = 0);

/// <summary>A show's or film's skip marks, episode by episode.</summary>
/// <param name="Id">The show or film.</param>
/// <param name="Name">Its name.</param>
/// <param name="Year">Its year.</param>
/// <param name="Show">A show (else a film).</param>
/// <param name="Checking">Being checked now at an admin's asking.</param>
/// <param name="Off">The Companion is switched off among its library's media segment providers.</param>
/// <param name="Seasons">A show's seasons.</param>
/// <param name="Film">A film's marks.</param>
public record SkipDetail(Guid Id, string Name, int? Year, bool Show, bool Checking, bool Off, IReadOnlyList<SkipSeason> Seasons, SkipEpisode? Film);

/// <summary>Why an episode has no intro: the closest its opening came to an episode beside it.</summary>
/// <param name="EpisodeId">The episode.</param>
/// <param name="AtMs">Where the longest stretch of shared sound starts in it.</param>
/// <param name="SharedMs">How long it is (an intro needs <see cref="IntroFinder.MinMs"/>, or <see cref="IntroFinder.ShortMinMs"/> across the season).</param>
/// <param name="Why">In a few words.</param>
public record SkipHint(Guid EpisodeId, long? AtMs, long? SharedMs, Said Why);

/// <summary>
/// Skip marks overview (admins): how many episodes have an intro, recap and final credits found,
/// by library, show, season and episode, why the others have none, what Jellyfin holds for each
/// (what the apps are given), and Check now for one show or film.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/Skips")]
[Produces(MediaTypeNames.Application.Json)]
public class SkipsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    /// <summary>The segment provider's name in Jellyfin; the second is an older plugin's, which this logic may run in.</summary>
    private static readonly string[] ProviderNames = ["Raven Companion", "Nitrate Companion"];
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly IntroStore _intros;
    private readonly IntroScanJob _introJob;
    private readonly CreditStore _credits;
    private readonly CreditScanJob _creditJob;
    private readonly IMediaSegmentManager _segments;

    /// <summary>Initializes a new instance of the <see cref="SkipsController"/> class.</summary>
    public SkipsController(ILibraryManager library, IUserManager users, IntroStore intros, IntroScanJob introJob, CreditStore credits, CreditScanJob creditJob, IMediaSegmentManager segments)
    {
        _library = library;
        _users = users;
        _intros = intros;
        _introJob = introJob;
        _credits = credits;
        _creditJob = creditJob;
        _segments = segments;
    }

    /// <summary>How long a library's counts are kept before they're counted again (Check now counts again sooner).</summary>
    public static readonly TimeSpan CountsKeptFor = TimeSpan.FromMinutes(10);

    /// <summary>Each library's counts as last counted: counting a large library walks every episode.</summary>
    private static readonly System.Collections.Concurrent.ConcurrentDictionary<Guid, (DateTimeOffset At, SkipLibrary? Library, int Waiting)> Counted = new();

    /// <summary>Each show's or film's finds as last looked at.</summary>
    private static readonly System.Collections.Concurrent.ConcurrentDictionary<Guid, (DateTimeOffset At, SkipFinds Finds)> FindsKept = new();

    /// <summary>
    /// The libraries the overview counts, at once: names and whether the Companion is switched off
    /// among each one's media segment providers, nothing counted (the apps then ask for one library's
    /// counts at a time).
    /// </summary>
    [HttpGet("Libraries")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<IReadOnlyList<SkipLibraryName>> Libraries()
    {
        if (Refused() is { } refused)
        {
            return refused;
        }

        var names = new List<SkipLibraryName>();
        foreach (var folder in _library.GetVirtualFolders())
        {
            if (!Guid.TryParse(folder.ItemId, out var id) || _library.GetItemById(id) is not { } library || !HasVideo(folder.CollectionType))
            {
                continue;
            }

            names.Add(new SkipLibraryName(id, folder.Name ?? library.Name, Off(library)));
        }

        return Ok(names);
    }

    /// <summary>Whether a library of this type can hold films or episodes (music, books and collections can't).</summary>
    private static bool HasVideo(MediaBrowser.Model.Entities.CollectionTypeOptions? type) =>
        type is not (MediaBrowser.Model.Entities.CollectionTypeOptions.music or MediaBrowser.Model.Entities.CollectionTypeOptions.books or MediaBrowser.Model.Entities.CollectionTypeOptions.boxsets);

    /// <summary>Every library's counts, or only [libraryId]'s; each kept for <see cref="CountsKeptFor"/>.</summary>
    [HttpGet("Overview")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<SkipOverview> Overview([FromQuery] Guid? libraryId)
    {
        if (Refused() is { } refused)
        {
            return refused;
        }

        var libraries = new List<SkipLibrary>();
        var waiting = 0;
        foreach (var folder in _library.GetVirtualFolders())
        {
            if (!Guid.TryParse(folder.ItemId, out var id) || (libraryId is { } only && only != Guid.Empty && only != id) || _library.GetItemById(id) is not { } library)
            {
                continue;
            }

            var now = DateTimeOffset.UtcNow;
            if (Counted.TryGetValue(id, out var kept) && now - kept.At < CountsKeptFor)
            {
                waiting += kept.Waiting;
                if (kept.Library is { } k)
                {
                    // Whether the Companion is switched off is read fresh: it's a setting, not a count.
                    libraries.Add(k with { Name = folder.Name ?? library.Name, Off = Off(library) });
                }

                continue;
            }

            var films = Titles(id, BaseItemKind.Movie);
            var episodes = Titles(id, BaseItemKind.Episode).OfType<Episode>().ToList();
            if (films.Count == 0 && episodes.Count == 0)
            {
                Counted[id] = (now, null, 0);
                continue;
            }

            var rows = EpisodeRows(episodes).ToList();
            var filmRows = films.Select(FilmRow).ToList();
            var libraryWaiting = rows.Count(r => r.Credits.State == SkipMark.NotYet);
            waiting += libraryWaiting;
            var counted = new SkipLibrary(
                id,
                folder.Name ?? library.Name,
                films.Count,
                episodes.Select(e => e.SeriesId).Distinct().Count(),
                episodes.Count,
                rows.Count > 0 ? SkipCounts.Of(rows.Select(r => r.Intro!)) : null,
                rows.Count(r => r.Recap?.State == SkipMark.Found),
                SkipCounts.Of(rows.Concat(filmRows).Select(r => r.Credits)),
                Off(library),
                rows.Concat(filmRows).Count(r => r.Scenes.Count > 0));
            Counted[id] = (now, counted, libraryWaiting);
            libraries.Add(counted);
        }

        return Ok(new SkipOverview(libraries, waiting, CreditScanJob.EpisodeBudget.TotalHours));
    }

    /// <summary>
    /// One library's shows and films by name, nothing counted: only the shows and films themselves are
    /// read from Jellyfin's database, never their episodes, so a large library answers at once. [q]
    /// filters by name. At most [limit].
    /// </summary>
    [HttpGet("Names")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<IReadOnlyList<SkipTitleName>> Names([FromQuery] Guid libraryId, [FromQuery] string? q, [FromQuery] int limit = 2000)
    {
        if (Refused() is { } refused)
        {
            return refused;
        }

        var found = _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Series, BaseItemKind.Movie },
            Recursive = true,
            IsVirtualItem = false,
            AncestorIds = new[] { libraryId },
            NameContains = string.IsNullOrWhiteSpace(q) ? null : q.Trim(),
        });
        return Ok(found
            .Where(i => i is Series || !string.IsNullOrEmpty(i.Path))
            .Select(i => new SkipTitleName(i.Id, i.Name, i.ProductionYear, i is Series))
            .OrderBy(t => t.Name, StringComparer.OrdinalIgnoreCase).ThenBy(t => t.Year)
            .Take(Math.Clamp(limit, 1, 5000))
            .ToList());
    }

    /// <summary>
    /// What each of a library's shows and films has had found (only those with something), without
    /// counting: each show's episodes are asked of Jellyfin as ids only, and their results are already
    /// in memory. Each title's finds are kept for <see cref="CountsKeptFor"/>.
    /// </summary>
    [HttpGet("Finds")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<IReadOnlyList<SkipFinds>> Finds([FromQuery] Guid libraryId)
    {
        if (Refused() is { } refused)
        {
            return refused;
        }

        var now = DateTimeOffset.UtcNow;
        var finds = new List<SkipFinds>();
        foreach (var title in _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Series, BaseItemKind.Movie },
            Recursive = true,
            IsVirtualItem = false,
            AncestorIds = new[] { libraryId },
        }))
        {
            if (!FindsKept.TryGetValue(title.Id, out var kept) || now - kept.At >= CountsKeptFor)
            {
                IReadOnlyList<Guid> ids = title is Series
                    ? _library.GetItemIds(new InternalItemsQuery
                    {
                        IncludeItemTypes = new[] { BaseItemKind.Episode },
                        Recursive = true,
                        IsVirtualItem = false,
                        AncestorIds = new[] { title.Id },
                    })
                    : new[] { title.Id };
                kept = (now, SkipFinds.Of(title.Id, ids.Select(_intros.Get), ids.Select(_credits.Get)));
                FindsKept[title.Id] = kept;
            }

            if (kept.Finds.Any)
            {
                finds.Add(kept.Finds);
            }
        }

        return Ok(finds);
    }

    /// <summary>
    /// Shows and films, in one library or all: [q] filters by name; [gaps] puts the ones with the
    /// most episodes without an intro (or films without credits) first, else by name. At most [limit].
    /// </summary>
    [HttpGet("Titles")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<IReadOnlyList<SkipTitle>> Titles([FromQuery] Guid? libraryId, [FromQuery] string? q, [FromQuery] bool gaps = false, [FromQuery] int limit = 500)
    {
        if (Refused() is { } refused)
        {
            return refused;
        }

        var ancestor = libraryId is { } l && l != Guid.Empty ? l : (Guid?)null;
        var titles = new List<SkipTitle>();
        foreach (var show in Titles(ancestor, BaseItemKind.Episode).OfType<Episode>().GroupBy(e => e.SeriesId))
        {
            var first = show.First();
            var name = first.SeriesName ?? first.Name;
            if (!Matches(name, q))
            {
                continue;
            }

            var rows = EpisodeRows(show.ToList()).ToList();
            titles.Add(new SkipTitle(
                show.Key,
                name,
                _library.GetItemById(show.Key)?.ProductionYear,
                true,
                rows.Count,
                SkipCounts.Of(rows.Select(r => r.Intro!)),
                rows.Count(r => r.Recap?.State == SkipMark.Found),
                SkipCounts.Of(rows.Select(r => r.Credits)),
                rows.Count(r => r.Scenes.Count > 0)));
        }

        foreach (var film in Titles(ancestor, BaseItemKind.Movie).Where(f => Matches(f.Name, q)))
        {
            var row = FilmRow(film);
            titles.Add(new SkipTitle(film.Id, film.Name, film.ProductionYear, false, 1, null, 0, SkipCounts.Of(new[] { row.Credits }), row.Scenes.Count > 0 ? 1 : 0));
        }

        IEnumerable<SkipTitle> ordered = gaps
            ? titles.OrderByDescending(t => (t.Intros is { } i ? t.Episodes - i.Found : 0) + (t.Credits.Found == 0 ? 1 : 0)).ThenBy(t => t.Name, StringComparer.OrdinalIgnoreCase)
            : titles.OrderBy(t => t.Name, StringComparer.OrdinalIgnoreCase).ThenBy(t => t.Year);
        return Ok(ordered.Take(Math.Clamp(limit, 1, 5000)).ToList());
    }

    /// <summary>A show (also for one of its seasons or episodes) or a film, episode by episode, with what Jellyfin holds for each.</summary>
    [HttpGet("{itemId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult<SkipDetail>> Detail([FromRoute] Guid itemId)
    {
        if (Refused() is { } refused)
        {
            return refused;
        }

        var item = _library.GetItemById(itemId);
        if (item is Movie film)
        {
            var row = FilmRow(film) with { Held = await HeldAsync(film).ConfigureAwait(false) };
            return Ok(new SkipDetail(film.Id, film.Name, film.ProductionYear, false, CreditScanJob.IsReading(film.Id), Off(film), Array.Empty<SkipSeason>(), row));
        }

        if (SeriesOf(item) is not { } series)
        {
            return NotFound();
        }

        var episodes = Titles(series.Id, BaseItemKind.Episode).OfType<Episode>().ToList();
        var (_, groups) = Nitrate.Companion.Partners.EpisodeOrder.ForScanning(episodes, Nitrate.Companion.Partners.EpisodeOrder.Of);
        var seasons = new List<SkipSeason>();
        foreach (var group in groups)
        {
            var rows = new List<SkipEpisode>();
            foreach (var e in group)
            {
                rows.Add(EpisodeRow(e, group.Count) with { Held = await HeldAsync(e).ConfigureAwait(false) });
            }

            var number = SeasonNumber(group);
            seasons.Add(new SkipSeason(
                number,
                number is null ? "Specials" : number == 0 ? "Specials" : "Season " + number.Value.ToString(CultureInfo.InvariantCulture),
                SkipCounts.Of(rows.Select(r => r.Intro!)),
                rows.Count(r => r.Recap?.State == SkipMark.Found),
                SkipCounts.Of(rows.Select(r => r.Credits)),
                rows,
                rows.Count(r => r.Scenes.Count > 0)));
        }

        var checking = IntroScanJob.IsChecking(series.Id) || CreditScanJob.IsCheckingShow(series.Id);
        return Ok(new SkipDetail(series.Id, series.Name, series.ProductionYear, true, checking, Off(series), seasons, null));
    }

    /// <summary>
    /// For one season of a show (by number; none: the specials not placed in a season), why each
    /// episode without an intro has none: the longest stretch of sound its opening shares with an
    /// episode beside it, from the fingerprints kept (a few seconds of work for a season).
    /// </summary>
    [HttpGet("{seriesId}/Closest")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<IReadOnlyList<SkipHint>> Closest([FromRoute] Guid seriesId, [FromQuery] int? season)
    {
        if (Refused() is { } refused)
        {
            return refused;
        }

        if (SeriesOf(_library.GetItemById(seriesId)) is not { } series)
        {
            return NotFound();
        }

        var episodes = Titles(series.Id, BaseItemKind.Episode).OfType<Episode>().ToList();
        var (_, groups) = Nitrate.Companion.Partners.EpisodeOrder.ForScanning(episodes, Nitrate.Companion.Partners.EpisodeOrder.Of);
        var group = groups.FirstOrDefault(g => SeasonNumber(g) == season);
        if (group == null)
        {
            return NotFound();
        }

        var prints = group.Select(e => _intros.Print(e.Id, IntroScanJob.VersionOf(e))).ToList();
        var logos = _introJob.Logos.Prints;
        var hints = new List<SkipHint>();
        for (var i = 0; i < group.Count; i++)
        {
            var e = group[i];
            if (_intros.Get(e.Id) is { Intro: not null } r && r.Version == IntroScanJob.VersionOf(e))
            {
                continue;
            }

            var runtimeMs = (e.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;
            var searchedMs = IntroFinder.SearchMs(runtimeMs > 0 ? runtimeMs : 30 * 60_000);
            var searched = SkipMarks.Minutes(searchedMs);
            if (prints[i] is not { } print)
            {
                hints.Add(new SkipHint(e.Id, null, null, Said.It("skip_hint_not_read", "Not read yet")));
                continue;
            }

            var neighbours = new[] { i - 1, i + 1 }.Where(j => j >= 0 && j < group.Count && prints[j] != null).Select(j => prints[j]!).ToList();
            if (neighbours.Count == 0)
            {
                hints.Add(new SkipHint(e.Id, null, null, Said.It("skip_hint_no_neighbour", "No neighbouring episode has been read yet")));
                continue;
            }

            var best = IntroFinder.Closest(print, neighbours);
            if (best is { } l && l.LengthMs <= IntroFinder.MaxMs)
            {
                var from = (int)(l.StartMs / AudioPrint.FrameMs);
                var stretch = print[from..Math.Min(print.Length, from + (int)(l.LengthMs / AudioPrint.FrameMs))];
                if (IntroFinder.Parts(stretch, logos) is { LogoFrames: > 0, OwnMs: < 2_000 })
                {
                    hints.Add(new SkipHint(e.Id, l.StartMs, l.LengthMs, Said.It("skip_hint_logo", "Shares only a service's or studio's logo, " + Seconds(l.LengthMs) + " at " + Clock(l.StartMs), SecondsNumber(l.LengthMs), Clock(l.StartMs))));
                    continue;
                }
            }

            hints.Add(best is { } b
                ? new SkipHint(e.Id, b.StartMs, b.LengthMs, b.LengthMs > IntroFinder.MaxMs
                    ? Said.It("skip_hint_too_long", "Shares " + Seconds(b.LengthMs) + " at " + Clock(b.StartMs) + ", longer than an intro (2.5 min at most): a two-part episode or a recap?", SecondsNumber(b.LengthMs), Clock(b.StartMs))
                    : Said.It("skip_hint_closest", "Closest: " + Seconds(b.LengthMs) + " shared at " + Clock(b.StartMs) + " (an intro needs at least 15 s, or 8 s when most of the season shares it after the start of the episode; logos and silence do not count)", SecondsNumber(b.LengthMs), Clock(b.StartMs)))
                : new SkipHint(e.Id, null, null, Said.It("skip_hint_nothing_shared", "Shares no audio with the neighbouring episodes in the first " + searched + ": the intro may start later, or change in each episode", SkipMarks.MinutesNumber(searchedMs))));
        }

        return Ok(hints);
    }

    /// <summary>Checks one show (also for one of its seasons or episodes) or film again now, in the background: 202.</summary>
    [HttpPost("{itemId}/Check")]
    [ProducesResponseType(StatusCodes.Status202Accepted)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Check([FromRoute] Guid itemId)
    {
        if (Refused() is { } refused)
        {
            return refused;
        }

        var item = _library.GetItemById(itemId);
        if (item is Movie film)
        {
            _creditJob.ReadSoon(film);
            Counted.Clear();
        FindsKept.Clear();
            return Accepted();
        }

        if (SeriesOf(item) is not { } series)
        {
            return NotFound();
        }

        _introJob.CheckShowSoon(series.Id);
        _creditJob.CheckShowSoon(series.Id);
        Counted.Clear();
        FindsKept.Clear();
        return Accepted();
    }

    private ActionResult? Refused()
    {
        var claim = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        if (!Guid.TryParse(claim, out var id) || _users.GetUserById(id) is not { } user)
        {
            return Unauthorized();
        }

        return user.HasPermission(PermissionKind.IsAdministrator) ? null : StatusCode(StatusCodes.Status403Forbidden);
    }

    private List<BaseItem> Titles(Guid? ancestor, BaseItemKind kind) => _library.GetItemList(new InternalItemsQuery
    {
        IncludeItemTypes = new[] { kind },
        Recursive = true,
        IsVirtualItem = false,
        AncestorIds = ancestor is { } a ? new[] { a } : Array.Empty<Guid>(),
    }).Where(i => !string.IsNullOrEmpty(i.Path)).ToList();

    private static bool Matches(string? name, string? q) =>
        string.IsNullOrWhiteSpace(q) || (name?.Contains(q.Trim(), StringComparison.OrdinalIgnoreCase) ?? false);

    private Series? SeriesOf(BaseItem? item) => item switch
    {
        Series s => s,
        Season s => s.Series ?? _library.GetItemById(s.SeriesId) as Series,
        Episode e => e.Series ?? _library.GetItemById(e.SeriesId) as Series,
        _ => null,
    };

    private static int? SeasonNumber(IReadOnlyList<Episode> group) =>
        group.Select(e => e.ParentIndexNumber).Where(n => n is > 0).GroupBy(n => n).OrderByDescending(g => g.Count()).Select(g => g.Key).FirstOrDefault()
        ?? group.Select(e => e.ParentIndexNumber).FirstOrDefault(n => n != null);

    private IEnumerable<SkipEpisode> EpisodeRows(List<Episode> episodes)
    {
        foreach (var show in episodes.GroupBy(e => e.SeriesId))
        {
            var (_, groups) = Nitrate.Companion.Partners.EpisodeOrder.ForScanning(show.ToList(), Nitrate.Companion.Partners.EpisodeOrder.Of);
            foreach (var group in groups)
            {
                foreach (var e in group)
                {
                    yield return EpisodeRow(e, group.Count);
                }
            }
        }
    }

    private SkipEpisode EpisodeRow(Episode e, int compared)
    {
        var runtimeMs = (e.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;
        var introVersion = IntroScanJob.VersionOf(e);
        var intro = _intros.Get(e.Id);
        var introFailure = _introJob.FailureOf(e.Id);
        var credits = _credits.Get(e.Id);
        var creditVersion = CreditScanJob.VersionOf(e);
        return new SkipEpisode(
            e.Id,
            e.ParentIndexNumber,
            e.IndexNumber,
            e.Name,
            runtimeMs,
            SkipMarks.Intro(intro, introVersion, introFailure, compared, runtimeMs),
            SkipMarks.Recap(intro, introVersion, introFailure),
            SkipMarks.Credits(credits, creditVersion, _creditJob.FailureOf(e.Id), runtimeMs, episode: true),
            Scenes(credits, creditVersion),
            Array.Empty<SkipSegment>(),
            e.Path);
    }

    private SkipEpisode FilmRow(BaseItem film)
    {
        var runtimeMs = (film.RunTimeTicks ?? 0) / TimeSpan.TicksPerMillisecond;
        var credits = _credits.Get(film.Id);
        var version = CreditScanJob.VersionOf(film);
        return new SkipEpisode(
            film.Id,
            null,
            null,
            film.Name,
            runtimeMs,
            null,
            null,
            SkipMarks.Credits(credits, version, _creditJob.FailureOf(film.Id), runtimeMs, episode: false),
            Scenes(credits, version),
            Array.Empty<SkipSegment>(),
            film.Path);
    }

    /// <summary>The scenes in [credits] found for this [version] of the file, in order.</summary>
    private static IReadOnlyList<SkipScene> Scenes(CreditResult? credits, string version) =>
        credits?.Version == version
            ? credits.Skips.OrderBy(k => k.SceneStartMs).Select(k => new SkipScene(k.CreditsStartMs, k.SceneStartMs, k.AfterCredits, k.Spoken)).ToList()
            : Array.Empty<SkipScene>();

    private async Task<IReadOnlyList<SkipSegment>> HeldAsync(BaseItem item)
    {
        try
        {
            var held = await _segments.GetSegmentsAsync(item, null, _library.GetLibraryOptions(item), true).ConfigureAwait(false);
            return held.Select(s => new SkipSegment(s.Type.ToString(), s.StartTicks / TimeSpan.TicksPerMillisecond, s.EndTicks / TimeSpan.TicksPerMillisecond)).OrderBy(s => s.StartMs).ToList();
        }
        catch (Exception)
        {
            return Array.Empty<SkipSegment>();
        }
    }

    /// <summary>Whether the Companion is switched off among [item]'s library's media segment providers.</summary>
    private bool Off(BaseItem item)
    {
        try
        {
            var disabled = _library.GetLibraryOptions(item)?.DisabledMediaSegmentProviders ?? Array.Empty<string>();
            if (disabled.Length == 0)
            {
                return false;
            }

            var ids = _segments.GetSupportedProviders(item).Where(p => ProviderNames.Contains(p.Name)).Select(p => p.Id).Concat(ProviderNames);
            return ids.Any(id => disabled.Contains(id, StringComparer.OrdinalIgnoreCase));
        }
        catch (Exception)
        {
            return false;
        }
    }

    private static string Seconds(long ms) => SecondsNumber(ms) + " s";

    private static string SecondsNumber(long ms) => (ms / 1000.0).ToString("0", CultureInfo.InvariantCulture);

    private static string Clock(long ms) => TimeSpan.FromMilliseconds(ms).ToString(ms >= 3_600_000 ? @"h\:mm\:ss" : @"m\:ss", CultureInfo.InvariantCulture);
}
