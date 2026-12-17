using System.Net.Mime;
using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Openings;

namespace Nitrate.Companion.Api;

/// <summary>A show's opening clip as the apps see it.</summary>
/// <param name="Status">An <see cref="OpeningStatus"/> ("ready", "waiting", "none", "failed", "keptout", "refused"), or "off" when the admin turned clips off.</param>
/// <param name="Id">The clip's id when ready (its file: GET /Nitrate/Openings/{itemId}/{id}; a new id is a new clip).</param>
/// <param name="Bytes">Its size.</param>
/// <param name="Calm">Calm enough for a child's profile (every frame well clear of the filter's limits).</param>
public record OpeningOut(string Status, string? Id, long Bytes, bool Calm = false);

/// <summary>One show's line in the list of opening clips.</summary>
/// <param name="SeriesId">The show.</param>
/// <param name="Name">Its name.</param>
/// <param name="Status">An <see cref="OpeningStatus"/>.</param>
/// <param name="Bytes">Its clip's size, when ready.</param>
public record OpeningShowOut(Guid SeriesId, string Name, string Status, long Bytes);

/// <summary>The opening clips of the shows the caller can see, and when the server makes them.</summary>
/// <param name="On">Whether the admin has clips made.</param>
/// <param name="StartHour">The hour work starts from (server time).</param>
/// <param name="EndHour">The hour it stops by.</param>
/// <param name="Shows">Each show, by name.</param>
public record OpeningsOut(bool On, int StartHour, int EndHour, IReadOnlyList<OpeningShowOut> Shows);

/// <summary>
/// Opening clips (feature <c>openings</c>): each show's first-season opening as a short, silent 720p
/// clip the server makes overnight (<see cref="OpeningMaker"/>, <see cref="Nitrate.Companion.Overnight.OvernightWork"/>), for the apps to download once and
/// loop behind the show's details pages. Asking for a show only moves it up tonight's list: nothing
/// is made while anyone waits.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/Openings")]
[Produces(MediaTypeNames.Application.Json)]
public class OpeningsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";

    private readonly OpeningStore _store;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly Nitrate.Companion.Overnight.OvernightWork _overnight;

    /// <summary>Initializes a new instance of the <see cref="OpeningsController"/> class.</summary>
    public OpeningsController(OpeningStore store, ILibraryManager library, IUserManager users, Nitrate.Companion.Overnight.OvernightWork overnight)
    {
        _overnight = overnight;
        _store = store;
        _library = library;
        _users = users;
    }

    /// <summary>Every show the caller can see, with where its clip stands.</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public ActionResult<OpeningsOut> List()
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        var all = _store.All;
        var settings = _store.Settings;
        var hours = _overnight.Settings;
        var shows = _library.GetItemList(new InternalItemsQuery(user) { IncludeItemTypes = new[] { BaseItemKind.Series }, Recursive = true })
            .OfType<Series>()
            .OrderBy(s => s.SortName ?? s.Name, StringComparer.OrdinalIgnoreCase)
            .Select(s => all.GetValueOrDefault(s.Id) is { } c
                ? new OpeningShowOut(s.Id, s.Name, c.Status, c.Status == OpeningStatus.Ready ? c.Bytes : 0)
                : new OpeningShowOut(s.Id, s.Name, OpeningStatus.Waiting, 0))
            .ToList();
        return Ok(new OpeningsOut(settings.On, hours.StartHour, hours.EndHour, shows));
    }

    /// <summary>
    /// The opening clip of the show [itemId] belongs to (a show, season or episode); asking moves a
    /// show without one up tonight's list.
    /// </summary>
    [HttpGet("{itemId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<OpeningOut> Get([FromRoute] Guid itemId)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        var item = _library.GetItemById(itemId);
        var show = item switch
        {
            Series s => s,
            Season s => s.Series,
            Episode e => e.Series,
            _ => null,
        };
        if (item == null || show == null || !item.IsVisibleStandalone(user))
        {
            return NotFound();
        }

        if (!_store.Settings.On)
        {
            return Ok(new OpeningOut("off", null, 0));
        }

        _store.Asked(show.Id, DateTimeOffset.UtcNow);
        var clip = _store.Get(show.Id);
        return clip is { Status: OpeningStatus.Ready, Id: { } id } && _store.FileOf(id) != null
            ? Ok(new OpeningOut(OpeningStatus.Ready, id, clip.Bytes, clip.Calm))
            : Ok(new OpeningOut(clip?.Status == OpeningStatus.Ready ? OpeningStatus.Waiting : clip?.Status ?? OpeningStatus.Waiting, null, 0));
    }

    /// <summary>A clip (MP4). It never changes under its id: one made again gets a new id.</summary>
    [HttpGet("{itemId}/{clipId}")]
    [Produces("video/mp4")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Clip([FromRoute] Guid itemId, [FromRoute] string clipId)
    {
        if (_store.FileOf(clipId) is not { } path)
        {
            return NotFound();
        }

        Response.Headers.CacheControl = "private, max-age=31536000, immutable";
        return PhysicalFile(path, "video/mp4", enableRangeProcessing: true);
    }

    /// <summary>
    /// "Not this clip": the show's clip goes (for everyone, on every device as it next asks) and
    /// isn't made again from the same episode. 404 when [clipId] isn't the show's clip any more.
    /// </summary>
    [HttpPost("{itemId}/{clipId}/Not")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Refuse([FromRoute] Guid itemId, [FromRoute] string clipId)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        var item = _library.GetItemById(itemId);
        var show = item switch
        {
            Series s => s,
            Season s => s.Series,
            Episode e => e.Series,
            _ => null,
        };
        if (item == null || show == null || !item.IsVisibleStandalone(user) || !_store.Refuse(show.Id, clipId, DateTimeOffset.UtcNow))
        {
            return NotFound();
        }

        return NoContent();
    }

    private Jellyfin.Database.Implementations.Entities.User? Caller() =>
        Guid.TryParse(User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value, out var id) ? _users.GetUserById(id) : null;
}
