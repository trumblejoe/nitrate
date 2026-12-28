using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Channels;
using Nitrate.Companion.Partners;

namespace Nitrate.Companion.Api;

/// <summary>A channel; <paramref name="Sources"/>, <paramref name="Blocks"/> and <paramref name="Users"/> (who it's granted to) only for admins, and never in the guide.</summary>
/// <param name="Automatic">Made and kept by the Companion.</param>
/// <param name="Word">What to word its name from ("family", "yours", "new", "decade:1980"; null: the name as it is).</param>
/// <param name="Personal">The caller's own: nobody else sees it, and it isn't edited.</param>
public record ChannelOut(Guid Id, string Name, int Number, IReadOnlyList<ChannelSource> Sources, ChannelMix Mix, int AlignMinutes, IReadOnlyList<ChannelBlock> Blocks, bool Everyone, IReadOnlyList<Guid> Users, DateTimeOffset UpdatedAt, bool Automatic = false, string? Word = null, bool Personal = false);

/// <summary>Whether channels are made from the library's collections and playlists.</summary>
public record AutomaticChannels(bool On);

/// <summary>A playback on a channel, said as it starts.</summary>
/// <param name="ItemId">What's playing.</param>
/// <param name="Before">The caller's own state for it from before.</param>
public record ChannelSittingPost(Guid ItemId, OwnState? Before);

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
    private readonly ChannelKeeper _keeper;
    private readonly Nitrate.Companion.Playlists.PlaylistSittings _sittings;
    private readonly Nitrate.Companion.Watched.WatchedQueue _watched;
    private readonly TimeProvider _time;

    /// <summary>Initializes a new instance of the <see cref="ChannelsController"/> class.</summary>
    public ChannelsController(ChannelHub channels, IUserManager users, ChannelKeeper keeper, Nitrate.Companion.Playlists.PlaylistSittings sittings, Nitrate.Companion.Watched.WatchedQueue watched, TimeProvider time)
    {
        _keeper = keeper;
        _sittings = sittings;
        _watched = watched;
        _time = time;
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
            .Select(g => new GuideChannel(Out(g.Channel, false), g.Programs)).ToList());

    /// <summary>Tuning in: what's on now (from its start), or at <paramref name="fromMs"/> (Unix milliseconds), and what follows, in order, each as the caller is to see it.</summary>
    [HttpGet("{id}/Tune")]
    public ActionResult<IReadOnlyList<GuideProgram>> Tune([FromRoute] Guid id, [FromQuery] int count = 20, [FromQuery] long? fromMs = null) =>
        Run((me, admin) => _channels.Tune(id, me, admin, count, fromMs is { } f ? DateTimeOffset.FromUnixTimeMilliseconds(f) : null));

    /// <summary>Whether channels are made from the library's collections and playlists.</summary>
    [HttpGet("Automatic")]
    public ActionResult<AutomaticChannels> Automatic() => Run((_, _) => new AutomaticChannels(_keeper.On));

    /// <summary>Turns that on, making them at once (those deleted before too), or off, removing them (admins).</summary>
    [HttpPut("Automatic")]
    public ActionResult<AutomaticChannels> SetAutomatic([FromBody] AutomaticChannels body) => Run((_, admin) =>
    {
        ChannelHub.RequireAdmin(admin);
        _keeper.Turn(body.On);
        return new AutomaticChannels(_keeper.On);
    });

    /// <summary>
    /// A playback the caller is watching on a channel (said as it starts): when it stops, their own watched
    /// state, resume point, play count and last-played date for it are put back as they were, and it goes
    /// in their channel history if it was watched to the end.
    /// </summary>
    [HttpPost("Sitting")]
    [ProducesResponseType(StatusCodes.Status204NoContent)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    public ActionResult Sitting([FromBody] ChannelSittingPost body)
    {
        if (body.Before is not { } given)
        {
            return BadRequest(Said.It("partner_own_state_before_playback_required", "Your own state from before the playback is required.").Body);
        }

        var result = Run((me, _) =>
        {
            // A Watched/Unwatched still waiting is saved first, and is what's put back afterwards.
            _sittings.OnChannel(me, body.ItemId, _watched.SaveNow(me, body.ItemId) is { } pressed ? pressed.Over(given, _time.GetUtcNow().ToUnixTimeMilliseconds()) : given);
            return true;
        });
        return result.Result ?? NoContent();
    }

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
        new(c.Id, c.Name, c.Number, admin ? c.Sources : Array.Empty<ChannelSource>(), c.Mix, c.AlignMinutes, admin ? c.Blocks : Array.Empty<ChannelBlock>(), c.Everyone, admin ? c.Users : Array.Empty<Guid>(), c.UpdatedAt,
            c.Automatic is not null, c.Word, c.Person is not null);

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
