using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Subtitles;

namespace Nitrate.Companion.Api;

/// <summary>DVD and DVB picture subtitles for players that draw them over a converted picture.</summary>
[ApiController]
[Authorize]
[Route("Nitrate/Subtitles")]
public class SubtitlesController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly PictureSubtitles _subtitles;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="SubtitlesController"/> class.</summary>
    public SubtitlesController(PictureSubtitles subtitles, ILibraryManager library, IUserManager users)
    {
        _subtitles = subtitles;
        _library = library;
        _users = users;
    }

    /// <summary>
    /// The picture subtitle track [index] (Jellyfin's stream index) of [itemId] as a pack
    /// (application/x-nitrate-subpictures); 202 while it's being copied out (ask again in a few
    /// seconds), 404 for no such track or a title the caller can't see.
    /// </summary>
    [HttpGet("{itemId}/{index}/Pictures")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status202Accepted)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    [ProducesResponseType(StatusCodes.Status422UnprocessableEntity)]
    public ActionResult Pictures([FromRoute] Guid itemId, [FromRoute] int index)
    {
        var id = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        var user = Guid.TryParse(id, out var g) ? _users.GetUserById(g) : null;
        if (user == null)
        {
            return Unauthorized();
        }

        var item = _library.GetItemById(itemId);
        if (item == null || !item.IsVisibleStandalone(user))
        {
            return NotFound();
        }

        var answer = _subtitles.Get(item, index);
        switch (answer.State)
        {
            case PictureSubtitles.State.Ready:
                return PhysicalFile(answer.File!, "application/x-nitrate-subpictures");
            case PictureSubtitles.State.Working:
                Response.Headers.RetryAfter = "3";
                return StatusCode(StatusCodes.Status202Accepted);
            case PictureSubtitles.State.Failed:
                return UnprocessableEntity(answer.Why);
            default:
                return NotFound();
        }
    }
}
