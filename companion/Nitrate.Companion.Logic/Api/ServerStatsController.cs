using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Entities;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Dto;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Insights;
using Nitrate.Companion.Space;

namespace Nitrate.Companion.Api;

/// <summary>
/// Server stats (admins, feature <c>serverstats</c>): what the whole server watched, as totals.
/// Nobody is named, nor any title only one person watched.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/ServerStats")]
[Produces(MediaTypeNames.Application.Json)]
public class ServerStatsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private const int AtOnce = 500;
    private readonly PeopleRecords _records;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly SpaceKeeper _space;
    private readonly TimeProvider _time;

    /// <summary>Initializes a new instance of the <see cref="ServerStatsController"/> class.</summary>
    public ServerStatsController(PeopleRecords records, ILibraryManager library, IUserManager users, SpaceKeeper space, TimeProvider time)
    {
        _records = records;
        _library = library;
        _users = users;
        _space = space;
        _time = time;
    }

    /// <summary>The last <paramref name="days"/> days (0: since the record began), by days and hours <paramref name="offsetMinutes"/> east of UTC.</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public async Task<ActionResult<ServerStats>> Get([FromQuery] int days = 30, [FromQuery] int offsetMinutes = 0, CancellationToken cancellationToken = default) =>
        Admin() is not null
            ? Ok(await Task.Run(() => Build(Math.Clamp(days, 0, 3_660), Math.Clamp(offsetMinutes, -14 * 60, 14 * 60) * 60_000L), cancellationToken).ConfigureAwait(false))
            : StatusCode(StatusCodes.Status403Forbidden);

    /// <summary>How much of each library and genre gets watched, what became of new titles, and the shows people stopped watching (feature <c>libraryuse</c>).</summary>
    [HttpGet("Library")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public async Task<ActionResult<LibraryUse>> Library(CancellationToken cancellationToken = default) =>
        Admin() is { } user
            ? Ok(await Task.Run(() => BuildUse(user), cancellationToken).ConfigureAwait(false))
            : StatusCode(StatusCodes.Status403Forbidden);

    /// <summary>How plays were sent over the last <paramref name="days"/> days, and why the server converted (feature <c>playbackstats</c>).</summary>
    [HttpGet("Playback")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<PlaybackStats> Playback([FromQuery] int days = 30, [FromQuery] int offsetMinutes = 0)
    {
        if (Admin() is null)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        var now = _time.GetUtcNow().ToUnixTimeMilliseconds();
        var (back, offset) = (Math.Clamp(days, 0, 3_660), Math.Clamp(offsetMinutes, -14 * 60, 14 * 60) * 60_000L);
        return Ok(PlaybackStatsBuilder.Build(_records.Plays(back == 0 ? 0 : ServerStatsBuilder.From(now, back, offset), now + 1), _records.FirstPlay(), now, back, offset));
    }

    private LibraryUse BuildUse(User user)
    {
        var now = _time.GetUtcNow().ToUnixTimeMilliseconds();
        var (libraries, watches) = _space.Everything(user);
        return LibraryUseBuilder.Build(libraries, watches, _records.EveryonesSittings(0, now + 1), _records.FirstSitting(), now);
    }

    private ServerStats Build(int days, long offsetMs)
    {
        var now = _time.GetUtcNow().ToUnixTimeMilliseconds();
        // Twice as far back, for the comparison.
        var from = days == 0 ? 0 : ServerStatsBuilder.From(now, days * 2, offsetMs);
        return ServerStatsBuilder.Build(_records.EveryonesSittings(from, now + 1), _records.FirstSitting(), now, days, offsetMs, SeriesOf);
    }

    private Dictionary<Guid, Guid> SeriesOf(IReadOnlyCollection<Guid> episodes) =>
        episodes.Chunk(AtOnce)
            .SelectMany(ids => _library.GetItemList(new InternalItemsQuery { ItemIds = ids, IncludeItemTypes = new[] { BaseItemKind.Episode }, DtoOptions = new DtoOptions(false) { EnableImages = false } }))
            .OfType<Episode>()
            .Where(e => e.SeriesId != Guid.Empty)
            .DistinctBy(e => e.Id)
            .ToDictionary(e => e.Id, e => e.SeriesId);

    private User? Admin() =>
        Guid.TryParse(base.User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value, out var id)
        && _users.GetUserById(id) is { } user && user.HasPermission(PermissionKind.IsAdministrator) ? user : null;
}
