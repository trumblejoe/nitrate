using System.Net.Mime;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Handover;

namespace Nitrate.Companion.Api;

/// <summary>A device asking for a sign-in.</summary>
public record HandoverAskPost(string? DeviceName, string? PublicKey);

/// <summary>A sign-in only the device it's for can open.</summary>
public record HandoverSealed(string? Sealed);

/// <summary>Passes a sign-in from someone's phone to their own TV (see <see cref="SignInHandover"/>).</summary>
[ApiController]
[Authorize]
[Route("Nitrate/Handover")]
[Produces(MediaTypeNames.Application.Json)]
public class HandoverController(SignInHandover handover) : ControllerBase
{
    /// <summary>The caller's devices waiting for one.</summary>
    [HttpGet]
    public ActionResult<IReadOnlyList<HandoverAsk>> Asking() => Caller() is { } user ? Ok(handover.Asking(user)) : Unauthorized();

    /// <summary>This device (the sign-in's own, never one only named) waits for one.</summary>
    [HttpPut("Mine")]
    public ActionResult Ask([FromBody] HandoverAskPost post)
    {
        if (Caller() is not { } user || ThisDevice() is not { } device)
        {
            return Unauthorized();
        }

        try
        {
            handover.Ask(user, device, post.DeviceName ?? string.Empty, post.PublicKey ?? string.Empty);
            return NoContent();
        }
        catch (HandoverException e)
        {
            return BadRequest(e.Said.Body);
        }
    }

    /// <summary>What was sent to this device, once; empty while there's nothing.</summary>
    [HttpGet("Mine")]
    public ActionResult<HandoverSealed> Take() =>
        Caller() is { } user && ThisDevice() is { } device ? new HandoverSealed(handover.Take(user, device)) : Unauthorized();

    /// <summary>This device no longer waits.</summary>
    [HttpDelete("Mine")]
    public ActionResult Stop()
    {
        if (Caller() is not { } user || ThisDevice() is not { } device)
        {
            return Unauthorized();
        }

        handover.Stop(user, device);
        return NoContent();
    }

    /// <summary>Sends a sign-in to one of the caller's own devices; 404 when it isn't waiting.</summary>
    [HttpPut("{deviceId}")]
    public ActionResult Give([FromRoute] string deviceId, [FromBody] HandoverSealed post)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        try
        {
            return handover.Give(user, deviceId, post.Sealed ?? string.Empty) ? NoContent() : NotFound();
        }
        catch (HandoverException e)
        {
            return BadRequest(e.Said.Body);
        }
    }

    private string? Claim(string type) => User.Claims.FirstOrDefault(c => c.Type == type)?.Value is { Length: > 0 } value ? value : null;

    private string? ThisDevice() => Claim("Jellyfin-DeviceId");

    private Guid? Caller() => Guid.TryParse(Claim("Jellyfin-UserId"), out var id) && id != Guid.Empty ? id : null;
}
