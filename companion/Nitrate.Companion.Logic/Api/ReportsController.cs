using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Reports;

namespace Nitrate.Companion.Api;

/// <summary>
/// Problem reports: every signed-in person's device sends one from a single button; only admins
/// list, read and forget them. Nothing here is sent anywhere but this server.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/Reports")]
[Produces(MediaTypeNames.Application.Json)]
public class ReportsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly ReportHub _reports;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="ReportsController"/> class.</summary>
    public ReportsController(ReportHub reports, IUserManager users)
    {
        _reports = reports;
        _users = users;
    }

    /// <summary>Keeps a report from the caller's device; the number it's kept under.</summary>
    [HttpPost]
    [RequestSizeLimit(8 * 1024 * 1024)]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    public ActionResult<ReportNumber> Send([FromBody] ReportPost post)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        try
        {
            var address = HttpContext.Connection.RemoteIpAddress is { } ip ? (ip.IsIPv4MappedToIPv6 ? ip.MapToIPv4() : ip).ToString() : null;
            return Ok(new ReportNumber(_reports.Keep(user.Id, user.Username, address, post)));
        }
        catch (ReportException e)
        {
            return BadRequest(e.Said.Body);
        }
    }

    /// <summary>Every kept report, newest first (admins).</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<IReadOnlyList<ReportSummary>> All()
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        return user.HasPermission(PermissionKind.IsAdministrator) ? Ok(_reports.All()) : StatusCode(StatusCodes.Status403Forbidden);
    }

    /// <summary>One report whole, marked read (admins).</summary>
    [HttpGet("{number}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<FiledReport> Open([FromRoute] string number)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        if (!user.HasPermission(PermissionKind.IsAdministrator))
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        return _reports.Open(number) is { } report ? Ok(report) : NotFound();
    }

    /// <summary>Forgets one report (admins).</summary>
    [HttpDelete("{number}")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult Forget([FromRoute] string number)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        if (!user.HasPermission(PermissionKind.IsAdministrator))
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        return _reports.Forget(number) ? NoContent() : NotFound();
    }

    private Jellyfin.Database.Implementations.Entities.User? Caller()
    {
        var claim = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        return Guid.TryParse(claim, out var id) ? _users.GetUserById(id) : null;
    }
}
