using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Entities;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Trusted;

namespace Nitrate.Companion.Api;

/// <summary>The public half of a device's key.</summary>
public record TrustPost(string? DeviceName, string? App, string? PublicKey);

/// <summary>A device about to ask to come back.</summary>
public record ReturnNoncePost(Guid UserId, string? DeviceId);

/// <summary>What it signs.</summary>
public record ReturnNonce(string Nonce);

/// <summary>A device asking to come back, with its proof.</summary>
public record ReturnPost(Guid UserId, string? DeviceId, string? Nonce, string? Signature, string? AppVersion);

/// <summary>Whether a device signs itself back in.</summary>
public record TrustedAutoPost(bool Auto);

/// <summary>
/// Trusted devices (see <see cref="TrustedDevices"/>). A signed-in device leaves its key; Nonce and
/// Return are for one whose sign-in is gone, so they're open; the rest is for admins.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/Trusted")]
[Produces(MediaTypeNames.Application.Json)]
public class TrustedController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private const string DeviceIdClaim = "Jellyfin-DeviceId";
    private readonly TrustedDevices _trusted;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="TrustedController"/> class.</summary>
    public TrustedController(TrustedDevices trusted, IUserManager users)
    {
        _trusted = trusted;
        _users = users;
    }

    /// <summary>Trusts the device this sign-in belongs to (never one the caller only names).</summary>
    [HttpPut("Mine")]
    public ActionResult Trust([FromBody] TrustPost post)
    {
        if (Caller() is not { } user || ThisDevice() is not { } device)
        {
            return Unauthorized();
        }

        try
        {
            _trusted.Trust(user.Id, device, post.DeviceName ?? string.Empty, post.App ?? string.Empty, post.PublicKey ?? string.Empty);
            return NoContent();
        }
        catch (TrustedException e)
        {
            return BadRequest(e.Said.Body);
        }
    }

    /// <summary>The user is signing out here on purpose: the device is no longer trusted.</summary>
    [HttpDelete("Mine")]
    public async Task<ActionResult> Forget()
    {
        if (Caller() is not { } user || ThisDevice() is not { } device)
        {
            return Unauthorized();
        }

        await _trusted.Remove(user.Id, device, signOut: false).ConfigureAwait(false);
        return NoContent();
    }

    /// <summary>A nonce to sign; the answer is the same whether or not the device is known.</summary>
    [HttpPost("Nonce")]
    [AllowAnonymous]
    public ActionResult<ReturnNonce> Nonce([FromBody] ReturnNoncePost post) => new ReturnNonce(_trusted.Nonce(post.UserId, post.DeviceId ?? string.Empty));

    /// <summary>A device asks to come back.</summary>
    [HttpPost("Return")]
    [AllowAnonymous]
    public async Task<ActionResult<ReturnResult>> Return([FromBody] ReturnPost post) =>
        await _trusted.Return(post.UserId, post.DeviceId ?? string.Empty, post.Nonce ?? string.Empty, post.Signature ?? string.Empty, post.AppVersion ?? string.Empty).ConfigureAwait(false);

    /// <summary>Every trusted device (admins).</summary>
    [HttpGet]
    public ActionResult<IReadOnlyList<TrustedDeviceView>> All() => IsAdmin() ? Ok(_trusted.View()) : StatusCode(StatusCodes.Status403Forbidden);

    /// <summary>Lets a device sign itself back in, or no longer (admins).</summary>
    [HttpPut("{userId}/{deviceId}")]
    public ActionResult SetAuto([FromRoute] Guid userId, [FromRoute] string deviceId, [FromBody] TrustedAutoPost post)
    {
        if (!IsAdmin())
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        try
        {
            return _trusted.SetAuto(userId, deviceId, post.Auto) ? NoContent() : NotFound();
        }
        catch (TrustedException e)
        {
            return BadRequest(e.Said.Body);
        }
    }

    /// <summary>Approves a device that's asking to come back (admins).</summary>
    [HttpPost("{userId}/{deviceId}/Approve")]
    public ActionResult Approve([FromRoute] Guid userId, [FromRoute] string deviceId) =>
        !IsAdmin() ? StatusCode(StatusCodes.Status403Forbidden) : _trusted.Approve(userId, deviceId) ? NoContent() : NotFound();

    /// <summary>Stops trusting a device and signs it out (admins).</summary>
    [HttpDelete("{userId}/{deviceId}")]
    public async Task<ActionResult> Remove([FromRoute] Guid userId, [FromRoute] string deviceId) =>
        !IsAdmin() ? StatusCode(StatusCodes.Status403Forbidden) : await _trusted.Remove(userId, deviceId, signOut: true).ConfigureAwait(false) ? NoContent() : NotFound();

    private bool IsAdmin() => Caller()?.HasPermission(PermissionKind.IsAdministrator) == true;

    private string? ThisDevice() => User.Claims.FirstOrDefault(c => c.Type == DeviceIdClaim)?.Value is { Length: > 0 } id ? id : null;

    private User? Caller() =>
        Guid.TryParse(User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value, out var id) && id != Guid.Empty ? _users.GetUserById(id) : null;
}
