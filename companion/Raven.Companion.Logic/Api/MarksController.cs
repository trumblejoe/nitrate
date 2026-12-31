using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Raven.Companion.Marks;

namespace Raven.Companion.Api;

/// <summary>The caller's copies, what's being done with one, and (admins) copies of accounts no longer here.</summary>
public record MarksOut(IReadOnlyList<MarksCopy> Copies, MarksJob? Job, IReadOnlyList<MarksLeft> Left);

/// <summary>
/// The daily copies of the caller's own marks (feature <c>markscopies</c>; nobody else's, whoever asks), and
/// restoring one: looked at first (<c>Look</c>), then restored, both read back from here as they go.
/// </summary>
[ApiController]
[Authorize]
[Route("Raven/Marks")]
[Produces(MediaTypeNames.Application.Json)]
public class MarksController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly MarksKeeper _keeper;
    private readonly MarksKeeping _keeping;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="MarksController"/> class.</summary>
    public MarksController(MarksKeeper keeper, MarksKeeping keeping, IUserManager users)
    {
        _keeper = keeper;
        _keeping = keeping;
        _users = users;
    }

    /// <summary>The copies, newest first (the first made now when there are none), and how far the last look or restore is.</summary>
    [HttpGet]
    public ActionResult<MarksOut> Read()
    {
        if (Me() is not { } me)
        {
            return Unauthorized();
        }

        _keeper.First(me.Id, me.Username);
        return Page(me);
    }

    /// <summary>Only how far the last look or restore is (204: none since the server started).</summary>
    [HttpGet("Job")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public ActionResult<MarksJob> Job() => Me() is not { } me ? Unauthorized() : _keeper.Job(me.Id) is { } job ? job : NoContent();

    /// <summary>Works out what restoring a copy would change.</summary>
    [HttpPost("{copy}/Look")]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<MarksJob> Look([FromRoute] string copy) => Begin(copy, _keeper.Look);

    /// <summary>Restores a copy.</summary>
    [HttpPost("{copy}/Restore")]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<MarksJob> Restore([FromRoute] string copy) => Begin(copy, _keeper.Restore);

    /// <summary>Gives the copies of an account no longer here to the one of the same name (admins).</summary>
    [HttpPost("Left/{account}/HandOver")]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<MarksOut> HandOver([FromRoute] Guid account) =>
        Me() is not { } me ? Unauthorized()
        : !me.HasPermission(PermissionKind.IsAdministrator) ? StatusCode(StatusCodes.Status403Forbidden)
        : _keeper.HandOver(account) ? Page(me) : NotFound();

    private MarksOut Page(Jellyfin.Database.Implementations.Entities.User me) =>
        new(_keeper.Copies(me.Id), _keeper.Job(me.Id), me.HasPermission(PermissionKind.IsAdministrator) ? _keeper.Left() : []);

    private ActionResult<MarksJob> Begin(string copy, Func<Guid, string, bool> begin)
    {
        if (Me() is not { } me)
        {
            return Unauthorized();
        }

        if (begin(me.Id, copy))
        {
            _keeping.Begun(me.Id);
        }
        else if (_keeper.Job(me.Id) is not { Stage: "restoring" })
        {
            return NotFound();
        }

        // Asked again while one is being restored: how far that is.
        return _keeper.Job(me.Id)!;
    }

    private Jellyfin.Database.Implementations.Entities.User? Me() =>
        Guid.TryParse(User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value, out var id) ? _users.GetUserById(id) : null;
}
