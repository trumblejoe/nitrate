using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Scanning;

namespace Nitrate.Companion.Api;

/// <summary>The nightly tasks' recent log lines, for the settings page's Activity tab (administrators).</summary>
[ApiController]
[Authorize]
[Route("Nitrate/Tasks")]
[Produces(MediaTypeNames.Application.Json)]
public class TasksController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="TasksController"/> class.</summary>
    public TasksController(IUserManager users)
    {
        _users = users;
    }

    /// <summary>The last lines the Companion's tasks logged (started, each title, finished), newest first.</summary>
    [HttpGet("Log")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<IReadOnlyList<TaskLogLine>> Log()
    {
        var id = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        var user = Guid.TryParse(id, out var g) ? _users.GetUserById(g) : null;
        if (user == null)
        {
            return Unauthorized();
        }

        return user.HasPermission(PermissionKind.IsAdministrator) ? Ok(TaskLog.Recent()) : StatusCode(StatusCodes.Status403Forbidden);
    }
}
