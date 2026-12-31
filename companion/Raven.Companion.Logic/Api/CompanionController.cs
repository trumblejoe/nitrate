using System.Net.Mime;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Raven.Companion.Chat;

namespace Raven.Companion.Api;

/// <summary>What the plugin offers, so apps can tell it's installed and which features it has.</summary>
/// <param name="Version">The plugin's version.</param>
/// <param name="Features">Feature names, e.g. "chat".</param>
public record CompanionInfo(string Version, IReadOnlyList<string> Features);

/// <summary>A message to send.</summary>
/// <param name="Text">What to say (a single emoji for a reaction).</param>
/// <param name="Kind">Text or a reaction.</param>
/// <param name="PositionMs">Where the sender is in what's playing.</param>
public record ChatPost(string? Text, ChatKind Kind = ChatKind.Text, long? PositionMs = null);

/// <summary>The Raven Companion API, for signed-in users.</summary>
[ApiController]
[Authorize]
[Route("Raven")]
[Produces(MediaTypeNames.Application.Json)]
public class CompanionController : ControllerBase
{
    /// <summary>Longest a request waits for new messages.</summary>
    public const int MaxWaitMs = 30_000;

    private const string UserIdClaim = "Jellyfin-UserId";

    private readonly Raven.Companion.Insights.GroupNotes _notes;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="CompanionController"/> class.</summary>
    public CompanionController(Raven.Companion.Insights.GroupNotes notes, IUserManager users, Raven.Companion.QueryTimes.QueryTimeStore queryTimes, Raven.Companion.WatchOrders.WatchOrderKeeper? orders = null)
    {
        _orders = orders;
        _queryTimes = queryTimes;
        _notes = notes;
        _users = users;
    }

    private readonly Raven.Companion.QueryTimes.QueryTimeStore _queryTimes;

    private readonly Raven.Companion.WatchOrders.WatchOrderKeeper? _orders;

    private static bool ChatEnabled => Plugin.Instance?.Configuration.EnableChat ?? true;

