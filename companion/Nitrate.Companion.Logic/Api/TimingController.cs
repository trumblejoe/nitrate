using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Timing;

namespace Nitrate.Companion.Api;

/// <summary>One title whose file has timing trouble.</summary>
/// <param name="ItemId">The title.</param>
/// <param name="Issues">What's wrong.</param>
/// <param name="Checked">When it was checked.</param>
public record TimingOut(Guid ItemId, IReadOnlyList<TimingIssue> Issues, DateTimeOffset Checked);

/// <summary>How fast one file's data comes, for the apps' network check.</summary>
/// <param name="AverageBps">The whole file's average (bits per second).</param>
/// <param name="Peaks">The highest rate over each window.</param>
public record PeaksOut(long AverageBps, IReadOnlyList<PeakOut> Peaks);

/// <summary>The highest rate over any stretch of [Seconds].</summary>
public record PeakOut(int Seconds, long Bps);

/// <summary>Files whose timing can put sound and picture out of step ("Check files' timing"), for Library health (admins).</summary>
[ApiController]
[Authorize]
[Route("Nitrate/Timing")]
[Produces(MediaTypeNames.Application.Json)]
public class TimingController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly TimingStore _store;
    private readonly IUserManager _users;
    private readonly ILibraryManager _library;

    /// <summary>Initializes a new instance of the <see cref="TimingController"/> class.</summary>
    public TimingController(TimingStore store, IUserManager users, ILibraryManager library)
    {
        _store = store;
        _users = users;
        _library = library;
    }

    /// <summary>
    /// How fast [itemId]'s file sends its data (its average and its peaks over 10 s to 2 minutes),
    /// measured by the nightly "Check files' timing"; 204 when it hasn't been measured, 404 for a
    /// title the caller can't see.
    /// </summary>
    [HttpGet("{itemId}/Peaks")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<PeaksOut> Peaks([FromRoute] Guid itemId)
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

        if (_store.Get(itemId)?.Peaks is not { } peaks)
        {
            return NoContent();
        }

        return Ok(new PeaksOut(peaks.AverageBps, peaks.PeakBps.OrderBy(kv => kv.Key).Select(kv => new PeakOut(kv.Key, kv.Value)).ToList()));
    }

    /// <summary>Every checked title with something wrong (admins only).</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<IReadOnlyList<TimingOut>> All()
    {
        var id = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        var user = Guid.TryParse(id, out var g) ? _users.GetUserById(g) : null;
        if (user == null)
        {
            return Unauthorized();
        }

        if (!user.HasPermission(PermissionKind.IsAdministrator))
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        return Ok(_store.WithIssues().Select(kv => new TimingOut(kv.Key, kv.Value.Issues, kv.Value.Checked)).ToList());
    }
}
