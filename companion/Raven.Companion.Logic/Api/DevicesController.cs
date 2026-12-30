using System.Net.Mime;
using System.Text.Json;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Raven.Companion.Devices;

namespace Raven.Companion.Api;

/// <summary>A device's summary to keep.</summary>
/// <param name="DeviceId">The sending device's id.</param>
/// <param name="DeviceName">Its name.</param>
/// <param name="Summary">The app's summary (its own JSON).</param>
public record DeviceReportPost(string DeviceId, string DeviceName, JsonElement Summary);

/// <summary>When an admin asked a device to run its checks.</summary>
/// <param name="AskedAt">Milliseconds since 1970.</param>
public record CheckupAsk(long AskedAt);

/// <summary>
/// Household devices: every signed-in device sends its own playback summary; only admins read them.
/// </summary>
[ApiController]
[Authorize]
[Route("Raven/Devices")]
[Produces(MediaTypeNames.Application.Json)]
public class DevicesController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly DeviceHub _devices;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="DevicesController"/> class.</summary>
    public DevicesController(DeviceHub devices, IUserManager users)
    {
        _devices = devices;
        _users = users;
    }

    /// <summary>Keeps the caller's summary for one of their devices (replacing its last).</summary>
    [HttpPost("Report")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    public ActionResult Report([FromBody] DeviceReportPost post)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        try
        {
            _devices.Report(user.Id, user.Username, post.DeviceId, post.DeviceName, post.Summary, DeviceHub.NetworkOf(HttpContext.Connection.RemoteIpAddress));
            return NoContent();
        }
        catch (DeviceReportException e)
        {
            return BadRequest(e.Said.Body);
        }
    }

    /// <summary>Every household device's latest summary (admins only).</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<IReadOnlyList<DeviceReport>> All()
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        return user.HasPermission(PermissionKind.IsAdministrator) ? Ok(_devices.All()) : StatusCode(StatusCodes.Status403Forbidden);
    }

    /// <summary>
    /// How the caller's other devices on the same receiver and home network send their sound: only the
    /// choices.
    /// </summary>
    [HttpGet("Receiver")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public ActionResult<IReadOnlyList<JsonElement>> Receiver([FromQuery] string name, [FromQuery] string deviceId)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        return Ok(_devices.SameReceiver(name ?? string.Empty, user.Id, deviceId ?? string.Empty, DeviceHub.NetworkOf(HttpContext.Connection.RemoteIpAddress)));
    }

    /// <summary>Asks one device to run its checks (admins): its Checkup and Settings mark show it.</summary>
    [HttpPost("{userId}/{deviceId}/Checkup")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult AskCheckup([FromRoute] Guid userId, [FromRoute] string deviceId)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        if (!user.HasPermission(PermissionKind.IsAdministrator))
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        return _devices.AskCheckup(userId, deviceId) ? NoContent() : NotFound();
    }

    /// <summary>When an admin last asked the caller's own device to run its checks; 204 when never.</summary>
    [HttpGet("Checkup")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public ActionResult<CheckupAsk> CheckupAsked([FromQuery] string deviceId)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        return _devices.CheckupAsked(user.Id, deviceId ?? string.Empty) is { } at ? Ok(new CheckupAsk(at)) : NoContent();
    }

    /// <summary>Forgets one device's summary (admins, or the person it belongs to).</summary>
    [HttpDelete("{userId}/{deviceId}")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Forget([FromRoute] Guid userId, [FromRoute] string deviceId)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        if (user.Id != userId && !user.HasPermission(PermissionKind.IsAdministrator))
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        return _devices.Forget(userId, deviceId) ? NoContent() : NotFound();
    }

    private Jellyfin.Database.Implementations.Entities.User? Caller()
    {
        var claim = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        return Guid.TryParse(claim, out var id) ? _users.GetUserById(id) : null;
    }
}
