using System.Globalization;
using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Tracks;

namespace Nitrate.Companion.Api;

/// <summary>One title's subtitle readings, for the apps to tell each track's kind.</summary>
/// <param name="ItemId">The title (dashless id).</param>
/// <param name="RuntimeMs">The running time measured against.</param>
/// <param name="Subtitles">Each subtitle track read.</param>
public record TrackFactsOut(string ItemId, long RuntimeMs, IReadOnlyList<SubtitleFacts> Subtitles);

/// <summary>What the admin sets for one language's household way.</summary>
/// <param name="Way">The way's name, or null to follow the household.</param>
public record HouseholdWayIn(string? Way);

/// <summary>A person's own most chosen way per original language, sent by their apps.</summary>
/// <param name="Ways">Language → way name.</param>
public record MyWaysIn(Dictionary<string, string>? Ways);

/// <summary>
/// Subtitle readings (from the nightly "Index spoken lines") and household ways of watching
/// (feature <c>tracks</c>): what each subtitle track holds, the admin's starting way per original
/// language, and how many people watch each language each way.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate")]
[Produces(MediaTypeNames.Application.Json)]
public class TracksController : ControllerBase
{
    /// <summary>At most this many titles per ask.</summary>
    public const int MaxIds = 200;

    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly TrackFactsStore _facts;
    private readonly HouseholdWays _ways;
    private readonly IUserManager _users;
    private readonly ILibraryManager _library;
    private readonly Nitrate.Companion.TrackFixes.TrackFixer? _fixer;

    /// <summary>Initializes a new instance of the <see cref="TracksController"/> class.</summary>
    public TracksController(TrackFactsStore facts, HouseholdWays ways, IUserManager users, ILibraryManager library, Nitrate.Companion.TrackFixes.TrackFixer? fixer = null)
    {
        _fixer = fixer;
        _facts = facts;
        _ways = ways;
        _users = users;
        _library = library;
    }

    /// <summary>[itemId]'s subtitle readings; 204 when not read yet, 404 for a title the caller can't see.</summary>
    [HttpGet("Tracks/{itemId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<TrackFactsOut> One([FromRoute] Guid itemId)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        var item = _library.GetItemById(itemId);
        if (item == null || !item.IsVisibleStandalone(user))
        {
            return NotFound();
        }

        return _facts.Get(itemId) is { } r ? Ok(Out(itemId, r)) : NoContent();
    }

    /// <summary>
    /// The stretches of [itemId]'s text subtitle track [index] spoken in another language, for smart
    /// subtitle styling (worked out from the subtitles the first time, then kept); 404 for a title the
    /// caller can't see or a track that isn't text.
    /// </summary>
    [HttpGet("Tracks/{itemId}/Lines/{index}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult<IReadOnlyList<Nitrate.Companion.TrackFixes.TrackFixer.LineSpanOut>>> Lines([FromRoute] Guid itemId, [FromRoute] int index, CancellationToken cancellationToken)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        var item = _library.GetItemById(itemId);
        if (item == null || !item.IsVisibleStandalone(user) || _fixer == null)
        {
            return NotFound();
        }

        try
        {
            return Ok(await _fixer.ForeignSpansAsync(itemId, index, cancellationToken).ConfigureAwait(false));
        }
        catch (Nitrate.Companion.TrackFixes.TrackFixException)
        {
            return NotFound();
        }
    }

    /// <summary>The readings of several titles (comma-separated <c>ids</c>, at most <see cref="MaxIds"/>): only those read and visible to the caller.</summary>
    [HttpGet("Tracks")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    public ActionResult<IReadOnlyList<TrackFactsOut>> Many([FromQuery] string? ids)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        var list = (ids ?? string.Empty).Split(',', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
            .Select(i => Guid.TryParse(i, out var g) ? g : Guid.Empty).Where(g => g != Guid.Empty).Distinct().ToList();
        if (list.Count > MaxIds)
        {
            return BadRequest($"At most {MaxIds} titles at once.");
        }

        var output = new List<TrackFactsOut>();
        foreach (var id in list)
        {
            if (_facts.Get(id) is { } r && _library.GetItemById(id) is { } item && item.IsVisibleStandalone(user))
            {
                output.Add(Out(id, r));
            }
        }

        return Ok(output);
    }

    /// <summary>The household's ways of watching: each language's admin way and counts of people (no names).</summary>
    [HttpGet("Ways")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    public ActionResult<HouseholdWaysOut> Ways()
    {
        if (Caller() is null)
        {
            return Unauthorized();
        }

        return Ok(_ways.All(id => _users.GetUserById(id) != null));
    }

    /// <summary>Sets (Way null: clears) the household's starting way for [language] ("*": every other language); admins only.</summary>
    [HttpPut("Ways/Household/{language}")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult SetHousehold([FromRoute] string language, [FromBody] HouseholdWayIn body)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        if (!user.HasPermission(PermissionKind.IsAdministrator))
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        return _ways.SetHousehold(language, body?.Way) ? NoContent() : BadRequest("Unknown language or way of watching.");
    }

    /// <summary>Keeps the caller's own most chosen way per original language, for the household's counts.</summary>
    [HttpPut("Ways/Mine")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public ActionResult SetMine([FromBody] MyWaysIn body)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        _ways.SetMine(user.Id, body?.Ways);
        return NoContent();
    }

    private static TrackFactsOut Out(Guid id, TrackFactsResult r) => new(id.ToString("N", CultureInfo.InvariantCulture), r.RuntimeMs, r.Subtitles);

    private Jellyfin.Database.Implementations.Entities.User? Caller()
    {
        var id = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        return Guid.TryParse(id, out var g) ? _users.GetUserById(g) : null;
    }
}
