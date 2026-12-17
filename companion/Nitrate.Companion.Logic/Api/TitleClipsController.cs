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
/// <param name="Opening">Its opening clip's status (an <see cref="OpeningStatus"/>, or "off"); null for a film.</param>
/// <param name="Moment">Its moment's status.</param>
/// <param name="Cutouts">How many cutouts it has.</param>
public record TitleClipLineOut(Guid ItemId, string Name, string Kind, bool Off, bool Making, string? Opening, string Moment, int Cutouts);

/// <summary>Everything made overnight for the titles the caller can see, and how the server makes it.</summary>
/// <param name="Cutouts">Whether the admin has cutouts made.</param>
/// <param name="Openings">Whether the admin has opening clips made.</param>
/// <param name="Moments">Whether the admin has moments made.</param>
/// <param name="StartHour">The hour work starts from (server time).</param>
/// <param name="EndHour">The hour it stops by.</param>
/// <param name="Admin">Whether the caller may use the actions (Make now, the switch, Restore).</param>
/// <param name="Titles">Each show and film, by name.</param>
public record TitleClipsOut(bool Cutouts, bool Openings, bool Moments, int StartHour, int EndHour, bool Admin, IReadOnlyList<TitleClipLineOut> Titles);

/// <summary>One clip of a title, as the overview shows it.</summary>
/// <param name="Status">An <see cref="OpeningStatus"/>, or "off".</param>
/// <param name="Id">The clip's id when ready (GET /Nitrate/Openings or /Nitrate/MomentClips /{itemId}/{id}).</param>
/// <param name="Bytes">Its size.</param>
/// <param name="Calm">Calm enough for a child's profile.</param>
/// <param name="From">The episode it came from ("S1E2"), for a show's.</param>
/// <param name="StartMs">Where in it the clip starts.</param>
/// <param name="Why">Why it was left out ("blood 0.62 at 12:04", "[gunshots]") or couldn't be made (the filter's and ffmpeg's own words, in English).</param>
/// <param name="At">When it was last made or looked at.</param>
/// <param name="Refused">How many times someone chose "Not this clip" (an admin's Restore forgets them).</param>
public record ClipDetailOut(string Status, string? Id, long Bytes, bool Calm, string? From, long StartMs, string? Why, DateTimeOffset? At, int Refused);

/// <summary>A title's cutouts, as the overview shows them.</summary>
/// <param name="Backdrops">Cutouts from its backdrops.</param>
/// <param name="Frames">Cutouts from frames.</param>
/// <param name="Made">When they were last made.</param>
/// <param name="Said">What that making said (how many, and why pictures were left out), in English.</param>
/// <param name="Problem">Why none could be made, in English.</param>
public record CutoutsDetailOut(int Backdrops, int Frames, DateTimeOffset? Made, string? Said, string? Problem);

/// <summary>Everything made overnight for one title.</summary>
/// <param name="ItemId">The show or film.</param>
/// <param name="Name">Its name.</param>
/// <param name="Kind">"series" or "movie".</param>
/// <param name="Off">Turned off for this title.</param>
/// <param name="Making">Waiting for, or being made by, Make now.</param>
/// <param name="Admin">Whether the caller may use the actions.</param>
/// <param name="Opening">Its opening clip (null for a film).</param>
/// <param name="Moment">Its moment.</param>
/// <param name="Cutouts">Its cutouts.</param>
public record TitleClipOut(Guid ItemId, string Name, string Kind, bool Off, bool Making, bool Admin, ClipDetailOut? Opening, ClipDetailOut Moment, CutoutsDetailOut Cutouts);

/// <summary>The per-title switch.</summary>
/// <param name="Off">True to turn the title's clips and cutouts off.</param>
public record TitleClipSwitchIn(bool Off);

