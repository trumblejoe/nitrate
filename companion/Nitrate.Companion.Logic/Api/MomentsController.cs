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

/// <summary>
/// Moment clips (feature <c>momentclips</c>): for each film and show, a short, silent 720p clip of a good
/// moment from early in the film or its first episode, and for a show later ones from episodes
/// spread through it, made overnight (<see cref="MomentMaker"/>) and checked like every clip (no
/// violence or nudity), for the apps to download once and loop behind the title. Each person is
/// given the latest moment they've reached (watched its episode, or got past the moment in it), so
/// none spoils. Never a trailer. Asking for a title only moves it up tonight's list.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/MomentClips")]
[Produces(MediaTypeNames.Application.Json)]
public class MomentsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";

    private readonly MomentStore _moments;
    private readonly OpeningStore _store;
    private readonly ILibraryManager _library;
    private readonly IUserDataManager _userData;
    private readonly IUserManager _users;
    private readonly Nitrate.Companion.Clips.TitleSwitches _switches;

    /// <summary>Initializes a new instance of the <see cref="MomentsController"/> class.</summary>
    public MomentsController(MomentStore store, ILibraryManager library, IUserDataManager userData, IUserManager users, Nitrate.Companion.Clips.TitleSwitches switches)
    {
        _moments = store;
        _store = store.Clips;
        _library = library;
        _userData = userData;
        _users = users;
        _switches = switches;
    }

    /// <summary>
    /// The moment of the film, or of the show [itemId] belongs to: for a show, the latest the caller
    /// has reached; [calm] (a child's profile), only one calm enough. Asking moves a title without one
    /// up tonight's list.
    /// </summary>
    [HttpGet("{itemId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<OpeningOut> Get([FromRoute] Guid itemId, [FromQuery] bool calm = false)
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

        if (!_store.Settings.On || _switches.IsOff(title.Id))
        {
            return Ok(new OpeningOut("off", null, 0));
        }

        _store.Asked(title.Id, DateTimeOffset.UtcNow);
        var clip = _store.Get(title.Id);
        if (Shown(title, clip, user, calm) is { Id: { } shown } chosen)
        {
            return Ok(new OpeningOut(OpeningStatus.Ready, shown, chosen.Bytes, chosen.Calm));
        }

        return clip is { Status: OpeningStatus.Ready, Id: { } id } && _store.FileOf(id) != null
            ? Ok(new OpeningOut(OpeningStatus.Ready, id, clip.Bytes, clip.Calm))
            : Ok(new OpeningOut(clip?.Status == OpeningStatus.Ready ? OpeningStatus.Waiting : clip?.Status ?? OpeningStatus.Waiting, null, 0));
    }

    /// <summary>
    /// The ready moment [user] is shown of [title] ([first]: its first moment): a show's latest they've
    /// reached ([calm]: of the calm ones); null when none is ready.
    /// </summary>
    private OpeningClip? Shown(BaseItem title, OpeningClip? first, Jellyfin.Database.Implementations.Entities.User user, bool calm)
    {
        bool Ready(OpeningClip c, OpeningStore store) => c is { Status: OpeningStatus.Ready, Id: { } id } && store.FileOf(id) != null && (!calm || c.Calm);
        var moments = new List<(OpeningClip Clip, int Season, int Number, bool Reached)>();
        if (first != null && Ready(first, _store))
        {
            var from = first.Episode is { } e ? _library.GetItemById(e) : null;
            moments.Add((first, from?.ParentIndexNumber ?? 0, from?.IndexNumber ?? 0, true));
        }

        if (title is Series)
        {
            foreach (var (episodeId, later) in _moments.LaterOf(title.Id))
            {
                if (!Ready(later, _moments.Later) || _library.GetItemById(episodeId) is not Episode episode)
                {
                    continue;
                }

                var data = _userData.GetUserData(user, episode);
                var reached = MomentRules.Reached(data?.Played == true, (data?.PlaybackPositionTicks ?? 0) / TimeSpan.TicksPerMillisecond, later.StartMs);
                moments.Add((later, episode.ParentIndexNumber ?? 0, episode.IndexNumber ?? 0, reached));
            }
        }

        return MomentRules.Shown(moments);
    }

    /// <summary>A moment (MP4). It never changes under its id: one made again gets a new id.</summary>
    [HttpGet("{itemId}/{clipId}")]
    [Produces("video/mp4")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Clip([FromRoute] Guid itemId, [FromRoute] string clipId)
    {
        if (_moments.FileOf(clipId) is not { } path)
        {
            return NotFound();
        }

        Response.Headers.CacheControl = "private, max-age=31536000, immutable";
        return PhysicalFile(path, "video/mp4", enableRangeProcessing: true);
    }

    /// <summary>
    /// "Not this clip": the title's moment [clipId] (its first or a later one) goes (for everyone, on
    /// every device as it next asks), and tonight's work makes another from elsewhere in the same
    /// film or episode. 404 when [clipId] isn't one of the title's moments any more.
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
        if (item == null || TitleOf(item) is not { } title || !item.IsVisibleStandalone(user) || !_moments.Refuse(title.Id, clipId, DateTimeOffset.UtcNow))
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