    /// <summary>The plugin's version and features.</summary>
    [HttpGet("Companion")]
    public ActionResult<CompanionInfo> Info()
    {
        var features = new List<string>();
        if (ChatEnabled)
        {
            features.Add("chat");
        }

        features.Add("scripts");
        // Children's screen time across their devices (GET/PUT /Raven/Family/Limits, /Day, /Give).
        features.Add("family");
        features.Add("devices");
        // Devices that lost their sign-in prove who they are and come back, approved or by themselves (/Raven/Trusted).
        features.Add("trusted");
        // A sign-in to another service passed from someone's phone to their TV, locked so only the TV can open it (/Raven/Handover).
        features.Add("handover");
        // Problem reports for admins, with the server's log from those minutes (POST/GET /Raven/Reports).
        features.Add("reports");
        // What the server's conversion of the caller's own playback does with each part (GET /Raven/Playback/Conversion).
        features.Add("conversion");
        // How the server converts, for everyone (GET /Raven/Playback/Encoders).
        features.Add("encoders");
        // DVD and DVB picture subtitles as a pack the apps draw over a converted picture (GET /Raven/Subtitles/{itemId}/{index}/Pictures).
        features.Add("picturesubs");
        // Blu-ray picture subtitles (PGS) from where the film is playing, sent as they're read (GET /Raven/Subtitles/{itemId}/{index}/Pgs).
        features.Add("livepgs");
        // Each file's measured average and peak bitrate (GET /Raven/Timing/{itemId}/Peaks), for the apps' network check.
        features.Add("peaks");
        if (TestClipsCode.TestClipCatalog.All().Count > 0)
        {
            features.Add("testclips");
        }

        features.Add("channels");
        // Channels made from the library (GET/PUT /Raven/Channels/Automatic), and each person's own places on channels (POST /Raven/Channels/Sitting).
        features.Add("autochannels");
        features.Add("partners");
        // Groups keep their own watched record; "Watching in the same room" (POST /Raven/Partners/Groups/{id}/Watched).
        features.Add("grouprecord");
        features.Add("party");
        // Groups with several titles, a watched record kept by every group, marks per group
        // (POST /Raven/Partners/Groups/{id}/Mark, /Raven/Partners/Mark), the Together switch, sessions said to be for a group.
        features.Add("groupwatch");
        // A group's own name, changed by any member (PUT /Raven/Partners/Groups/{id}/Name, GroupView.Name, IncomingView.GroupName).
        features.Add("groupnames");
        // What the caller's groups say about one title as it is about to play (GET /Raven/Partners/Playing/{itemId}).
        features.Add("groupplaying");
        features.Add("invitebatch");
        // A new group's name, sent with its invites (PartnerRequestPost.Name).
        features.Add("invitename");
        // Broadcast schedules: a playlist's or show's dates (GET /Raven/Playlists/{id}/Broadcast), followed by a person
        // (PlaylistRecord.StartYear) or by a watch group (GroupSchedule.Broadcasts), beside their own pace:
        // records and progress of its own (Records/{id}?broadcast=true, TitleView.RunId).
        features.Add("broadcastschedules");
        // A schedule's "If someone plays ahead: Ask first / Don't allow" (GroupSchedule.Locked), kept and voted with the rest.
        features.Add("schedulelock");
        // Live Group Sessions (/Raven/Sessions): start together at a countdown, each player its own, pause/jump/drift told to the others.
        features.Add("sessions");
        // A group tuning in to an ordinary channel live (/Raven/Sessions/Channel), from program to program (/Sessions/{id}/Next).
        features.Add("channelsessions");
        // Sessions in groups with several titles: one for all of them, in turn, or one each (PartyTime.Titles/Each); any member
        // choosing the next one's title (PUT /Raven/Partners/Groups/{id}/Party/Title); going on with another title as a part
        // ends (/Sessions/{id}/Next, /Sessions/{id}/Continue, SessionView.Continues/Choosing).
        features.Add("sessiontitles");
        // The very part a session plays, chosen by any member (/Raven/Partners/Groups/{id}/Party/Choices, PUT …/Party/Part).
        features.Add("sessionparts");
        // Sessions on the days the group's pace opens new parts (PartyTime.WithReleases).
        features.Add("sessionreleases");
        // Asks to watch together (/Raven/Sessions/Asks): the group asked to start a session, now or a postpone step later; the first to take it hosts.
        features.Add("asks");
        // Movie nights: the apps' Tonight, votes from phones, and guests by a code.
        features.Add("nights");
        // A session's gathering can be longer than the minute (SessionPost.GatherMinutes, a phone's remote).
        features.Add("longgather");
        // Groups' own resume points (PUT /Raven/Partners/Groups/{id}/Resume, GroupView.Resume).
        features.Add("groupresume");
        // Where everyone is in all the caller's group titles, with Home's cards for them, in one answer (GET /Raven/Home/Together).
        features.Add("standings");
        // When everyone in a group had finished a part, and breaks in its playlists passed for all of them
        // (GroupView.Finished/BreaksPassed, PUT /Raven/Partners/Groups/{id}/Break).
        features.Add("groupbreaks");
        features.Add("updates");
        features.Add("together");
        features.Add("credits");
        // The Collections page: every collection with the caller's place in it, and a franchise's missing titles, film series and orders (GET /Raven/Collections, /{collectionId}).
        features.Add("collections");
        // Admins' settings for watch orders, answered while they're off too (GET /Raven/WatchOrders/Admin).
        features.Add("watchordersadmin");
        if (_orders?.Working == true)
        {
            // Playlists in watch orders, kept by the plugin: which there are, following them, and their breaks (GET /Raven/WatchOrders, /Guides, PUT /Following).
            features.Add("watchorders");
        }

        // Admins' Credits check: GET /Raven/Credits/{itemId}/Report (frame by frame, for tuning).
        features.Add("creditsreport");
        // The black bars inside a title's video: GET /Raven/Credits/{itemId}/Bars.
        features.Add("bars");
        // How a title's dialogue sits in its mix (the nightly "Find scenes in the credits"): GET /Raven/Mix/{itemId}.
        features.Add("mix");
        // Theme songs kept off the media disks: GET /Raven/Themes/{itemId} and /Song.
        features.Add("themes");
        // Catch up: a title's kept lines (GET /Raven/Lines/{itemId}) and a sharp picture from its video (GET /Raven/Stills/{itemId}?at=).
        features.Add("titlelines");
        features.Add("stills");
        // The pictures kept from what was last watched: GET /Raven/Stills/{itemId}/Kept says where they are.
        features.Add("keptstills");
        features.Add("timing");
        // Track kinds and ways of watching: GET /Raven/Tracks(/{itemId}), GET /Raven/Ways, PUT /Raven/Ways/Household/{language} and /Raven/Ways/Mine.
        features.Add("tracks");
        // Admin tools that change files: POST /Raven/TrackFixes/Tags and /Track, GET /Raven/TrackFixes, POST /Raven/TrackFixes/{id}/Undo.
        features.Add("trackfixes");
        // Tracks made for many titles at once (a season), on the server (TrackFixes/Batch).
        features.Add("trackbatch");
        // Smart subtitle styling: GET /Raven/Tracks/{itemId}/Lines/{index} (a track's foreign-language stretches).
        features.Add("smartlines");
        features.Add("intros");
        // Facts for "Because you watched" (GET /Raven/Because/Facts); the rows are the apps' to make.
        features.Add("becausefacts");
        features.Add("segmentfeedback");
        features.Add("watching");
        features.Add("problems");
        features.Add("moments");
        // Chat pinned to the timeline (the moments' successor; "moments" stays for older apps).
        if (ChatEnabled)
        {
            features.Add("notes");
            // One note per message, live sessions included (POST /Raven/Notes with a SessionId), and "Bring our earlier notes".
            features.Add("livenotes");
            // A note can go to just the watch group a playback counts for (NotePost.GroupIds).
            features.Add("notegroups");
            // One conversation per watch group and title (threads): GET /Raven/Threads, the group's
            // creator starting a new one, older ones replayed (also for everyone in a live session,
            // /Raven/Chats/Session), favourites kept from the time rules.
            features.Add("threads");
            // Individual chat: the caller's own threads per title (POST /Raven/Notes with Solo,
            // POST /Raven/Threads/Solo/{itemId}), shared on purpose with groups and people
            // (PUT/DELETE /Raven/Threads/{id}/Share, GET .../ShareChoices), deleted by the owner.
            features.Add("solothreads");
            // A watch group's page: its whole conversation on a title (GET /Raven/Groups/{id}/Conversation),
            // messages written between parts (POST /Raven/Notes with Between) and how far each person read
            // (PUT .../Conversation/Read).
            features.Add("groupconversation");
            // A watch group's own numbers, for its members (GET /Raven/Partners/Groups/{id}/Stats).
            features.Add("groupstats");
            features.Add("notereactions");
            features.Add("notereplies");
        }

        // Metadata editors: chosen accounts edit titles in chosen libraries (/Raven/Metadata; docs/features/admin.md).
        features.Add("metadata");
        features.Add("home");
        // Group watches kept out of the person's own history (POST /Raven/Partners/GroupPlay; diary entries carry GroupIds).
        features.Add("groupplay");
        // The same for a playback on a device that isn't Raven, the group's record moved on as it stops (`Record`, `Present`).
        features.Add("groupplayrecord");
        // Playlists' own records kept per person (GET/PUT /Raven/Playlists/Records), and playlist sittings
        // kept out of the person's own state, the record moved on as they stop (POST /Raven/Playlists/Sitting;
        // diary entries carry PlaylistId).
        features.Add("playlistrecords");
        // A show watched again beside the person's own marks: a record of its own (`rewatch` on the same calls, DELETE stops it).
        features.Add("rewatches");
        // Watchlists: a title on one keeps a record there, apart from the person's own marks (`list` on the same calls, DELETE lets it go).
        features.Add("watchlists");
        // Timing Watched/Unwatched and each watch-state listener for an admin (/Raven/WatchTiming).
        features.Add("watchtiming");
        // What changed the caller's own watched marks, and when (GET /Raven/WatchLog).
        features.Add("watchlog");
        // Daily copies of the caller's own marks, and restoring one (/Raven/Marks).
        features.Add("markscopies");
        // The encrypted weekly backup in the admin's private GitHub repository (/Raven/Offsite; admins).
        features.Add("offsite");
        // Watched/Unwatched answered at once and saved to Jellyfin a moment later (POST /Raven/Watched).
        features.Add("watchedqueue");
        // Change counters for the apps' kept rows (GET /Raven/Changes).
        features.Add("changes");
        // What titles are made of (GET /Raven/Formats) and the hardest file per format for the device check (GET /Raven/Formats/Heaviest).
        features.Add("formats");
        // Names close to what was typed (GET /Raven/Search/Close): misspelled, joined, out of order, or initials.
        features.Add("closematches");
        // Library images overview for admins (POST /Raven/Images/Overview): sizes, files, missing and small images.
        features.Add("imagesurvey");
        // The image providers for admins (/Raven/Images/Providers, /Raven/Images/ShrunkLogos): sizes TMDb's plugin shrinks to, who answers, logos saved shrunken.
        features.Add("imageproviders");
        // Free up space for admins (GET /Raven/Space, DELETE /Raven/Space/{itemId}): what nobody has watched for a long time.
        features.Add("space");
        // Unwanted tracks for admins (/Raven/UnwantedTracks: Rules, Preview/{itemId}, DryRun): what the rules would remove; no file is changed.
        features.Add("unwantedtracks");
        // What the whole server watched, as totals for admins (GET /Raven/ServerStats): nobody named.
        features.Add("serverstats");
        // How much of the libraries gets watched, as totals for admins (GET /Raven/ServerStats/Library).
        features.Add("libraryuse");
        // How plays are sent and why the server converts, as totals for admins (GET /Raven/ServerStats/Playback).
        features.Add("playbackstats");
        // Skip marks overview for admins (GET /Raven/Skips/Overview, /Titles, /{itemId}, /{seriesId}/Closest;
        // POST /Raven/Skips/{itemId}/Check): intros, recaps and final credits by library, show, season and episode.
        // Final credits are read for episodes too (an Outro for every episode with credits on a plain background).
        features.Add("skips");
        // Skip marks without waiting: the libraries (GET /Raven/Skips/Libraries) and a library's shows and films by name
        // (Names) at once, then what each has had found (Finds); one library's counts only when asked (Overview?libraryId=), kept 10 minutes.
        features.Add("skipslibraries");
        // Only once the timing middleware is known to be in the server's pipeline.
        if (_queryTimes.Active)
        {
            features.Add("querytimes");
        }
        if (Plugin.Instance?.Configuration.EnableDiary ?? true)
        {
            features.Add("diary");
            // How many times the caller finished one title (GET /Raven/Diary/Watches/{itemId}).
            features.Add("diarywatches");
        }

        if (Plugin.Instance?.Configuration.EnableComics ?? true)
        {
            features.Add("comics");
            if (Catalogs.CatalogAccess.Usable(Plugin.Instance?.Configuration.ComicCatalogs).Count > 0)
            {
                features.Add("catalogs");
            }
        }

        if (Plugin.Instance?.Configuration.EnableLines ?? true)
        {
            features.Add("lines");
        }
        if (Sso.SsoSettings.From(Plugin.Instance?.Configuration).Ready)
        {
            features.Add("sso");
        }

        return new CompanionInfo(typeof(Plugin).Assembly.GetName().Version?.ToString() ?? "0", features);
    }

