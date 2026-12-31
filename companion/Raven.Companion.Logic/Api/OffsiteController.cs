using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Session;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Raven.Companion.Offsite;

namespace Raven.Companion.Api;

/// <summary>Sets the off-site backup up.</summary>
public record OffsiteConnect(string? Repository, string? Token, string? Passphrase);

/// <summary>Opens a backup.</summary>
public record OffsiteOpen(string? Passphrase);

/// <summary>Restores the opened one, with everyone's watchlists and settings or without.</summary>
public record OffsiteRestore(bool Settings);

/// <summary>
/// The encrypted off-site backup in the admin's private GitHub repository (feature <c>offsite</c>). Admins
/// only; the token and passphrase come in and never go out.
/// </summary>
[ApiController]
[Authorize]
[Route("Raven/Offsite")]
[Produces(MediaTypeNames.Application.Json)]
public class OffsiteController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly OffsiteKeeper _keeper;
    private readonly OffsiteKeeping _keeping;
    private readonly IUserManager _users;
    private readonly ISessionManager _sessions;
    private readonly ISystemManager _system;

    /// <summary>Initializes a new instance of the <see cref="OffsiteController"/> class.</summary>
    public OffsiteController(OffsiteKeeper keeper, OffsiteKeeping keeping, IUserManager users, ISessionManager sessions, ISystemManager system)
    {
        _keeper = keeper;
        _keeping = keeping;
        _users = users;
        _sessions = sessions;
        _system = system;
    }

    /// <summary>Where it stands.</summary>
    [HttpGet]
    public Task<ActionResult<OffsiteStatus>> Status() => Run(() => Task.CompletedTask);

    /// <summary>Sets it up; the first backup begins at once, unless there are some already.</summary>
    [HttpPost("Connect")]
    public Task<ActionResult<OffsiteStatus>> Connect([FromBody] OffsiteConnect body, CancellationToken cancellationToken) => Run(async () =>
    {
        await _keeper.Connect(body.Repository ?? string.Empty, body.Token ?? string.Empty, body.Passphrase ?? string.Empty, cancellationToken).ConfigureAwait(false);
        if (_keeper.IsDue())
        {
            _keeping.BackUp();
        }
    });

    /// <summary>Turns it off; the backups on GitHub stay.</summary>
    [HttpPost("Disconnect")]
    public Task<ActionResult<OffsiteStatus>> Disconnect() => Run(() =>
    {
        _keeper.Disconnect();
        return Task.CompletedTask;
    });

    /// <summary>Makes a backup now.</summary>
    [HttpPost("BackUp")]
    public Task<ActionResult<OffsiteStatus>> BackUp() => Run(() =>
    {
        _keeping.BackUp();
        return Task.CompletedTask;
    });

    /// <summary>The backups on GitHub, newest first.</summary>
    [HttpGet("Files")]
    public async Task<ActionResult<IReadOnlyList<OffsiteFile>>> Files(CancellationToken cancellationToken)
    {
        if (Refused() is { } refused)
        {
            return refused;
        }

        try
        {
            return Ok(await _keeper.List(cancellationToken).ConfigureAwait(false));
        }
        catch (SaidException e)
        {
            return Conflict(e.Said.Body);
        }
    }

    /// <summary>Downloads and opens a backup, to be restored.</summary>
    [HttpPost("Files/{file}/Open")]
    public Task<ActionResult<OffsiteStatus>> Open([FromRoute] long file, [FromBody] OffsiteOpen body) => Run(() =>
    {
        _keeping.Open(file, body.Passphrase ?? string.Empty);
        return Task.CompletedTask;
    });

    /// <summary>Restores the opened backup, as the server next restarts.</summary>
    [HttpPost("Restore")]
    public Task<ActionResult<OffsiteStatus>> Restore([FromBody] OffsiteRestore body) => Run(() =>
    {
        _keeper.Restore(body.Settings);
        return Task.CompletedTask;
    });

    /// <summary>Lets go of the opened backup, or of a restore that waits for the restart.</summary>
    [HttpPost("Discard")]
    public Task<ActionResult<OffsiteStatus>> Discard() => Run(() =>
    {
        _keeper.Discard();
        return Task.CompletedTask;
    });

    /// <summary>Restarts the server for a restore that waits for it.</summary>
    [HttpPost("Restart")]
    public Task<ActionResult<OffsiteStatus>> Restart() => Run(() =>
    {
        if (!_keeper.Status().RestartNeeded)
        {
            throw new SaidException(Said.It("offsite_open_first", "Open the backup again first."));
        }

        if (_sessions.Sessions.Any(s => s.NowPlayingItem is not null))
        {
            throw new SaidException(Said.It("update_something_playing", "Something is playing; restarting now would stop it."));
        }

        _system.Restart();
        return Task.CompletedTask;
    });

    private async Task<ActionResult<OffsiteStatus>> Run(Func<Task> what)
    {
        if (Refused() is { } refused)
        {
            return refused;
        }

        try
        {
            await what().ConfigureAwait(false);
            return _keeper.Status();
        }
        catch (SaidException e)
        {
            return Conflict(e.Said.Body);
        }
    }

    private ActionResult? Refused()
    {
        var user = Guid.TryParse(User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value, out var id) ? _users.GetUserById(id) : null;
        return user is null ? Unauthorized() : user.HasPermission(PermissionKind.IsAdministrator) ? null : StatusCode(StatusCodes.Status403Forbidden);
    }
}
