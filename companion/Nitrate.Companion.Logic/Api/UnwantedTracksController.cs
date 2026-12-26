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
/// they would do to one title, and a dry run over a library. No media file is ever changed. A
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
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="UnwantedTracksController"/> class.</summary>
    public UnwantedTracksController(UnwantedTracks tracks, IUserManager users)
    {
        _tracks = tracks;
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
            return Ok(await Task.Run(() => _tracks.Preview(user, itemId)).ConfigureAwait(false));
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
