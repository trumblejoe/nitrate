using System.Net.Mime;
using Jellyfin.Data.Enums;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Moments;
using Nitrate.Companion.Openings;

namespace Nitrate.Companion.Api;

/// <summary>One title's line in the list of moments.</summary>
/// <param name="ItemId">The film or show.</param>
/// <param name="Name">Its name.</param>
/// <param name="Status">An <see cref="OpeningStatus"/>.</param>
/// <param name="Bytes">Its moment's size, when ready.</param>
public record MomentTitleOut(Guid ItemId, string Name, string Status, long Bytes);

/// <summary>The moments of the films and shows the caller can see, and when the server makes them.</summary>
/// <param name="On">Whether the admin has moments made.</param>
/// <param name="StartHour">The hour work starts from (server time).</param>
/// <param name="EndHour">The hour it stops by.</param>
/// <param name="Titles">Each title, by name.</param>
public record MomentsOut(bool On, int StartHour, int EndHour, IReadOnlyList<MomentTitleOut> Titles);

/// <summary>
/// Moment clips (feature <c>momentclips</c>): for each film and show, a short, silent 720p clip of a good
/// moment from early in the film or its first episode, made overnight (<see cref="MomentMaker"/>) and
/// checked like every clip (no violence or nudity), for the apps to download once and loop behind
/// the title. Never a trailer. Asking for a title only moves it up tonight's list.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/MomentClips")]
[Produces(MediaTypeNames.Application.Json)]
public class MomentsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";

    private readonly OpeningStore _store;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly Nitrate.Companion.Overnight.OvernightWork _overnight;

    /// <summary>Initializes a new instance of the <see cref="MomentsController"/> class.</summary>
    public MomentsController(MomentStore store, ILibraryManager library, IUserManager users, Nitrate.Companion.Overnight.OvernightWork overnight)
    {
        _store = store.Clips;
        _library = library;
        _users = users;
        _overnight = overnight;
    }

    /// <summary>Every film and show the caller can see, with where its moment stands.</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public ActionResult<MomentsOut> List()
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        var all = _store.All;
        var hours = _overnight.Settings;
        var titles = _library.GetItemList(new InternalItemsQuery(user) { IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series }, Recursive = true, IsVirtualItem = false })
            .OrderBy(t => t.SortName ?? t.Name, StringComparer.OrdinalIgnoreCase)
            .Select(t => all.GetValueOrDefault(t.Id) is { } c
                ? new MomentTitleOut(t.Id, t.Name, c.Status, c.Status == OpeningStatus.Ready ? c.Bytes : 0)
                : new MomentTitleOut(t.Id, t.Name, OpeningStatus.Waiting, 0))
            .ToList();
        return Ok(new MomentsOut(_store.Settings.On, hours.StartHour, hours.EndHour, titles));
    }

    /// <summary>The moment of the film, or of the show [itemId] belongs to; asking moves a title without one up tonight's list.</summary>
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
        if (item == null || TitleOf(item) is not { } title || !item.IsVisibleStandalone(user))
        {
            return NotFound();
        }

        if (!_store.Settings.On)
        {
            return Ok(new OpeningOut("off", null, 0));
        }

        _store.Asked(title.Id, DateTimeOffset.UtcNow);
        var clip = _store.Get(title.Id);
        return clip is { Status: OpeningStatus.Ready, Id: { } id } && _store.FileOf(id) != null
            ? Ok(new OpeningOut(OpeningStatus.Ready, id, clip.Bytes, clip.Calm))
            : Ok(new OpeningOut(clip?.Status == OpeningStatus.Ready ? OpeningStatus.Waiting : clip?.Status ?? OpeningStatus.Waiting, null, 0));
    }

    /// <summary>A moment (MP4). It never changes under its id: one made again gets a new id.</summary>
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
    /// "Not this clip": the title's moment goes (for everyone, on every device as it next asks), and
    /// tonight's work makes another from elsewhere in it. 404 when [clipId] isn't the title's moment any more.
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
        if (item == null || TitleOf(item) is not { } title || !item.IsVisibleStandalone(user) || !_store.Refuse(title.Id, clipId, DateTimeOffset.UtcNow))
        {
            return NotFound();
        }

        return NoContent();
    }

    /// <summary>Whose moment an item's is: a film's own, or its show's.</summary>
    private static BaseItem? TitleOf(BaseItem item) => item switch
    {
        Movie m => m,
        Series s => s,
        Season s => s.Series,
        Episode e => e.Series,
        _ => null,
    };

    private Jellyfin.Database.Implementations.Entities.User? Caller() =>
        Guid.TryParse(User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value, out var id) ? _users.GetUserById(id) : null;
}
