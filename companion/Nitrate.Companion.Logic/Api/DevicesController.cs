using System.Net.Mime;
using System.Text.Json;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Devices;

namespace Nitrate.Companion.Api;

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
[Route("Nitrate/Devices")]
[Produces(MediaTypeNames.Application.Json)]
public class DevicesController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly DeviceHub _devices;
    private readonly IUserManager _users;
    private readonly ReceiverCommunity? _community;

    /// <summary>Initializes a new instance of the <see cref="DevicesController"/> class.</summary>
    public DevicesController(DeviceHub devices, IUserManager users, ReceiverCommunity? community = null)
    {
        _devices = devices;
        _users = users;
        _community = community;
    }

    /// <summary>
    /// What everyone who shared a record from this playing device (TV box model) has the server
    /// convert for its picture (any signed-in person). 204 when nobody did.
    /// </summary>
    [HttpGet("Box")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public async Task<ActionResult<BoxCommunity>> Box([FromQuery] string model, CancellationToken cancel)
    {
        if (Caller() is null)
        {
            return Unauthorized();
        }

        var found = _community is null ? null : await _community.Box(model ?? string.Empty, cancel).ConfigureAwait(false);
        return found is null ? NoContent() : Ok(found);
    }

    /// <summary>
    /// Audio sync measured elsewhere with this receiver and TV (the shared database; any signed-in
    /// person), as a starting point for a device the phone never timed. 204 when nobody measured one.
    /// </summary>
    [HttpGet("Delays")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public async Task<ActionResult<CommunityDelays>> Delays([FromQuery] string receiver, [FromQuery] string? model, [FromQuery] string tv, [FromQuery] string? device, [FromQuery] string? firmware, [FromQuery] string? wiring, CancellationToken cancel)
    {
        if (Caller() is null)
        {
            return Unauthorized();
        }

        var found = _community is null ? null : await _community.Delays(receiver ?? string.Empty, model ?? string.Empty, tv ?? string.Empty, device ?? string.Empty, firmware ?? string.Empty, wiring ?? string.Empty, cancel).ConfigureAwait(false);
        return found is null ? NoContent() : Ok(found);
    }

    /// <summary>
    /// What setups with this TV model found it takes from devices plugged straight in (the shared
    /// database; any signed-in person): "none" or the HDR kinds. 204 when none tested one.
    /// </summary>
    [HttpGet("Tv")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public async Task<ActionResult<CommunityTv>> Tv([FromQuery] string tv, CancellationToken cancel)
    {
        if (Caller() is null)
        {
            return Unauthorized();
        }

        var found = _community is null ? null : await _community.Tv(tv ?? string.Empty, cancel).ConfigureAwait(false);
        return found is null ? NoContent() : Ok(found);
    }

    /// <summary>
    /// The receiver models to choose from (the shared database's list), the brands this HDMI name
    /// names first (any signed-in person); empty when the list can't be read.
    /// </summary>
    [HttpGet("Models")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public async Task<ActionResult<IReadOnlyList<ModelBrand>>> Models([FromQuery] string? name, [FromQuery] string? kind, CancellationToken cancel)
    {
        if (Caller() is null)
        {
            return Unauthorized();
        }

        return Ok(_community is null ? [] : await _community.Models(name ?? string.Empty, string.Equals(kind, "tv", StringComparison.OrdinalIgnoreCase), cancel).ConfigureAwait(false));
    }

    /// <summary>
    /// What everyone who shared a record for this receiver says about it (the shared receiver
    /// database's summary, fetched by the server; any signed-in person). 204 when nobody did.
    /// </summary>
    [HttpGet("Community")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public async Task<ActionResult<CommunityReceiver>> Community([FromQuery] string name, CancellationToken cancel)
    {
        if (Caller() is null)
        {
            return Unauthorized();
        }

        var found = _community is null ? null : await _community.Find(name ?? string.Empty, cancel).ConfigureAwait(false);
        return found is null ? NoContent() : Ok(found);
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
            _devices.Report(user.Id, user.Username, post.DeviceId, post.DeviceName, post.Summary);
            return NoContent();
        }
        catch (DeviceReportException e)
        {
            return BadRequest(e.Message);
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
    /// How other household devices on the same receiver send their sound (any signed-in person):
    /// only the choices, nothing about whose devices they are.
    /// </summary>
    [HttpGet("Receiver")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public ActionResult<IReadOnlyList<JsonElement>> Receiver([FromQuery] string name, [FromQuery] string deviceId)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        return Ok(_devices.SameReceiver(name ?? string.Empty, user.Id, deviceId ?? string.Empty));
    }

    /// <summary>
    /// Each receiver's record for Nitrate's shared receiver database, exactly as it would be shared,
    /// with the link that opens it as a GitHub issue for the admin to check and submit (admins only).
    /// Nothing is ever sent from here.
    /// </summary>
    [HttpGet("Shared")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<IReadOnlyList<SharedReceiver>> Shared()
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        return user.HasPermission(PermissionKind.IsAdministrator) ? Ok(ReceiverSharing.Shared(_devices.All())) : StatusCode(StatusCodes.Status403Forbidden);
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
