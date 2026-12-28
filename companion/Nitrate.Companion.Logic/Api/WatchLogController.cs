using System.Net.Mime;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Partners;
using Nitrate.Companion.WatchLog;

namespace Nitrate.Companion.Api;

/// <summary>One line of the caller's log.</summary>
/// <param name="Entry">What happened.</param>
/// <param name="Title">The title's name ("The Bear S1:E4"); null once it has left the library.</param>
/// <param name="Groups">The groups it was for, by the names their members gave them (null for one without a name: its people are never named here, as a log is made to be passed on).</param>
/// <param name="Playlist">The playlist's name.</param>
public record WatchLogLine(WatchLogEntry Entry, string? Title, IReadOnlyList<string?>? Groups, string? Playlist);

/// <summary>The caller's own log of what changed their watched marks (<see cref="WatchLogBook"/>); nobody else's, whoever asks.</summary>
[ApiController]
[Authorize]
[Route("Nitrate/WatchLog")]
[Produces(MediaTypeNames.Application.Json)]
public class WatchLogController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly WatchLogBook _log;
    private readonly PartnerHub _partners;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="WatchLogController"/> class.</summary>
    public WatchLogController(WatchLogBook log, PartnerHub partners, ILibraryManager library, IUserManager users)
    {
        _log = log;
        _partners = partners;
        _library = library;
        _users = users;
    }

    /// <summary>The last [days] days, oldest first: the newest [limit] lines.</summary>
    [HttpGet]
    public ActionResult<IReadOnlyList<WatchLogLine>> Read([FromQuery] int days = 7, [FromQuery] int limit = 1000)
    {
        var claim = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        if (!Guid.TryParse(claim, out var me) || _users.GetUserById(me) is null)
        {
            return Unauthorized();
        }

        var entries = _log.Read(me, Math.Clamp(days, 1, WatchLogBook.KeepDays), Math.Clamp(limit, 1, WatchLogBook.KeepEach));
        var groups = entries.Any(e => e.GroupIds is not null) ? _partners.Groups(me).ToDictionary(g => g.Id, g => g.Name) : new();
        var names = new Dictionary<Guid, string?>();
        string? Name(Guid id) => names.TryGetValue(id, out var n) ? n : names[id] = _library.GetItemById(id) switch
        {
            Episode e => $"{e.SeriesName} S{e.ParentIndexNumber}:E{e.IndexNumber}",
            { } item => item.Name,
            _ => null,
        };
        return entries.Select(e => new WatchLogLine(
            e, Name(e.ItemId),
            e.GroupIds?.Select(g => groups.TryGetValue(g, out var n) && !string.IsNullOrWhiteSpace(n) ? n : null).ToList(),
            e.PlaylistId is { } p ? Name(p) : null)).ToList();
    }
}
