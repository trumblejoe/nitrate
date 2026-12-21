using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Space;

namespace Nitrate.Companion.Api;

/// <summary>
/// Free up space (admins, feature <c>space</c>): the films and shows nobody has watched for a long
/// time, biggest first, and deleting one of them. A refusal answers 409 with the reason.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/Space")]
[Produces(MediaTypeNames.Application.Json)]
public class SpaceController : ControllerBase
{
    /// <summary>The shortest "not watched for" (days): nothing watched or added more recently is ever offered or deleted here.</summary>
    public const int MinDays = 30;

    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly SpaceKeeper _space;
    private readonly IUserManager _users;
    private readonly TimeProvider _time;

    /// <summary>Initializes a new instance of the <see cref="SpaceController"/> class.</summary>
    public SpaceController(SpaceKeeper space, IUserManager users, TimeProvider time)
    {
        _space = space;
        _users = users;
        _time = time;
    }

    /// <summary>What could go: not watched by anyone, nor added, for <paramref name="days"/> days (<paramref name="never"/>: never watched at all; <paramref name="watched"/>: watched at least once, before that).</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public async Task<ActionResult<SpaceOverview>> Overview([FromQuery] Guid? libraryId = null, [FromQuery] int days = 365, [FromQuery] bool never = false, [FromQuery] bool watched = false, [FromQuery] int limit = 200, CancellationToken cancellationToken = default) =>
        Admin() is { } user
            ? Ok(await Task.Run(() => _space.Overview(user, libraryId, Before(days), never, watched, limit), cancellationToken).ConfigureAwait(false))
            : StatusCode(StatusCodes.Status403Forbidden);

    /// <summary>Deletes a title and its files, if it could still go by the same <paramref name="days"/>.</summary>
    [HttpDelete("{itemId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<SpaceTitle>> Delete([FromRoute] Guid itemId, [FromQuery] int days = 365)
    {
        if (Admin() is not { } user)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        try
        {
            // Not tied to the request: once begun, a deletion finishes.
            return Ok(await Task.Run(() => _space.Delete(user, itemId, Before(days))).ConfigureAwait(false));
        }
        catch (SpaceException e)
        {
            return StatusCode(StatusCodes.Status409Conflict, e.Said.Body);
        }
    }

    private long Before(int days) => _time.GetUtcNow().AddDays(-Math.Clamp(days, MinDays, 36_500)).ToUnixTimeMilliseconds();

    private Jellyfin.Database.Implementations.Entities.User? Admin()
    {
        var id = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        var user = Guid.TryParse(id, out var g) ? _users.GetUserById(g) : null;
        return user != null && user.HasPermission(PermissionKind.IsAdministrator) ? user : null;
    }
}
