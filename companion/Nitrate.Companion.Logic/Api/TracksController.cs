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
/// <param name="Made">The subtitle tracks Nitrate made, by stream index.</param>
public record TrackFactsOut(string ItemId, long RuntimeMs, IReadOnlyList<SubtitleFacts> Subtitles, IReadOnlyList<Nitrate.Companion.TrackFixes.MadeTrackOut>? Made = null);

/// <summary>A text subtitle track's lines as smart styling draws them.</summary>
/// <param name="Spans">Stretches by kind: "foreign" (another language spoken) and "lowtext" (writing low in the picture, where subtitles go).</param>
/// <param name="Signs">Sign lines placed on their sign in the picture.</param>
/// <param name="PictureRead">Whether the picture has been read for signs and low writing (false: being read now; ask again in a few minutes).</param>
/// <param name="Cuts">The scene cuts (ms), for timing lines to them.</param>
/// <param name="CutsRead">Whether the cuts have been read (they take longest, read after the rest).</param>
public record SmartLinesOut(IReadOnlyList<Nitrate.Companion.TrackFixes.TrackFixer.LineSpanOut> Spans, IReadOnlyList<Nitrate.Companion.TrackFixes.SignPlaceOut> Signs, bool PictureRead, IReadOnlyList<long> Cuts, bool CutsRead);

/// <summary>A person's own subtitle looks per show, sent by their apps.</summary>
/// <param name="Looks">Show (or film) id → its look and colour.</param>
public record MyLooksIn(Dictionary<string, MyLookIn>? Looks);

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
    private readonly Nitrate.Companion.TrackFixes.PictureLines? _pictures;
    private readonly HouseholdLooks? _looks;

    /// <summary>Initializes a new instance of the <see cref="TracksController"/> class.</summary>
    public TracksController(TrackFactsStore facts, HouseholdWays ways, IUserManager users, ILibraryManager library, Nitrate.Companion.TrackFixes.TrackFixer? fixer = null, Nitrate.Companion.TrackFixes.PictureLines? pictures = null, HouseholdLooks? looks = null)
    {
        _looks = looks;
        _fixer = fixer;
        _pictures = pictures;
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

        // Tracks Nitrate made are named even before the file is read (a track just made is read that night).
        var made = _fixer?.MadeIn(itemId) ?? Array.Empty<Nitrate.Companion.TrackFixes.MadeTrackOut>();
        // Readings of an earlier set of streams (a track made or removed since) would name the wrong tracks.
        var kept = _facts.Get(itemId);
        if (kept is { } r && (_fixer == null || _fixer.FactsCurrent(itemId, r)))
        {
            return Ok(Out(itemId, r) with { Made = made });
        }

        // Not read yet (or read before its tracks changed): read now, so the next ask has it.
        _fixer?.ReadSoon(itemId);
        return made.Count > 0 ? Ok(new TrackFactsOut(itemId.ToString("N", CultureInfo.InvariantCulture), 0, Array.Empty<SubtitleFacts>(), made)) : NoContent();
    }

    /// <summary>
    /// [itemId]'s text subtitle track [index] as smart subtitle styling draws it: the stretches spoken
    /// in another language (from the subtitles, the first time, then kept), when writing sits low in the
    /// picture, and where each sign line's sign is. The picture is read once, in the background, the
    /// first time it's asked for (PictureRead false until then). 404 for a title the caller can't see
    /// or a track that isn't text.
    /// </summary>
    [HttpGet("Tracks/{itemId}/Lines/{index}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public async Task<ActionResult<SmartLinesOut>> Lines([FromRoute] Guid itemId, [FromRoute] int index, CancellationToken cancellationToken)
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

        IReadOnlyList<Nitrate.Companion.TrackFixes.TrackFixer.LineSpanOut> foreign;
        try
        {
            foreign = await _fixer.ForeignSpansAsync(itemId, index, cancellationToken).ConfigureAwait(false);
        }
        catch (Nitrate.Companion.TrackFixes.TrackFixException)
        {
            return NotFound();
        }

        IReadOnlyList<Nitrate.Companion.TrackFixes.SignPlaceOut>? signs = null;
        IReadOnlyList<(long StartMs, long EndMs)>? low = null;
        IReadOnlyList<long>? cuts = null;
        if (_pictures != null)
        {
            (signs, low, cuts) = _pictures.Kept(itemId, index);
        }

        var read = _pictures == null || (signs != null && low != null);
        var cutsRead = _pictures == null || cuts != null;
        if (!read || !cutsRead)
        {
            _pictures!.Ask(itemId, index);
        }

        var spans = foreign.Concat((low ?? Array.Empty<(long, long)>()).Select(s => new Nitrate.Companion.TrackFixes.TrackFixer.LineSpanOut(s.Item1, s.Item2, "lowtext"))).ToList();
        return Ok(new SmartLinesOut(spans, signs ?? Array.Empty<Nitrate.Companion.TrackFixes.SignPlaceOut>(), read, cuts ?? Array.Empty<long>(), cutsRead));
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
            if (_facts.Get(id) is { } r && _library.GetItemById(id) is { } item && item.IsVisibleStandalone(user) && (_fixer == null || _fixer.FactsCurrent(id, r)))
            {
                output.Add(Out(id, r) with { Made = _fixer?.MadeIn(id) });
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

    /// <summary>
    /// The household's subtitle look for a show (or film) the caller can see: the look and colour most
    /// chosen by the people who picked one, and how many did (counts only, never who); 404 otherwise.
    /// </summary>
    [HttpGet("Looks/{showId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<HouseholdLookOut> Look([FromRoute] Guid showId)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        var item = _library.GetItemById(showId);
        if (item == null || !item.IsVisibleStandalone(user) || _looks == null)
        {
            return NotFound();
        }

        return Ok(_looks.For(showId, id => _users.GetUserById(id) != null));
    }

    /// <summary>Keeps the caller's own subtitle looks per show, for the household's.</summary>
    [HttpPut("Looks/Mine")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public ActionResult SetMyLooks([FromBody] MyLooksIn body)
    {
        if (Caller() is not { } user)
        {
            return Unauthorized();
        }

        _looks?.SetMine(user.Id, body?.Looks);
        return NoContent();
    }

    private static TrackFactsOut Out(Guid id, TrackFactsResult r) => new(id.ToString("N", CultureInfo.InvariantCulture), r.RuntimeMs, r.Subtitles);

    private Jellyfin.Database.Implementations.Entities.User? Caller()
    {
        var id = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        return Guid.TryParse(id, out var g) ? _users.GetUserById(g) : null;
    }
}
