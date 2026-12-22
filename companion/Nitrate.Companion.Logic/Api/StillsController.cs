using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Model.Entities;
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

    /// <summary>Initializes a new instance of the <see cref="StillsController"/> class.</summary>
    public StillsController(ILibraryManager library, IUserManager users, IMediaEncoder encoder)
    {
        _library = library;
        _users = users;
        _encoder = encoder;
    }

    /// <summary>
    /// The picture near <paramref name="at"/> (milliseconds), <paramref name="width"/> wide at most, kept by the app for a
    /// week; 404 for a title the caller can't see, or without a video file of its own to read.
    /// </summary>
    [HttpGet("{itemId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult> Still([FromRoute] Guid itemId, [FromQuery] long at, [FromQuery] int width = 1280, CancellationToken cancellationToken = default)
    {
        if (!Guid.TryParse(User.FindFirst(UserIdClaim)?.Value, out var userId) || _users.GetUserById(userId) is not { } user
            || _library.GetItemById(itemId) is not Video video || !video.IsVisibleStandalone(user)
            || !video.IsFileProtocol || !System.IO.File.Exists(video.Path) || at < 0)
        {
            return NotFound();
        }

        var stream = video.GetMediaStreams().FirstOrDefault(s => s.Type == MediaStreamType.Video);
        var toneMap = stream?.VideoRange == Jellyfin.Data.Enums.VideoRange.HDR && _encoder.SupportsFilter("tonemapx");
        var picture = await StillReader.ReadAsync(_encoder.EncoderPath, video.Path, at, Math.Clamp(width, StillReader.MinWidth, StillReader.MaxWidth), toneMap, cancellationToken).ConfigureAwait(false);
        if (picture == null)
        {
            return NotFound();
        }

        Response.Headers.CacheControl = "private, max-age=604800";
        return File(picture, "image/jpeg");
    }
}
