using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Stills;

namespace Nitrate.Companion.Api;

/// <summary>A picture from a film's or episode's video, for Catch up (feature `stills`; see <see cref="StillReader"/>).</summary>
[ApiController]
[Authorize]
[Route("Nitrate/Stills")]
public class StillsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly IMediaEncoder _encoder;
    private readonly StillStore _kept;

    /// <summary>Initializes a new instance of the <see cref="StillsController"/> class.</summary>
    public StillsController(ILibraryManager library, IUserManager users, IMediaEncoder encoder, StillStore kept)
    {
        _library = library;
        _users = users;
        _encoder = encoder;
        _kept = kept;
    }

    /// <summary>
    /// Where the title's kept pictures are (milliseconds, in order; feature `keptstills`), when the caller has watched it:
    /// asked for at exactly those moments, <see cref="Still"/> answers without opening the video. Empty when none are kept for them.
    /// </summary>
    [HttpGet("{itemId}/Kept")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<IReadOnlyList<long>> Kept([FromRoute] Guid itemId) =>
        Visible(itemId, out var user) is { } video ? Ok(_kept.Moments(itemId, StillKeeper.VersionOf(video), user)) : NotFound();

    /// <summary>
    /// The picture near <paramref name="at"/> (milliseconds), <paramref name="width"/> wide at most, kept by the app for a
    /// week; 404 for a title the caller can't see, or without a video file of its own to read.
    /// </summary>
    [HttpGet("{itemId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult> Still([FromRoute] Guid itemId, [FromQuery] long at, [FromQuery] int width = 1280, CancellationToken cancellationToken = default)
    {
        if (at < 0 || Visible(itemId, out _) is not { } video)
        {
            return NotFound();
        }

        // Kept ones first: the media disk isn't asked for anything.
        var picture = _kept.Picture(itemId, StillKeeper.VersionOf(video), at, width);
        if (picture == null && System.IO.File.Exists(video.Path))
        {
            picture = await StillReader.ReadAsync(_encoder.EncoderPath, video.Path, at, Math.Clamp(width, StillReader.MinWidth, StillReader.MaxWidth), StillKeeper.ToneMap(video, _encoder), cancellationToken).ConfigureAwait(false);
        }

        if (picture == null)
        {
            return NotFound();
        }

        Response.Headers.CacheControl = "private, max-age=604800";
        return File(picture, "image/jpeg");
    }

    /// <summary>The film or episode, when the caller can see it and it's a video file.</summary>
    private Video? Visible(Guid itemId, out Guid userId) =>
        Guid.TryParse(User.FindFirst(UserIdClaim)?.Value, out userId) && _users.GetUserById(userId) is { } user
            && _library.GetItemById(itemId) is Video { IsFileProtocol: true } video && video.IsVisibleStandalone(user) ? video : null;
}
