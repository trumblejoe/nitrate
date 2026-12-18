using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Clips;
using Nitrate.Companion.Cutouts;
using Nitrate.Companion.Moments;
using Nitrate.Companion.Openings;
using Nitrate.Companion.Overnight;

namespace Nitrate.Companion.Api;

/// <summary>One title's line in the overview of what's made overnight.</summary>
/// <param name="ItemId">The show or film.</param>
/// <param name="Name">Its name.</param>
/// <param name="Kind">"series" or "movie".</param>
/// <param name="Off">Turned off for this title by an admin: nothing is made or shown for it.</param>
/// <param name="Making">Waiting for, or being made by, an admin's Make now.</param>
/// <param name="Opening">Its opening's status (an <see cref="OpeningStatus"/>, or "off"); null for a film.</param>
/// <param name="Moment">Its first moment's status.</param>
/// <param name="Moments">How many of its moments are ready (its first and a show's later ones).</param>
/// <param name="Cutouts">How many cutouts it has.</param>
/// <param name="Tier">Its place in the order clips are made in (<see cref="TitleTiers.CodeOf"/>: "watching", "acclaimed", "recent", "rest", "finished"), for administrators only (it tells of others' watching).</param>
public record TitleClipLineOut(Guid ItemId, string Name, string Kind, bool Off, bool Making, string? Opening, string Moment, int Moments, int Cutouts, string? Tier = null);

/// <summary>Everything made overnight for the titles the caller can see, and how the server makes it.</summary>
/// <param name="Cutouts">Whether the admin has cutouts made.</param>
/// <param name="Openings">Whether the admin has opening clips made.</param>
/// <param name="Moments">Whether the admin has moments made.</param>
/// <param name="StartHour">The hour work starts from (server time).</param>
/// <param name="EndHour">The hour it stops by.</param>
/// <param name="Admin">Whether the caller may use the actions (Make now, the switch, Remove, Restore).</param>
/// <param name="Titles">Each show and film, by name.</param>
public record TitleClipsOut(bool Cutouts, bool Openings, bool Moments, int StartHour, int EndHour, bool Admin, IReadOnlyList<TitleClipLineOut> Titles);

/// <summary>What plays behind a title for the caller.</summary>
/// <param name="Status">"ready", "waiting" (nothing ready for them yet) or "off" (turned off for the title, or everywhere).</param>
/// <param name="Kind">"opening" or "moment", when ready.</param>
/// <param name="Id">The clip's id when ready (its file: GET /Nitrate/TitleClips/{itemId}/Clip/{id}; a new id is a new clip).</param>
/// <param name="Bytes">Its size.</param>
/// <param name="Calm">Calm enough for a child's profile.</param>
/// <param name="Turns">The clips that take turns, one each visit (a film's moments; a show's one clip), the first of them the one above.</param>
/// <param name="FocusX">Where the people are across its picture (0 left, 1 right), when found: the apps frame it there and drift towards it.</param>
/// <param name="FocusY">Where the people are down its picture (0 top, 1 bottom), when found.</param>
public record PlayingClipOut(string Status, string? Kind, string? Id, long Bytes, bool Calm, IReadOnlyList<PlayingTurnOut>? Turns = null, double? FocusX = null, double? FocusY = null);

/// <summary>One clip that takes its turn behind a title.</summary>
/// <param name="Id">Its id (its file: GET /Nitrate/TitleClips/{itemId}/Clip/{id}).</param>
/// <param name="Bytes">Its size.</param>
/// <param name="Calm">Calm enough for a child's profile.</param>
/// <param name="FocusX">Where the people are across its picture, when found.</param>
/// <param name="FocusY">Where the people are down its picture, when found.</param>
public record PlayingTurnOut(string Id, long Bytes, bool Calm, double? FocusX = null, double? FocusY = null);

