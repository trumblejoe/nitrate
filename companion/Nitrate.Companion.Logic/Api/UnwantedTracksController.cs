using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Unwanted;

namespace Nitrate.Companion.Api;

/// <summary>The rules, with what is kept beneath them.</summary>
/// <param name="Audio">Audio languages to keep.</param>
/// <param name="Subtitles">Subtitle languages to keep.</param>
/// <param name="KeepCommentary">Commentary in a kept language is kept.</param>
/// <param name="KeepSdh">Subtitles for the hearing-impaired in a kept language are kept.</param>
/// <param name="AllAudio">No audio goes for its language.</param>
/// <param name="AllSubtitles">No subtitles go for their language.</param>
/// <param name="Always">The server's own language, kept whatever the rules say (each title's original language is too); empty when it isn't set, and then nothing would be removed.</param>
public record TrackRulesOut(IReadOnlyList<string> Audio, IReadOnlyList<string> Subtitles, bool KeepCommentary, bool KeepSdh, bool AllAudio, bool AllSubtitles, IReadOnlyList<string> Always);

/// <summary>What to look at in a dry run.</summary>
/// <param name="ParentId">The library, or one film, show or season.</param>
/// <param name="Newest">Only this many of its titles, the latest added; null for all of them.</param>
public record DryRunIn(Guid ParentId, int? Newest = null);

/// <summary>What to remove: what a dry run listed.</summary>
/// <param name="StartedAt">When that dry run started, so only what was shown is removed.</param>
/// <param name="ItemId">Only from this title's file; null for every file it said would change.</param>
public record RemoveIn(long StartedAt, Guid? ItemId = null);

/// <summary>Removing: the one going or the last one, and the files changed.</summary>
/// <param name="Run">The one going, or the last since the server started; null when there was none.</param>
/// <param name="Changed">The files changed, the latest first.</param>
/// <param name="Space">How much room it may take.</param>
/// <param name="KeptBytes">The size of everything kept for undoing.</param>
public record RemovalsOut(RemovalRun? Run, IReadOnlyList<RemovalOut> Changed, SpaceRules Space, long KeptBytes);

/// <summary>A file that had tracks removed.</summary>
/// <param name="Id">The removal.</param>
/// <param name="ItemId">The title.</param>
/// <param name="Name">The film's name, or the show's.</param>
/// <param name="Year">A film's year.</param>
/// <param name="Season">An episode's season.</param>
/// <param name="Episode">An episode's number.</param>
/// <param name="By">Who asked for it.</param>
/// <param name="At">When.</param>
/// <param name="Tracks">The tracks removed.</param>
/// <param name="FreedBytes">How much smaller the file is.</param>
/// <param name="KeptUntil">When what was removed is deleted.</param>
/// <param name="State">"kept" (it can be undone), "undone" or "deleted".</param>
public record RemovalOut(string Id, Guid ItemId, string Name, int? Year, int? Season, int? Episode, string By, long At, IReadOnlyList<FileTrack> Tracks, long FreedBytes, long KeptUntil, string State);

/// <summary>A dry run as the apps show it: how far it has got, its totals and one page of its files.</summary>
/// <param name="Running">Still going.</param>
/// <param name="Stopped">Ended before every file was looked at.</param>
/// <param name="ParentId">The library looked at.</param>
/// <param name="Newest">Only this many of its titles, the latest added; null for all of them.</param>
/// <param name="RulesChanged">The rules have changed since it started.</param>
/// <param name="StartedAt">When it started.</param>
/// <param name="Total">Titles to look at.</param>
/// <param name="Done">Titles looked at.</param>
/// <param name="Counts">Files by state.</param>
/// <param name="Files">The files asked for (none while it is going).</param>
public record DryRunOut(bool Running, bool Stopped, Guid ParentId, int? Newest, bool RulesChanged, long StartedAt, int Total, int Done, DryRunCounts Counts, IReadOnlyList<FilePlan> Files);

