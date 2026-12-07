using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.TrackFixes;

namespace Nitrate.Companion.Api;

/// <summary>One track's new tags (null: leave as it is).</summary>
/// <param name="Index">The server's stream index.</param>
/// <param name="Default">The new default tag.</param>
/// <param name="Forced">The new forced tag.</param>
public record TagChangeIn(int Index, bool? Default, bool? Forced);

/// <summary>Tags to change in one title's file.</summary>
/// <param name="ItemId">The title.</param>
/// <param name="Changes">Each track's new tags.</param>
public record FixTagsIn(Guid ItemId, IReadOnlyList<TagChangeIn>? Changes);

/// <summary>A smart-styled script to save beside a title (Save as a track).</summary>
/// <param name="ItemId">The title.</param>
/// <param name="SourceIndex">The text subtitle track it was styled from (its language names the file).</param>
/// <param name="Script">The whole ASS script.</param>
public record SaveStyledIn(Guid ItemId, int SourceIndex, string? Script);

/// <summary>A track to make from a full one.</summary>
/// <param name="ItemId">The title.</param>
/// <param name="Kind">"forced": signs, songs and lines in another language for the audio (a Blu-ray picture track: its own forced subtitles).</param>
/// <param name="SourceIndex">The full subtitle track's stream index.</param>
/// <param name="PreviewId">A preview's id: the track is made from its lines.</param>
/// <param name="AudioIndex">The audio track the forced track goes with (null: the audio in the subtitles' language).</param>
/// <param name="LeaveOut">With a preview: the lines left out, by their places in the preview's list.</param>
public record MakeTrackIn(Guid ItemId, string? Kind, int SourceIndex, string? PreviewId = null, int? AudioIndex = null, IReadOnlyList<int>? LeaveOut = null);

/// <summary>Tracks to make for many titles at once: their ids, the kind, and the subtitles' language (null: any).</summary>
public record TrackBatchIn(IReadOnlyList<Guid>? ItemIds, string? Kind, string? Language);

/// <summary>Why a fix could not be made, in words for the admin.</summary>
/// <param name="Message">The reason.</param>
public record TrackFixProblem(string Message);

/// <summary>
/// Admin tools that change files (feature <c>trackfixes</c>): fix an MKV file's default and forced
/// tags in place, make a signs and songs or foreign-language lines track beside a video, list the
/// changes made and undo one. Admins only; a refusal answers 409 with the reason.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/TrackFixes")]
[Produces(MediaTypeNames.Application.Json)]
public class TrackFixesController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly TrackFixer _fixer;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="TrackFixesController"/> class.</summary>
    public TrackFixesController(TrackFixer fixer, IUserManager users)
    {
        _fixer = fixer;
        _users = users;
    }

    /// <summary>Every change made, newest first.</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<IReadOnlyList<TrackFixOut>> All() => Admin() is null ? StatusCode(StatusCodes.Status403Forbidden) : Ok(_fixer.Listed());

    /// <summary>Changes a title's MKV file's default and forced tags in place.</summary>
    [HttpPost("Tags")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<TrackFixOut>> FixTags([FromBody] FixTagsIn body, CancellationToken cancellationToken)
    {
        if (Admin() is not { } user)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        return await Run(() => _fixer.FixTagsAsync(user.Username, body.ItemId, (body.Changes ?? Array.Empty<TagChangeIn>()).Select(c => (c.Index, c.Default, c.Forced)).ToList(), cancellationToken)).ConfigureAwait(false);
    }

    /// <summary>Makes a signs and songs, or foreign-language lines, track from a full one, beside the video.</summary>
    [HttpPost("Track")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<TrackFixOut>> MakeTrack([FromBody] MakeTrackIn body, CancellationToken cancellationToken)
    {
        if (Admin() is not { } user)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        // Not tied to the request: listening to the audio can take minutes, and a track the admin
        // walked away from is still made (it shows under Changes made to files). Bounded on its own.
        _ = cancellationToken;
        using var limit = new CancellationTokenSource(TrackFixer.MakeTrackLimit);
        return await Run(() => _fixer.MakeTrackAsync(user.Username, body.ItemId, body.Kind ?? string.Empty, body.SourceIndex, limit.Token, body.PreviewId, body.AudioIndex, body.LeaveOut?.ToHashSet())).ConfigureAwait(false);
    }

    /// <summary>Starts making a kind of track for many titles (a season), one at a time on the server; 409 while another batch runs.</summary>
    [HttpPost("Batch")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<TrackBatchOut>> StartBatch([FromBody] TrackBatchIn body)
    {
        if (Admin() is not { } user)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        var items = (body?.ItemIds ?? Array.Empty<Guid>()).Distinct().Take(500).ToList();
        return await Run(() => Task.FromResult(_fixer.StartBatch(user.Username, items, body?.Kind ?? string.Empty, body?.Language))).ConfigureAwait(false);
    }

    /// <summary>How the last batch is going (204 when none was started).</summary>
    [HttpGet("Batch")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<TrackBatchOut> Batch()
    {
        if (Admin() is null)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        return _fixer.Batch() is { } batch ? Ok(batch) : NoContent();
    }

    /// <summary>Saves an app's smart-styled script beside the title as a new subtitle file (Save as a track).</summary>
    [HttpPost("Styled")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<TrackFixOut>> SaveStyled([FromBody] SaveStyledIn body)
    {
        if (Admin() is not { } user)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        return await Run(() => _fixer.SaveStyledAsync(user.Username, body.ItemId, body.SourceIndex, body.Script ?? string.Empty)).ConfigureAwait(false);
    }

    /// <summary>The lines a track would have, nothing written: its id then makes the track from them (Track with PreviewId).</summary>
    [HttpPost("Track/Preview")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<TrackPreviewOut>> PreviewTrack([FromBody] MakeTrackIn body, CancellationToken cancellationToken)
    {
        if (Admin() is null)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        // As making one: listening takes minutes and isn't stopped when the app stops waiting.
        _ = cancellationToken;
        using var limit = new CancellationTokenSource(TrackFixer.MakeTrackLimit);
        return await Run(() => _fixer.PreviewTrackAsync(body.ItemId, body.Kind ?? string.Empty, body.SourceIndex, limit.Token, body.AudioIndex)).ConfigureAwait(false);
    }

    /// <summary>Undoes a change: the tags put back, or the made track removed.</summary>
    [HttpPost("{id}/Undo")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<TrackFixOut>> Undo([FromRoute] string id, CancellationToken cancellationToken)
    {
        if (Admin() is not { } user)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        return await Run(() => _fixer.UndoAsync(user.Username, id, cancellationToken)).ConfigureAwait(false);
    }

    private async Task<ActionResult<T>> Run<T>(Func<Task<T>> fix)
    {
        try
        {
            return Ok(await fix().ConfigureAwait(false));
        }
        catch (TrackFixException e)
        {
            return StatusCode(StatusCodes.Status409Conflict, new TrackFixProblem(e.Message));
        }
    }

    private Jellyfin.Database.Implementations.Entities.User? Admin()
    {
        var id = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        var user = Guid.TryParse(id, out var g) ? _users.GetUserById(g) : null;
        return user != null && user.HasPermission(PermissionKind.IsAdministrator) ? user : null;
    }
}
