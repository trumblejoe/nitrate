using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Channels;

namespace Nitrate.Companion.Api;

/// <summary>A channel; <paramref name="Users"/> (who it's granted to) only for admins.</summary>
public record ChannelOut(Guid Id, string Name, int Number, IReadOnlyList<ChannelSource> Sources, ChannelMix Mix, int AlignMinutes, IReadOnlyList<ChannelBlock> Blocks, bool Everyone, IReadOnlyList<Guid> Users, DateTimeOffset UpdatedAt, int? StartYear);

/// <summary>A title of a broadcast channel; days are counted from 1 January 1970.</summary>
public record BroadcastPartOut(Guid Id, int Day, int? Aired);

/// <summary>A broadcast channel with its titles the caller can watch, in the order they come round.</summary>
public record BroadcastOut(ChannelOut Channel, IReadOnlyList<BroadcastPartOut> Parts);

/// <summary>What following a playlist or show at broadcast pace would be.</summary>
public record BroadcastPreviewOut(bool Suits, int Count, int? First, int? Last);

/// <summary>A channel and its programs in the asked-for time.</summary>
public record GuideChannel(ChannelOut Channel, IReadOnlyList<GuideProgram> Programs);

/// <summary>
/// The household's channels: a TV guide made from the library, watched on demand. Everyone sees
/// the channels granted to them; admins make and change them.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/Channels")]
[Produces(MediaTypeNames.Application.Json)]
public class ChannelsController : ControllerBase
{
    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly ChannelHub _channels;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="ChannelsController"/> class.</summary>
    public ChannelsController(ChannelHub channels, IUserManager users)
    {
        _channels = channels;
        _users = users;
    }

    /// <summary>The channels the caller can watch.</summary>
    [HttpGet]
    public ActionResult<IReadOnlyList<ChannelOut>> List() =>
        Run<IReadOnlyList<ChannelOut>>((me, admin) => _channels.List(me, admin).Select(c => Out(c, admin)).ToList());

    /// <summary>The guide from <paramref name="fromMs"/> to <paramref name="toMs"/> (Unix milliseconds).</summary>
    [HttpGet("Guide")]
    public ActionResult<IReadOnlyList<GuideChannel>> Guide([FromQuery] long fromMs, [FromQuery] long toMs) =>
        Run<IReadOnlyList<GuideChannel>>((me, admin) => _channels.Guide(me, admin, DateTimeOffset.FromUnixTimeMilliseconds(fromMs), DateTimeOffset.FromUnixTimeMilliseconds(toMs))
            .Select(g => new GuideChannel(Out(g.Channel, admin), g.Programs)).ToList());

    /// <summary>Tuning in: what's on now (from its start) and what follows, in order.</summary>
    [HttpGet("{id}/Tune")]
    public ActionResult<IReadOnlyList<GuideProgram>> Tune([FromRoute] Guid id, [FromQuery] int count = 20) =>
        Run((me, admin) => _channels.Tune(id, me, admin, count));

    /// <summary>A channel at broadcast pace: its titles, each with the day it comes round.</summary>
    [HttpGet("{id}/Broadcast")]
    public ActionResult<BroadcastOut> Broadcast([FromRoute] Guid id) =>
        Run((me, admin) =>
        {
            var c = _channels.Get(id, me, admin);
            return new BroadcastOut(Out(c, admin), _channels.Broadcast(id, me, admin).Select(p => new BroadcastPartOut(p.Id, Epoch(p.Day), p.Aired is { } a ? Epoch(a) : null)).ToList());
        });

    /// <summary>Whether a playlist or show suits broadcast pace, and its first and last days from <paramref name="year"/> on (admins).</summary>
    [HttpGet("Broadcast/Preview")]
    public ActionResult<BroadcastPreviewOut> Preview([FromQuery] SourceKind kind, [FromQuery] Guid id, [FromQuery] int year) =>
        Run((_, admin) =>
        {
            var p = _channels.Preview(new ChannelSource(kind, id, string.Empty), Math.Clamp(year, 1950, 2200), admin);
            return new BroadcastPreviewOut(p.Suits, p.Count, p.First is { } f ? Epoch(f) : null, p.Last is { } l ? Epoch(l) : null);
        });

    /// <summary>Makes a channel (admins).</summary>
    [HttpPost]
    public ActionResult<ChannelOut> Create([FromBody] ChannelEdit body) =>
        Run((me, admin) => Out(_channels.Create(body, me, admin), admin));

    /// <summary>Changes a channel (admins); <paramref name="startOver"/> starts every show from its beginning.</summary>
    [HttpPost("{id}")]
    public ActionResult<ChannelOut> Update([FromRoute] Guid id, [FromBody] ChannelEdit body, [FromQuery] bool startOver = false) =>
        Run((me, admin) => Out(_channels.Update(id, body, admin, startOver), admin));

    /// <summary>Deletes a channel (admins).</summary>
    [HttpDelete("{id}")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    public ActionResult Delete([FromRoute] Guid id)
    {
        var result = Run((me, admin) =>
        {
            _channels.Delete(id, admin);
            return true;
        });
        return result.Result ?? NoContent();
    }

    private static ChannelOut Out(StoredChannel c, bool admin) =>
        new(c.Id, c.Name, c.Number, c.Sources, c.Mix, c.AlignMinutes, c.Blocks, c.Everyone, admin ? c.Users : Array.Empty<Guid>(), c.UpdatedAt, c.StartYear);

    private static int Epoch(DateOnly day) => day.DayNumber - new DateOnly(1970, 1, 1).DayNumber;

    private ActionResult<T> Run<T>(Func<Guid, bool, T> action)
    {
        var claim = User.Claims.FirstOrDefault(c => c.Type == UserIdClaim)?.Value;
        var user = Guid.TryParse(claim, out var id) ? _users.GetUserById(id) : null;
        if (user is null)
        {
            return Unauthorized();
        }

        try
        {
            return action(user.Id, user.HasPermission(PermissionKind.IsAdministrator));
        }
        catch (ChannelException e)
        {
            return e.Error switch
            {
                ChannelError.NotFound => NotFound(e.Said.Body),
                ChannelError.NotAdmin => StatusCode(StatusCodes.Status403Forbidden, e.Said.Body),
                _ => BadRequest(e.Said.Body),
            };
        }
    }
}
