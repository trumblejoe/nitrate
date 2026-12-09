using System.Net.Mime;
using System.Text.Json;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Family;

namespace Nitrate.Companion.Api;

/// <summary>A child's profile to keep: its name and limits.</summary>
public record ChildProfilePut(string Name, JsonElement Limits);

/// <summary>A device's minutes for a child's day, and whether tonight's "One more" ([OneMoreMs] long) was taken there.</summary>
public record ChildDayPost(string Day, string DeviceId, long WatchedMs, bool UsedOneMore, long OneMoreMs);

/// <summary>More time for a child's day (minutes; null: no limits until morning).</summary>
public record ChildGivePost(string Day, int? Minutes);

/// <summary>A child's profile on the parent's list, with the account's name.</summary>
public record ChildListedOut(Guid UserId, string UserName, string ProfileId, string Name, JsonElement Limits);

/// <summary>
/// Children's screen time across their devices (<see cref="FamilyHub"/>). Anyone reads their own
/// account's children's limits and days, and reports their own minutes and gives their own profiles
/// time (after the parent PIN on the device: the PIN itself never comes here); only accounts that
/// manage the server set limits or act for another account.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/Family")]
[Produces(MediaTypeNames.Application.Json)]
public class FamilyController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly FamilyHub _family;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="FamilyController"/> class.</summary>
    public FamilyController(FamilyHub family, IUserManager users)
    {
        _family = family;
        _users = users;
    }

    /// <summary>An account's children's profiles (the caller's own; another's for admins).</summary>
    [HttpGet("Limits")]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<IReadOnlyDictionary<string, ChildProfile>> Limits([FromQuery] Guid? userId) =>
        For(userId) is { } user ? Ok(_family.Limits(user)) : Forbid();

    /// <summary>Every account's children's profiles (admins).</summary>
    [HttpGet("Children")]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<IReadOnlyList<ChildListedOut>> Children()
    {
        if (!IsAdmin())
        {
            return Forbid();
        }

        return Ok(_family.Children().Select(c => new ChildListedOut(c.UserId, _users.GetUserById(c.UserId)?.Username ?? string.Empty, c.ProfileId, c.Profile.Name, c.Profile.Limits)).ToList());
    }

    /// <summary>Makes a display profile a child's, with its limits (admins).</summary>
    [HttpPut("Limits/{profileId}")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult Put([FromRoute] string profileId, [FromQuery] Guid? userId, [FromBody] ChildProfilePut body)
    {
        if (!IsAdmin() || For(userId) is not { } user)
        {
            return Forbid();
        }

        return _family.SetLimits(user, profileId, new ChildProfile(body.Name, body.Limits)) ? NoContent() : BadRequest(Said.It("family_limits_not_saved", "Those limits cannot be saved.").Body);
    }

    /// <summary>A display profile isn't a child's any more (admins).</summary>
    [HttpDelete("Limits/{profileId}")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult Delete([FromRoute] string profileId, [FromQuery] Guid? userId)
    {
        if (!IsAdmin() || For(userId) is not { } user)
        {
            return Forbid();
        }

        return _family.SetLimits(user, profileId, null) ? NoContent() : BadRequest();
    }

    /// <summary>A child's day so far, every device added up.</summary>
    [HttpGet("Day/{profileId}")]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<ChildDayTotal> Day([FromRoute] string profileId, [FromQuery] string day, [FromQuery] Guid? userId)
    {
        if (For(userId) is not { } user)
        {
            return Forbid();
        }

        return FamilyHub.ValidDay(day) ? Ok(_family.Day(user, profileId, day)) : BadRequest();
    }

    /// <summary>This device's minutes for a child's day (the caller's own profiles).</summary>
    [HttpPost("Day/{profileId}")]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<ChildDayTotal> Report([FromRoute] string profileId, [FromBody] ChildDayPost body)
    {
        if (Me() is not { } me)
        {
            return Forbid();
        }

        return _family.Report(me, profileId, body.Day, body.DeviceId, body.WatchedMs, body.UsedOneMore, body.OneMoreMs) ? Ok(_family.Day(me, profileId, body.Day)) : BadRequest();
    }

    /// <summary>More time for a child's day: the caller's own profiles (after the PIN on the device), or anyone's for admins.</summary>
    [HttpPost("Give/{profileId}")]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<ChildDayTotal> Give([FromRoute] string profileId, [FromQuery] Guid? userId, [FromBody] ChildGivePost body)
    {
        if (For(userId) is not { } user)
        {
            return Forbid();
        }

        return _family.Give(user, profileId, body.Day, body.Minutes) ? Ok(_family.Day(user, profileId, body.Day)) : BadRequest();
    }

    private Guid? Me() => Guid.TryParse(User.FindFirst(UserIdClaim)?.Value, out var id) ? id : null;

    private bool IsAdmin() => Me() is { } me && _users.GetUserById(me)?.HasPermission(PermissionKind.IsAdministrator) == true;

    /// <summary>The caller, or (admins only) another account.</summary>
    private Guid? For(Guid? other)
    {
        var me = Me();
        if (me is null)
        {
            return null;
        }

        if (other is null || other == me)
        {
            return me;
        }

        return IsAdmin() ? other : null;
    }
}