/// <summary>One thing made for a title: an opening, a moment or a cutout, every kind alike.</summary>
/// <param name="Kind">"opening", "moment" or "cutout".</param>
/// <param name="Id">Its id when there is one to look at (a ready clip: GET …/Clip/{id}; a cutout: GET /Nitrate/Cutouts/{itemId}/{id}).</param>
/// <param name="Status">An <see cref="OpeningStatus"/> ("ready", "waiting", "none", "failed", "keptout", "removed", or "off"); a cutout is "ready".</param>
/// <param name="From">The episode it's from ("S1E2"), for a show's.</param>
/// <param name="StartMs">Where in it a clip starts.</param>
/// <param name="Bytes">A clip's size.</param>
/// <param name="Calm">Calm enough for a child's profile.</param>
/// <param name="First">The title's first moment (shown to everyone).</param>
/// <param name="Backdrop">A cutout from a backdrop (shown to everyone) rather than a frame.</param>
/// <param name="Reached">The caller has reached it (watched its episode, or got past it there): what isn't is listed only to administrators.</param>
/// <param name="Hidden">The caller chose "Hide for me" for it.</param>
/// <param name="Why">Why it was left out or couldn't be made (the filter's and ffmpeg's own words, in English).</param>
/// <param name="At">When it was last made or looked at.</param>
/// <param name="ForRoom">Waiting because it gave up its room to a title ranked clearly higher (made again when there's room and its wait is over).</param>
public record TitleClipItemOut(string Kind, string? Id, string Status, string? From, long StartMs, long Bytes, bool Calm, bool First, bool Backdrop, bool Reached, bool Hidden, string? Why, DateTimeOffset? At, bool ForRoom = false);

/// <summary>Everything made overnight for one title.</summary>
/// <param name="ItemId">The show or film.</param>
/// <param name="Name">Its name.</param>
/// <param name="Kind">"series" or "movie".</param>
/// <param name="Off">Turned off for this title.</param>
/// <param name="Making">Waiting for, or being made by, Make now.</param>
/// <param name="Admin">Whether the caller may use the actions.</param>
/// <param name="OpeningsOn">Whether the admin has opening clips made.</param>
/// <param name="MomentsOn">Whether the admin has moments made.</param>
/// <param name="CutoutsOn">Whether the admin has cutouts made.</param>
/// <param name="Items">Its opening, moments (the first, then later ones in airing order) and cutouts; for anyone but an administrator, only what they've reached.</param>
/// <param name="Playing">The id of the clip that plays behind it for the caller.</param>
/// <param name="Turns">The ids of the clips that take turns behind it for the caller, one each visit (a film's moments).</param>
/// <param name="Removed">How many things an administrator removed (Restore brings them back).</param>
/// <param name="Hidden">How many of its clips the caller hid ("Show hidden clips" brings them back for them).</param>
/// <param name="CutoutsSaid">What the cutouts' last making said, in English.</param>
/// <param name="CutoutsProblem">Why no cutouts could be made, in English.</param>
/// <param name="Tier">Its place in the order clips are made in, for administrators only (as <see cref="TitleClipLineOut.Tier"/>).</param>
public record TitleClipOut(Guid ItemId, string Name, string Kind, bool Off, bool Making, bool Admin, bool OpeningsOn, bool MomentsOn, bool CutoutsOn, IReadOnlyList<TitleClipItemOut> Items, string? Playing, int Removed, int Hidden, string? CutoutsSaid, string? CutoutsProblem, IReadOnlyList<string>? Turns = null, string? Tier = null);

/// <summary>The per-title switch.</summary>
/// <param name="Off">True to turn the title's clips and cutouts off.</param>
public record TitleClipSwitchIn(bool Off);