    /// <summary>
    /// Messages in a watch-together group's chat after <paramref name="after"/> (-1: the recent
    /// ones), only those the caller was there for. With none yet, waits up to
    /// <paramref name="waitMs"/> for one. A message carrying a <c>NoteId</c> is that note, kept.
    /// </summary>
    [HttpGet("Chat/{groupId}/Messages")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public async Task<ActionResult<ChatPage>> Messages([FromRoute] Guid groupId, [FromQuery] long after = -1, [FromQuery] int waitMs = 0)
    {
        if (!ChatEnabled || Caller() is not { } user)
        {
            return Forbid();
        }

        var wait = TimeSpan.FromMilliseconds(Math.Clamp(waitMs, 0, MaxWaitMs));
        try
        {
            return await _notes.Live(user.Id, groupId, after, wait, HttpContext.RequestAborted).ConfigureAwait(false);
        }
        catch (Raven.Companion.Insights.NoteForbiddenException)
        {
            return Forbid();
        }
        catch (OperationCanceledException)
        {
            return new EmptyResult();
        }
    }

    /// <summary>
    /// Sends a message to a watch-together group's chat (the older way: the apps now pin it with
    /// <c>POST /Raven/Notes</c> and the session). It is one note on what the group is playing,
    /// for the people there (and the watch groups it's for), delivered to them at once.
    /// </summary>
    [HttpPost("Chat/{groupId}/Messages")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    [ProducesResponseType(StatusCodes.Status429TooManyRequests)]
    public ActionResult<ChatMessage> Send([FromRoute] Guid groupId, [FromBody] ChatPost post)
    {
        if (!ChatEnabled || Caller() is not { } user)
        {
            return Forbid();
        }

        try
        {
            return _notes.SendLive(user.Id, user.Name, groupId, post.Kind, post.Text, post.PositionMs);
        }
        catch (Raven.Companion.Insights.NoteForbiddenException)
        {
            return Forbid();
        }
        catch (ChatRejectedException e)
        {
            return StatusCode(e.TooFast ? StatusCodes.Status429TooManyRequests : StatusCodes.Status400BadRequest, e.Said.Body);
        }
    }

    private (Guid Id, string Name)? Caller()
    {
        var claim = User.FindFirst(UserIdClaim)?.Value;
        if (!Guid.TryParse(claim, out var id))
        {
            return null;
        }

        var user = _users.GetUserById(id);
        return user is null ? null : (id, user.Username);
    }
}