/// <summary>
/// Unwanted tracks (admins, feature <c>unwantedtracks</c>): the rules for which tracks to keep, what
/// they would do to one title, and a dry run over a library, and removing what a finished dry run listed (<see cref="TrackRemover"/>). A
/// refusal answers 409 with the reason.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/UnwantedTracks")]
[Produces(MediaTypeNames.Application.Json)]
[ProducesResponseType(StatusCodes.Status200OK)]
[ProducesResponseType(StatusCodes.Status403Forbidden)]
public class UnwantedTracksController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private const int MostFiles = 200;
    private readonly UnwantedTracks _tracks;
    private readonly TrackRemover _remover;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="UnwantedTracksController"/> class.</summary>
    public UnwantedTracksController(UnwantedTracks tracks, TrackRemover remover, IUserManager users)
    {
        _tracks = tracks;
        _remover = remover;
        _users = users;
    }

    /// <summary>The rules.</summary>
    [HttpGet("Rules")]
    public ActionResult<TrackRulesOut> Rules() => Admin() is null ? StatusCode(StatusCodes.Status403Forbidden) : Ok(Out(_tracks.Rules));

    /// <summary>Saves the rules.</summary>
    [HttpPut("Rules")]
    public ActionResult<TrackRulesOut> SaveRules([FromBody] TrackRules rules) => Admin() is null ? StatusCode(StatusCodes.Status403Forbidden) : Ok(Out(_tracks.Save(rules)));

    /// <summary>What the rules would do to each file of a film, an episode or a season.</summary>
    [HttpGet("Preview/{itemId}")]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<IReadOnlyList<FilePlan>>> Preview([FromRoute] Guid itemId)
    {
        if (Admin() is not { } user)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        try
        {
            return Ok(await Task.Run(() => _tracks.PreviewAsync(user, itemId)).ConfigureAwait(false));
        }
        catch (UnwantedException e)
        {
            return StatusCode(StatusCodes.Status409Conflict, e.Said.Body);
        }
    }

    /// <summary>Starts a dry run; it goes on when the app is closed.</summary>
    [HttpPost("DryRun")]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public ActionResult<DryRunOut> Start([FromBody] DryRunIn body)
    {
        if (Admin() is not { } user)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        try
        {
            return Ok(Page(_tracks.Start(user, body.ParentId, body.Newest), null, 0, 0));
        }
        catch (UnwantedException e)
        {
            return StatusCode(StatusCodes.Status409Conflict, e.Said.Body);
        }
    }

    /// <summary>The dry run going or the last one, with its files in [state] ("change", "linked", "unsure", "failed"; null: all) from [start]; 204 when there never was one.</summary>
    [HttpGet("DryRun")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public ActionResult<DryRunOut> Get([FromQuery] string? state = null, [FromQuery] int start = 0, [FromQuery] int limit = 100)
    {
        if (Admin() is null)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        return _tracks.Run is { } run ? Ok(Page(run, state, start, limit)) : NoContent();
    }

    /// <summary>Stops the dry run, keeping what it found.</summary>
    [HttpDelete("DryRun")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public ActionResult Stop()
    {
        if (Admin() is null)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        _tracks.Stop();
        return NoContent();
    }

    /// <summary>Removes what the dry run listed; it goes on when the app is closed.</summary>
    [HttpPost("Remove")]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public ActionResult<RemovalsOut> Remove([FromBody] RemoveIn body)
    {
        if (Admin() is not { } user)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        try
        {
            _remover.Start(user, body.StartedAt, body.ItemId);
            return Ok(Removals());
        }
        catch (UnwantedException e)
        {
            return StatusCode(StatusCodes.Status409Conflict, e.Said.Body);
        }
    }

    /// <summary>The removal going or the last one, and the files changed.</summary>
    [HttpGet("Remove")]
    public ActionResult<RemovalsOut> GetRemovals() => Admin() is null ? StatusCode(StatusCodes.Status403Forbidden) : Ok(Removals());

    /// <summary>Stops removing: the file being copied stays as it was.</summary>
    [HttpDelete("Remove")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public ActionResult StopRemoving()
    {
        if (Admin() is null)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        _remover.Stop();
        return NoContent();
    }

    /// <summary>Starts putting a changed file's tracks back.</summary>
    [HttpPost("Remove/{id}/Undo")]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public ActionResult<RemovalsOut> Undo([FromRoute] string id)
    {
        if (Admin() is null)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        try
        {
            _remover.Undo(id);
            return Ok(Removals());
        }
        catch (UnwantedException e)
        {
            return StatusCode(StatusCodes.Status409Conflict, e.Said.Body);
        }
    }

    /// <summary>Deletes everything kept for undoing.</summary>
    [HttpDelete("Remove/Kept")]
    [ProducesResponseType(StatusCodes.Status409Conflict)]
    public async Task<ActionResult<RemovalsOut>> DeleteKept(CancellationToken cancellationToken)
    {
        if (Admin() is null)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        try
        {
            await _remover.DeleteKeptAsync(cancellationToken).ConfigureAwait(false);
            return Ok(Removals());
        }
        catch (UnwantedException e)
        {
            return StatusCode(StatusCodes.Status409Conflict, e.Said.Body);
        }
    }

    /// <summary>Saves how much room removing may take.</summary>
    [HttpPut("Remove/Space")]
    public ActionResult<RemovalsOut> PutSpace([FromBody] SpaceRules space)
    {
        if (Admin() is null)
        {
            return StatusCode(StatusCodes.Status403Forbidden);
        }

        _remover.Save(space);
        return Ok(Removals());
    }

    private RemovalsOut Removals()
    {
        var all = _remover.All;
        return new RemovalsOut(
            _remover.Run,
            all.Where(r => r.State is not ("swapping" or "restoring")).Take(MostFiles).Select(r => new RemovalOut(r.Id, r.ItemId, r.Name, r.Year, r.Season, r.Episode, r.By, r.At, r.Tracks, r.BytesBefore - r.BytesAfter, r.KeptUntil, r.State)).ToList(),
            _remover.Space,
            all.Sum(r => r.KeptBytes));
    }

    private TrackRulesOut Out(TrackRules r) => new(r.Audio, r.Subtitles, r.KeepCommentary, r.KeepSdh, r.AllAudio, r.AllSubtitles, _tracks.Always);

    private DryRunOut Page(DryRun run, string? state, int start, int limit) => new(
        run.Running, run.Stopped, run.ParentId, run.Newest, !run.Rules.Same(_tracks.Rules) || !run.Always.SequenceEqual(_tracks.Always), run.StartedAt, run.Total, run.Done, run.Counts,
        run.Files.Where(f => state == null || f.State == state).Skip(Math.Max(0, start)).Take(Math.Clamp(limit, 0, MostFiles)).ToList());

    private Jellyfin.Database.Implementations.Entities.User? Admin()
    {
        var id = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        var user = Guid.TryParse(id, out var g) ? _users.GetUserById(g) : null;
        return user != null && user.HasPermission(PermissionKind.IsAdministrator) ? user : null;
    }
}