/// <summary>
/// One overview of everything the overnight work makes for a title (feature <c>titleclips</c>): its
/// cutouts, opening clip and moment, with why one was left out; and an admin's actions on a title:
/// Make now (all three made again as soon as nothing plays, whatever the hours), the per-title
/// switch (off: nothing made or shown for it, what was made removed), and Restore (what "Not this
/// clip" took is made again).
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/TitleClips")]
[Produces(MediaTypeNames.Application.Json)]
public class TitleClipsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";

    private readonly OpeningStore _openings;
    private readonly OpeningStore _moments;
    private readonly CutoutStore _cutouts;
    private readonly TitleSwitches _switches;
    private readonly OvernightWork _overnight;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="TitleClipsController"/> class.</summary>
    public TitleClipsController(OpeningStore openings, MomentStore moments, CutoutStore cutouts, TitleSwitches switches, OvernightWork overnight, ILibraryManager library, IUserManager users)
    {
        _openings = openings;
        _moments = moments.Clips;
        _cutouts = cutouts;
        _switches = switches;
        _overnight = overnight;
        _library = library;
        _users = users;
    }

    /// <summary>Every show and film the caller can see, with where its cutouts, opening and moment stand.</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public ActionResult<TitleClipsOut> List()
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        var openings = _openings.All;
        var moments = _moments.All;
        var off = _switches.Off;
        var hours = _overnight.Settings;
        var titles = _library.GetItemList(new InternalItemsQuery(user) { IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series }, Recursive = true, IsVirtualItem = false })
            .OrderBy(t => t.SortName ?? t.Name, StringComparer.OrdinalIgnoreCase)
            .Select(t => new TitleClipLineOut(
                t.Id,
                t.Name,
                KindOf(t),
                off.Contains(t.Id),
                _overnight.MakingNow(t.Id),
                t is Series ? StatusOf(_openings, openings.GetValueOrDefault(t.Id)) : null,
                StatusOf(_moments, moments.GetValueOrDefault(t.Id)),
                _cutouts.Get(t.Id)?.Cutouts.Count ?? 0))
            .ToList();
        return Ok(new TitleClipsOut(_cutouts.On, _openings.Settings.On, _moments.Settings.On, hours.StartHour, hours.EndHour, IsAdmin(user), titles));
    }

    /// <summary>Everything made for the show or film [itemId] (an episode or season gives its show's).</summary>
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

        var set = _cutouts.Get(title.Id);
        var cutouts = new CutoutsDetailOut(
            set?.Cutouts.Count(c => c.Kind == "backdrop") ?? 0,
            set?.Cutouts.Count(c => c.Kind == "frame") ?? 0,
            set?.Made,
            set?.Said,
            set?.Problem);
        return Ok(new TitleClipOut(
            title.Id,
            title.Name,
            KindOf(title),
            _switches.IsOff(title.Id),
            _overnight.MakingNow(title.Id),
            IsAdmin(user),
            title is Series ? DetailOf(_openings, title.Id) : null,
            DetailOf(_moments, title.Id),
            cutouts));
    }

    /// <summary>Make now (admins): the title's cutouts, opening and moment made again as soon as nothing plays, whatever the hours.</summary>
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
            _moments.Drop(title.Id);
            _cutouts.Drop(title.Id);
        }

        return NoContent();
    });

    /// <summary>Restore (admins): what "Not this clip" took from the title is forgotten, and made again overnight (or by Make now).</summary>
    [HttpPost("{itemId}/Restore")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Restore([FromRoute] Guid itemId) => AsAdmin(itemId, title =>
    {
        _openings.Restore(title.Id);
        _moments.Restore(title.Id);
        return NoContent();
    });

    /// <summary>The show or film [itemId] stands for, when the caller can see it.</summary>
    private BaseItem? TitleOf(Guid itemId, Jellyfin.Database.Implementations.Entities.User user)
    {
        var item = _library.GetItemById(itemId);
        BaseItem? title = item switch
        {
            Movie m => m,
            Series s => s,
            Season s => s.Series,
            Episode e => e.Series,
            _ => null,
        };
        return item != null && title != null && item.IsVisibleStandalone(user) ? title : null;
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

    private ClipDetailOut DetailOf(OpeningStore store, Guid title)
    {
        var clip = store.Get(title);
        var status = StatusOf(store, clip);
        var from = clip?.Episode is { } e && _library.GetItemById(e) is Episode ep
            ? "S" + (ep.ParentIndexNumber ?? 0) + "E" + (ep.IndexNumber ?? 0) // English on purpose: the usual season and episode shorthand, the same in every language Nitrate may add
            : null;
        return new ClipDetailOut(
            status,
            status == OpeningStatus.Ready ? clip?.Id : null,
            status == OpeningStatus.Ready ? clip?.Bytes ?? 0 : 0,
            status == OpeningStatus.Ready && clip?.Calm == true,
            from,
            clip?.StartMs ?? 0,
            clip?.Status is OpeningStatus.KeptOut or OpeningStatus.Failed ? clip.Problem : null,
            clip?.At,
            clip?.Refused?.Count ?? 0);
    }

    private static bool IsAdmin(Jellyfin.Database.Implementations.Entities.User user) => user.HasPermission(PermissionKind.IsAdministrator);

    private Jellyfin.Database.Implementations.Entities.User? Caller() =>
        Guid.TryParse(User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value, out var id) ? _users.GetUserById(id) : null;
}
