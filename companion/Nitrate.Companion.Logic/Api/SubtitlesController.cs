using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Subtitles;

namespace Nitrate.Companion.Api;

/// <summary>Picture subtitles for players that draw them over a converted picture.</summary>
[ApiController]
[Authorize]
[Route("Nitrate/Subtitles")]
public class SubtitlesController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly PictureSubtitles _subtitles;
    private readonly PgsSubtitles _pgs;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="SubtitlesController"/> class.</summary>
    public SubtitlesController(PictureSubtitles subtitles, PgsSubtitles pgs, ILibraryManager library, IUserManager users)
    {
        _subtitles = subtitles;
        _pgs = pgs;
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

    /// <summary>
    /// The PGS track [index] of [itemId] as a <c>.sup</c>: the whole of it when there's a copy, else
    /// from [startMs] on, sent as it's read from the video (header <c>Nitrate-Subtitles: live</c>,
    /// with a meaningless segment of type 0xFF now and then while there are none). 404 for no such
    /// track inside the file or a title the caller can't see.
    /// </summary>
    [HttpGet("{itemId}/{index}/Pgs")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult> Pgs([FromRoute] Guid itemId, [FromRoute] int index, [FromQuery] long startMs = 0, CancellationToken cancellationToken = default)
    {
        var id = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        var user = Guid.TryParse(id, out var g) ? _users.GetUserById(g) : null;
        if (user == null)
        {
            return Unauthorized();
        }

        var item = _library.GetItemById(itemId);
        if (item == null || !item.IsVisibleStandalone(user) || !_pgs.Has(item, index))
        {
            return NotFound();
        }

        if (_pgs.Kept(item, index) is { } kept)
        {
            return PhysicalFile(kept, "application/octet-stream");
        }

        Response.ContentType = "application/octet-stream";
        Response.Headers.CacheControl = "no-store";
        Response.Headers["Nitrate-Subtitles"] = "live";
        // nginx would hold a slow answer back until it has a buffer full.
        Response.Headers["X-Accel-Buffering"] = "no";
        try
        {
            await _pgs.StreamAsync(item, index, startMs, Response.Body, cancellationToken).ConfigureAwait(false);
        }
        catch (Exception e) when (e is OperationCanceledException or IOException or InvalidDataException or InvalidOperationException or Nitrate.Companion.Scanning.ReadFailedException)
        {
            // Cut off rather than ended, so the app can tell it isn't the end of the film's subtitles.
            HttpContext.Abort();
        }

        return new EmptyResult();
    }
}
