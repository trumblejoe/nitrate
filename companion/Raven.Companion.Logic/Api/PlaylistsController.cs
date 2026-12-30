using System.Net.Mime;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Raven.Companion.Partners;
using Raven.Companion.Playlists;

namespace Raven.Companion.Api;

/// <summary>A playlist's own record as an app sends it (started from the person's own progress, or entries marked in it).</summary>
/// <param name="Watched">Entries watched in it.</param>
/// <param name="Resume">Where each started entry left off, ms.</param>
/// <param name="LastId">The entry last played from it.</param>
/// <param name="LastAtMs">When, epoch ms.</param>
/// <param name="StartYear">The year its broadcast schedule starts in for them (null: they no longer follow it).</param>
public record PlaylistRecordPut(IReadOnlyList<Guid>? Watched, Dictionary<Guid, long>? Resume, Guid? LastId, long LastAtMs, int? StartYear = null);

/// <summary>A title on a broadcast schedule; days are counted from 1 January 1970.</summary>
public record BroadcastPartOut(Guid Id, int Day, int? Aired);

/// <summary>The broadcast schedule of a playlist or show from a start year on: whether it has one to follow, and what the caller can watch of it in the order it comes round.</summary>
public record BroadcastOut(bool Suits, IReadOnlyList<BroadcastPartOut> Parts);

/// <summary>A playback that's a sitting of a playlist, said as it starts.</summary>
/// <param name="ItemId">What's playing.</param>
/// <param name="PlaylistId">The playlist it's played from; null: the caller's own after all.</param>
/// <param name="Before">The caller's own state for it from before.</param>
/// <param name="Broadcast">Watched on the playlist's broadcast schedule, rather than at their own pace.</param>
/// <param name="Rewatch">Watched in the caller's rewatch of a show: <paramref name="PlaylistId"/> is the show.</param>
/// <param name="List">Watched from this watchlist of the caller's: <paramref name="PlaylistId"/> is the title on it.</param>
public record PlaylistSittingPost(Guid ItemId, Guid? PlaylistId, OwnState? Before, bool Broadcast = false, bool Rewatch = false, string? List = null);

