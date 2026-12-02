using System.Net.Mime;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Controller.Session;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Playback;

namespace Nitrate.Companion.Api;

/// <summary>
/// What the server's conversion of the caller's own playback does with each part (picture decoded
/// and encoded on hardware or the processor, tone-mapping, burned-in subtitles, sound), read from
/// the FFmpeg command Jellyfin started for it, for the player's Info and its log.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/Playback")]
[Produces(MediaTypeNames.Application.Json)]
public class ConversionController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly ITranscodeManager _transcodes;
    private readonly ISessionManager _sessions;
    private readonly IUserManager _users;
    private readonly MediaBrowser.Controller.Configuration.IServerConfigurationManager? _config;

    /// <summary>Initializes a new instance of the <see cref="ConversionController"/> class.</summary>
    public ConversionController(ITranscodeManager transcodes, ISessionManager sessions, IUserManager users, MediaBrowser.Controller.Configuration.IServerConfigurationManager? config = null)
    {
        _transcodes = transcodes;
        _sessions = sessions;
        _users = users;
        _config = config;
    }

    /// <summary>
    /// How this server converts (graphics chip or processor, what it may encode to, how it turns HDR
    /// into SDR), for any signed-in person's apps to say before playing; 204 when it can't be read.
    /// </summary>
    [HttpGet("Encoders")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public ActionResult<ServerEncoders> Encoders()
    {
        var claim = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        if (!Guid.TryParse(claim, out var userId) || _users.GetUserById(userId) is null)
        {
            return Unauthorized();
        }

        var options = _config == null ? null : MediaBrowser.Common.Configuration.EncodingConfigurationExtensions.GetEncodingOptions(_config);
        return options == null ? NoContent() : Ok(ServerEncoders.From(options));
    }

    /// <summary>
    /// The conversion for <paramref name="playSessionId"/>, only when it's running for one of the
    /// caller's own devices; 204 when there's none (played as it is, finished, or someone else's).
    /// </summary>
    [HttpGet("Conversion")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public ActionResult<ConversionParts> Conversion([FromQuery] string playSessionId)
    {
        var claim = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        if (!Guid.TryParse(claim, out var userId) || _users.GetUserById(userId) is null)
        {
            return Unauthorized();
        }

        if (string.IsNullOrWhiteSpace(playSessionId))
        {
            return NoContent();
        }

        var job = _transcodes.GetTranscodingJob(playSessionId);
        // Only a job for a device the caller is signed in on: nobody reads another person's playback.
        var own = job?.DeviceId is { } device && _sessions.Sessions.Any(s => s.UserId == userId && string.Equals(s.DeviceId, device, StringComparison.Ordinal));
        if (job is null || !own)
        {
            return NoContent();
        }

        var arguments = Arguments(job);
        return arguments is null ? NoContent() : Ok(ConversionReader.Read(arguments));
    }

    private static string? Arguments(TranscodingJob job)
    {
        try
        {
            return job.HasExited ? null : job.Process?.StartInfo.Arguments;
        }
        catch (InvalidOperationException)
        {
            // The process went away while being asked.
            return null;
        }
    }
}