/// <summary>
/// Everything the overnight work makes for a title, as one (feature <c>titleclips</c>): what plays
/// behind it for each person (<see cref="TitleClipChoice"/>: the latest later moment they've reached,
/// else the opening, else the first moment), each clip's file, one list of its opening, moments and
/// cutouts with the same states and actions, "Hide for me" (anyone, for themselves), and an
/// administrator's actions: Make now (everything made again as soon as nothing plays, whatever the
/// hours, except what was removed), the per-title switch, Remove (one clip or one cutout, for
/// everyone, nothing made in its place) and Restore (what was removed is made again).
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/TitleClips")]
[Produces(MediaTypeNames.Application.Json)]
public class TitleClipsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";

    private readonly OpeningStore _openings;
    private readonly MomentStore _moments;
    private readonly CutoutStore _cutouts;
    private readonly CutoutMaker _cutoutMaker;
    private readonly TitleClipChoice _choice;
    private readonly HiddenClips _hidden;
    private readonly TitleSwitches _switches;
    private readonly OvernightWork _overnight;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly TitleRanking _ranking;

    /// <summary>Initializes a new instance of the <see cref="TitleClipsController"/> class.</summary>
    public TitleClipsController(OpeningStore openings, MomentStore moments, CutoutStore cutouts, CutoutMaker cutoutMaker, TitleClipChoice choice, HiddenClips hidden, TitleSwitches switches, OvernightWork overnight, ILibraryManager library, IUserManager users, TitleRanking ranking)
    {
        _ranking = ranking;
        _openings = openings;
        _moments = moments;
        _cutouts = cutouts;
        _cutoutMaker = cutoutMaker;
        _choice = choice;
        _hidden = hidden;
        _switches = switches;
        _overnight = overnight;
        _library = library;
        _users = users;
    }

    /// <summary>Every show and film the caller can see, with where its opening, moments and cutouts stand.</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public ActionResult<TitleClipsOut> List()
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        var openings = _openings.All;
        var moments = _moments.Clips.All;
        var later = _moments.Later.All.Values
            .Where(l => l.Status == OpeningStatus.Ready && l.Owner != null)
            .GroupBy(l => l.Owner!.Value)
            .ToDictionary(g => g.Key, g => g.Count());
        var off = _switches.Off;
        var hours = _overnight.Settings;
        var admin = IsAdmin(user);
        var titles = _library.GetItemList(new InternalItemsQuery(user) { IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series }, Recursive = true, IsVirtualItem = false })
            .OrderBy(t => t.SortName ?? t.Name, StringComparer.OrdinalIgnoreCase)
            .Select(t =>
            {
                var first = StatusOf(_moments.Clips, moments.GetValueOrDefault(t.Id));
                return new TitleClipLineOut(
                    t.Id,
                    t.Name,
                    KindOf(t),
                    off.Contains(t.Id),
                    _overnight.MakingNow(t.Id),
                    t is Series ? StatusOf(_openings, openings.GetValueOrDefault(t.Id)) : null,
                    first,
                    (first == OpeningStatus.Ready ? 1 : 0) + later.GetValueOrDefault(t.Id),
                    _cutouts.Get(t.Id)?.Cutouts.Count ?? 0,
                    admin ? TitleTiers.CodeOf(_ranking.Of(t.Id).Tier) : null);
            })
            .ToList();
        return Ok(new TitleClipsOut(_cutouts.On, _openings.Settings.On, _moments.Clips.Settings.On, hours.StartHour, hours.EndHour, admin, titles));
    }

    /// <summary>
    /// Everything made for the show or film [itemId] (an episode or season gives its show's): for an
    /// administrator all of it, for anyone else what they've reached.
    /// </summary>
    [HttpGet("{itemId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<TitleClipOut> Get([FromRoute] Guid itemId)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        if (TitleOf(itemId, user) is not { } title)
        {
            return NotFound();
        }

        var admin = IsAdmin(user);
        var off = _switches.IsOff(title.Id);
        var items = new List<TitleClipItemOut>();
        var clips = _choice.All(title);
        if (!off)
        {
            foreach (var h in clips)
            {
                var reached = h.Kind == "opening" || _choice.Reached(user, h);
                if (!admin && !reached)
                {
                    continue;
                }

                // Anyone else is listed a show's later moments only once made.
                if (!admin && h.Kind == "moment" && !h.First && !TitleClipChoice.IsReady(h))
                {
                    continue;
                }

                items.Add(ItemOf(h, reached, user.Id));
            }

            var set = _cutouts.Get(title.Id);
            foreach (var c in set?.Cutouts ?? Array.Empty<Cutout>())
            {
                var reached = _cutoutMaker.Reached(user, c);
                if (!admin && !reached)
                {
                    continue;
                }

                var from = c.Kind == "frame" && _library.GetItemById(c.From) is Episode e ? TitleClipChoice.EpisodeLabel(e) : null;
                items.Add(new TitleClipItemOut("cutout", c.Id, OpeningStatus.Ready, from, c.AtMs, 0, false, false, c.Kind != "frame", reached, false, null, set!.Made));
            }
        }

        var (now, _, turns) = off ? (null, string.Empty, Array.Empty<TitleClipHeld>()) : _choice.Playing(title, user, false);
        var playing = now?.Clip.Id;
        var removed = clips.Count(h => h.Clip.Status == OpeningStatus.Removed) + _cutouts.RemovedCount(title.Id);
        var hidden = clips.Count(h => h.Clip.Id is { } id && _hidden.IsHidden(user.Id, id));
        var cutoutSet = _cutouts.Get(title.Id);
        return Ok(new TitleClipOut(
            title.Id,
            title.Name,
            KindOf(title),
            off,
            _overnight.MakingNow(title.Id),
            admin,
            title is Series && _openings.Settings.On,
            _moments.Clips.Settings.On,
            _cutouts.On,
            items,
            playing,
            admin ? removed : 0,
            hidden,
            cutoutSet?.Said,
            cutoutSet?.Problem,
            turns.Select(t => t.Clip.Id!).ToList(),
            admin ? TitleTiers.CodeOf(_ranking.Of(title.Id).Tier) : null));
    }

    /// <summary>
    /// What plays behind [itemId]'s page for the caller ([calm]: a child's profile, only calm clips).
    /// Asking moves a title without clips up tonight's list.
    /// </summary>
    [HttpGet("{itemId}/Playing")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<PlayingClipOut> Playing([FromRoute] Guid itemId, [FromQuery] bool calm = false)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        if (TitleOf(itemId, user) is not { } title)
        {
            return NotFound();
        }

        var (clip, status, turns) = _choice.Playing(title, user, calm);
        return Ok(clip is { Clip: var c }
            ? new PlayingClipOut(OpeningStatus.Ready, clip.Kind, c.Id, c.Bytes, c.Calm, turns.Select(t => new PlayingTurnOut(t.Clip.Id!, t.Clip.Bytes, t.Clip.Calm, t.Clip.FocusX, t.Clip.FocusY)).ToList(), c.FocusX, c.FocusY)
            : new PlayingClipOut(status, null, null, 0, false));
    }

    /// <summary>One of the title's clips (MP4). It never changes under its id: one made again gets a new id.</summary>
    [HttpGet("{itemId}/Clip/{clipId}")]
    [Produces("video/mp4")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Clip([FromRoute] Guid itemId, [FromRoute] string clipId)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        if (TitleOf(itemId, user) is not { } title || _choice.Find(title, clipId) is null || _choice.FileOf(clipId) is not { } path)
        {
            return NotFound();
        }

        Response.Headers.CacheControl = "private, max-age=31536000, immutable";
        return PhysicalFile(path, "video/mp4", enableRangeProcessing: true);
    }

    /// <summary>Make now (admins): everything made for the title made again as soon as nothing plays, whatever the hours, except what was removed.</summary>
    [HttpPost("{itemId}/Make")]
    [ProducesResponseType(StatusCodes.Status202Accepted)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public ActionResult Make([FromRoute] Guid itemId) => AsAdmin(itemId, title =>
    {
        if (_switches.IsOff(title.Id))
        {
            return Conflict();
        }

        _overnight.MakeNow(title.Id);
        return Accepted();
    });

    /// <summary>The per-title switch (admins): off removes what was made and makes nothing more for the title; on lets the next night (or Make now) make it again.</summary>
    [HttpPut("{itemId}/Off")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Switch([FromRoute] Guid itemId, [FromBody] TitleClipSwitchIn body) => AsAdmin(itemId, title =>
    {
        _switches.Set(title.Id, body.Off);
        if (body.Off)
        {
            _openings.Drop(title.Id);
            _moments.Clips.Drop(title.Id);
            _moments.DropLater(title.Id);
            _cutouts.Drop(title.Id);
        }

        return NoContent();
    });

    /// <summary>Remove (admins): one clip of the title (its opening, first moment or a later moment) goes for everyone, and nothing is made in its place until Restore.</summary>
    [HttpPost("{itemId}/Clips/{clipId}/Remove")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult RemoveClip([FromRoute] Guid itemId, [FromRoute] string clipId) => AsAdmin(itemId, title =>
    {
        var now = DateTimeOffset.UtcNow;
        return (title is Series && _openings.RemoveClip(title.Id, clipId, now)) || _moments.RemoveClip(title.Id, clipId, now) ? NoContent() : NotFound();
    });

    /// <summary>Remove (admins): one cutout of the title and its pictures go for everyone, and none is cut from that picture again until Restore.</summary>
    [HttpPost("{itemId}/Cutouts/{cutoutId}/Remove")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult RemoveCutout([FromRoute] Guid itemId, [FromRoute] string cutoutId) => AsAdmin(itemId, title =>
        _cutouts.Remove(title.Id, cutoutId, CutoutMaker.SourceOf) ? NoContent() : NotFound());

    /// <summary>Restore (admins): everything removed from the title, clips and cutouts, is made again overnight (or by Make now).</summary>
    [HttpPost("{itemId}/Restore")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Restore([FromRoute] Guid itemId) => AsAdmin(itemId, title =>
    {
        _openings.Restore(title.Id);
        _moments.Restore(title.Id);
        _cutouts.Restore(title.Id);
        return NoContent();
    });

    /// <summary>"Hide for me" (anyone): one clip of the title is never played for the caller; everyone else still has it.</summary>
    [HttpPost("{itemId}/Clips/{clipId}/Hide")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Hide([FromRoute] Guid itemId, [FromRoute] string clipId)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        if (TitleOf(itemId, user) is not { } title || _choice.Find(title, clipId) is null)
        {
            return NotFound();
        }

        _hidden.Hide(user.Id, clipId, id => _choice.FileOf(id) != null);
        return NoContent();
    }

    /// <summary>"Show hidden clips" (anyone): the title's clips the caller hid play for them again.</summary>
    [HttpPost("{itemId}/Unhide")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Unhide([FromRoute] Guid itemId)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        if (TitleOf(itemId, user) is not { } title)
        {
            return NotFound();
        }

        _hidden.Unhide(user.Id, _choice.All(title).Select(h => h.Clip.Id).OfType<string>());
        return NoContent();
    }

    private TitleClipItemOut ItemOf(TitleClipHeld h, bool reached, Guid user)
    {
        var c = h.Clip;
        var on = h.Kind == "opening" ? _openings.Settings.On : _moments.Clips.Settings.On;
        var status = !on ? "off" : StatusOf(h.Store, c);
        var ready = status == OpeningStatus.Ready;
        return new TitleClipItemOut(
            h.Kind,
            ready ? c.Id : null,
            status,
            h.Episode is { } e ? TitleClipChoice.EpisodeLabel(e) : null,
            c.StartMs,
            ready ? c.Bytes : 0,
            ready && c.Calm,
            h.First,
            false,
            reached,
            c.Id is { } id && _hidden.IsHidden(user, id),
            c.Status is OpeningStatus.KeptOut or OpeningStatus.Failed ? c.Problem : null,
            c.At,
            status == OpeningStatus.Waiting && c.Dropped != null);
    }

    /// <summary>The show or film [itemId] stands for, when the caller can see it.</summary>
    private BaseItem? TitleOf(Guid itemId, Jellyfin.Database.Implementations.Entities.User user)
    {
        var item = _library.GetItemById(itemId);
        return item != null && TitleClipChoice.TitleOf(item) is { } title && item.IsVisibleStandalone(user) ? title : null;
    }

    private ActionResult AsAdmin(Guid itemId, Func<BaseItem, ActionResult> action)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        if (!IsAdmin(user))
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        return TitleOf(itemId, user) is { } title ? action(title) : NotFound();
    }

    private static string KindOf(BaseItem title) => title is Movie ? "movie" : "series";

    private static string StatusOf(OpeningStore store, OpeningClip? clip) =>
        !store.Settings.On ? "off"
        : clip is { Status: OpeningStatus.Ready, Id: { } id } && store.FileOf(id) != null ? OpeningStatus.Ready
        : clip?.Status is { } s && s != OpeningStatus.Ready ? s
        : OpeningStatus.Waiting;

    private static bool IsAdmin(Jellyfin.Database.Implementations.Entities.User user) => user.HasPermission(PermissionKind.IsAdministrator);

    private Jellyfin.Database.Implementations.Entities.User? Caller() =>
        Guid.TryParse(User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value, out var id) ? _users.GetUserById(id) : null;
}