/// <summary>
/// Each person's playlist records (see <see cref="PlaylistRecordBook"/>) and their playlist sittings
/// (<see cref="PlaylistSittings"/>); only ever the caller's own.
/// </summary>
[ApiController]
[Authorize]
[Route("Raven/Playlists")]
[Produces(MediaTypeNames.Application.Json)]
public class PlaylistsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly PlaylistRecordBook _book;
    private readonly PlaylistSittings _sittings;
    private readonly BroadcastSchedules _broadcasts;
    private readonly IUserManager _users;
    private readonly Raven.Companion.Watched.WatchedQueue _watched;
    private readonly TimeProvider _time;
    private readonly Raven.Companion.Changes.ChangeCounters _changes;

    /// <summary>Initializes a new instance of the <see cref="PlaylistsController"/> class.</summary>
    public PlaylistsController(PlaylistRecordBook book, PlaylistSittings sittings, BroadcastSchedules broadcasts, IUserManager users, Raven.Companion.Watched.WatchedQueue watched, TimeProvider time, Raven.Companion.Changes.ChangeCounters changes)
    {
        _changes = changes;
        _watched = watched;
        _time = time;
        _book = book;
        _sittings = sittings;
        _broadcasts = broadcasts;
        _users = users;
    }

    /// <summary>Every one of the caller's playlist records, most recently sat in last.</summary>
    [HttpGet("Records")]
    public ActionResult<IReadOnlyList<PlaylistRecord>> Records() => Me() is { } me ? Ok(_book.All(me)) : Unauthorized();

    /// <summary>The caller's record of one playlist: at their own pace, or (<paramref name="broadcast"/>) on its broadcast schedule; or of their <paramref name="rewatch"/> of a show, or of a title on their watchlist <paramref name="list"/>.</summary>
    [HttpGet("Records/{id}")]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<PlaylistRecord> Record([FromRoute] Guid id, [FromQuery] bool broadcast = false, [FromQuery] bool rewatch = false, [FromQuery] string? list = null) =>
        Me() is not { } me ? Unauthorized() : _book.Get(me, id, broadcast, rewatch, list) is { } r ? r : NotFound();

    /// <summary>
    /// Keeps the caller's record of one playlist (at their own pace, or on its broadcast schedule), or of their rewatch of a show or a title on one of their watchlists (its first starts it), and gives back what's kept.
    /// </summary>
    [HttpPut("Records/{id}")]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    public ActionResult<PlaylistRecord> Put([FromRoute] Guid id, [FromBody] PlaylistRecordPut body, [FromQuery] bool broadcast = false, [FromQuery] bool rewatch = false, [FromQuery] string? list = null)
    {
        if (Me() is not { } me)
        {
            return Unauthorized();
        }

        try
        {
            var kept = _book.Put(me, new PlaylistRecord(id, body.Watched ?? Array.Empty<Guid>(), body.Resume ?? new Dictionary<Guid, long>(), body.LastId, body.LastAtMs, body.StartYear, broadcast && !rewatch && list is null, rewatch && list is null, list));

            // Jellyfin's own watch state didn't change, but "Continue your playlists" has to be made again, on every device.
            _changes.WatchChanged(me);
            return kept;
        }
        catch (ArgumentException e)
        {
            return BadRequest(Said.It("request_not_valid", "The request is not valid: " + e.Message, e.Message).Body);
        }
    }

    /// <summary>Stops the caller's rewatch of a show, or lets go of a title's place on their watchlist <paramref name="list"/>: its progress goes, their own watched state was never part of it.</summary>
    [HttpDelete("Records/{id}")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult EndRecord([FromRoute] Guid id, [FromQuery] bool rewatch = false, [FromQuery] string? list = null)
    {
        if (Me() is not { } me)
        {
            return Unauthorized();
        }

        // Only a rewatch or a watchlist's title ends; a playlist's record is always there.
        if ((!rewatch && list is null) || !_book.End(me, id, list))
        {
            return NotFound();
        }

        _changes.WatchChanged(me);
        return NoContent();
    }

    /// <summary>The broadcast schedule of a playlist, collection or show as the caller can watch it, starting in <paramref name="year"/>.</summary>
    [HttpGet("{id}/Broadcast")]
    public ActionResult<BroadcastOut> Broadcast([FromRoute] Guid id, [FromQuery] int year)
    {
        if (Me() is not { } me)
        {
            return Unauthorized();
        }

        var parts = _broadcasts.Parts(id, Math.Clamp(year, BroadcastSchedules.FirstYear, BroadcastSchedules.LastYear), me);
        return new BroadcastOut(parts.Count > 0 && _broadcasts.Suits(id), parts.Select(p => new BroadcastPartOut(p.Id, Epoch(p.Day), p.Aired is { } a ? Epoch(a) : null)).ToList());
    }

    private static int Epoch(DateOnly day) => day.DayNumber - new DateOnly(1970, 1, 1).DayNumber;

    /// <summary>
    /// A playback the caller is watching as a sitting of a playlist (said as it starts): when it stops, the
    /// playlist's record moves on and the caller's own watched state, resume point, play count and
    /// last-played date for it are put back as they were. No playlist: it's their own after all.
    /// </summary>
    [HttpPost("Sitting")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    public ActionResult Sitting([FromBody] PlaylistSittingPost body)
    {
        if (Me() is not { } me)
        {
            return Unauthorized();
        }

        if (body.PlaylistId is not { } playlist || playlist == Guid.Empty)
        {
            _sittings.NotInPlaylist(me, body.ItemId);
            return NoContent();
        }

        if (body.Before is null)
        {
            return BadRequest(Said.It("partner_own_state_before_playback_required", "Your own state from before the playback is required.").Body);
        }

        if (body.List is { } list && !PlaylistRecordBook.IsList(list))
        {
            return BadRequest(Said.It("request_not_valid", "The request is not valid: " + "Not a watchlist", "Not a watchlist").Body);
        }

        // A Watched/Unwatched still waiting is saved first, and is what's put back afterwards.
        var before = _watched.SaveNow(me, body.ItemId) is { } pressed ? pressed.Over(body.Before, _time.GetUtcNow().ToUnixTimeMilliseconds()) : body.Before;
        _sittings.Playing(me, body.ItemId, playlist, before, body.Broadcast && !body.Rewatch && body.List is null, body.Rewatch && body.List is null, body.List);
        return NoContent();
    }

    private Guid? Me()
    {
        var claim = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        return Guid.TryParse(claim, out var id) && _users.GetUserById(id) is not null ? id : null;
    }
}
