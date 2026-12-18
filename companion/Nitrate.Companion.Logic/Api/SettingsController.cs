using System.Net.Mime;
using System.Text.Json;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Insights;

namespace Nitrate.Companion.Api;

/// <summary>One setting the logic keeps itself, as the dashboard page draws it.</summary>
/// <param name="Key">What it's saved under (<see cref="LogicSettingsPost.Values"/>).</param>
/// <param name="Label">Its name on the page.</param>
/// <param name="Description">A line under it.</param>
/// <param name="Type"><c>number</c> (a whole number, at least 0), <c>check</c> (on/off) or <c>users</c> (any of the server's users, private accounts included: admins only).</param>
/// <param name="Value">What it is now: a number, true/false, or a list of user ids.</param>
public record LogicSetting(string Key, string Label, string Description, string Type, JsonElement Value);

/// <summary>A group of the logic's settings, under its own heading on the dashboard page.</summary>
/// <param name="Title">Its heading.</param>
/// <param name="Description">A paragraph under it.</param>
/// <param name="Fields">Its settings.</param>
/// <param name="Tab">The page's tab it goes on (<c>together</c>, <c>people</c>; a page without that tab shows it on its last).</param>
public record LogicSettingsSection(string Title, string Description, IReadOnlyList<LogicSetting> Fields, string Tab = "together");

/// <summary>The logic's own settings (admins).</summary>
public record LogicSettingsPage(IReadOnlyList<LogicSettingsSection> Sections);

/// <summary>Changed settings, by <see cref="LogicSetting.Key"/>; keys left out stay as they are.</summary>
public record LogicSettingsPost(IReadOnlyDictionary<string, JsonElement> Values);

/// <summary>
/// Settings the logic keeps in its own database rather than the shell's configuration, so new ones
/// need no plugin update (restart): the dashboard page asks for them and draws each by its type
/// (a shell from before this simply doesn't show them). Admins only.
/// </summary>
[ApiController]
[Authorize]
[Route("Nitrate/Settings")]
[Produces(MediaTypeNames.Application.Json)]
public class SettingsController : ControllerBase
{
    /// <summary>"Chat while watching" (the plugin's own <c>EnableChat</c>).</summary>
    public const string ChatOn = "Chat.On";

    /// <summary>"Show everyone's names when sharing a script" (the plugin's own <c>ListUsersForSharing</c>).</summary>
    public const string ScriptNames = "Scripts.ListNames";

    /// <summary>"Delete chats after" (days; 0: never deleted).</summary>
    public const string ChatDays = "Chats.DeleteAfterDays";

    /// <summary>"Never delete chats from these users".</summary>
    public const string ChatKeepFrom = "Chats.KeepFrom";

    /// <summary>"Metadata editors" (users who may edit titles; ticked here: every library).</summary>
    public const string MetadataEditors = "Metadata.Editors";

    /// <summary>"Make cutouts".</summary>
    public const string CutoutsOn = "Cutouts.On";

    /// <summary>"Make opening clips".</summary>
    public const string OpeningsOn = "Openings.On";

    /// <summary>"Start at (hour)" for all overnight work.</summary>
    public const string OvernightStart = "Overnight.StartHour";

    /// <summary>"Stop by (hour)" for all overnight work.</summary>
    public const string OvernightEnd = "Overnight.EndHour";

    /// <summary>"Space for clips (MB)".</summary>
    public const string OpeningsSpace = "Openings.MaxMegabytes";

    /// <summary>"Make moments".</summary>
    public const string MomentsOn = "Moments.On";

    /// <summary>"Space for moments (MB)".</summary>
    public const string MomentsSpace = "Moments.MaxMegabytes";

    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly IUserManager _users;
    private readonly Nitrate.Companion.Openings.OpeningStore _moments;
    private readonly Nitrate.Companion.Openings.OpeningStore _openings;
    private readonly Nitrate.Companion.Overnight.OvernightWork _overnight;
    private readonly Nitrate.Companion.Cutouts.CutoutStore? _cutouts;
    private readonly ChatKeeping _chats;
    private readonly Nitrate.Companion.Metadata.MetadataEditorStore _editors;

    /// <summary>Initializes a new instance of the <see cref="SettingsController"/> class.</summary>
    public SettingsController(IUserManager users, ChatKeeping chats, Nitrate.Companion.Metadata.MetadataEditorStore editors, Nitrate.Companion.Openings.OpeningStore openings, Nitrate.Companion.Overnight.OvernightWork overnight, Nitrate.Companion.Moments.MomentStore moments, Nitrate.Companion.Cutouts.CutoutStore? cutouts = null)
    {
        _cutouts = cutouts;
        _openings = openings;
        _moments = moments.Clips;
        _overnight = overnight;
        _editors = editors;
        _users = users;
        _chats = chats;
    }

    /// <summary>The settings as they are now, by section.</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<LogicSettingsPage> Get() => Admin() is { } refused ? refused : Page(_chats.Settings, _editors.Editors(), ChatIsOn, NamesListed, _openings.Settings, _overnight.Settings, _moments.Settings, CutoutsAreOn);

    /// <summary>Saves changed settings (unknown keys are ignored); answers with them as saved.</summary>
    [HttpPost]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status400BadRequest)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<LogicSettingsPage> Save([FromBody] LogicSettingsPost post)
    {
        if (Admin() is { } refused)
        {
            return refused;
        }

        var settings = _chats.Settings;
        var openings = _openings.Settings;
        var moments = _moments.Settings;
        var hours = _overnight.Settings;
        bool? cutoutsOn = null;
        List<Guid>? editors = null;
        bool? chatOn = null, names = null;
        try
        {
            if (post.Values.TryGetValue(ChatDays, out var days))
            {
                settings = settings with { DeleteAfterDays = days.ValueKind == JsonValueKind.String ? (int.TryParse(days.GetString(), out var d) ? d : 0) : days.ValueKind == JsonValueKind.Number ? days.GetInt32() : 0 };
            }

            if (post.Values.TryGetValue(ChatKeepFrom, out var people))
            {
                settings = settings with { KeepFrom = people.ValueKind == JsonValueKind.Array ? people.EnumerateArray().Select(p => Guid.Parse(p.GetString() ?? string.Empty)).ToList() : new List<Guid>() };
            }

            if (post.Values.TryGetValue(ChatOn, out var on))
            {
                chatOn = on.GetBoolean();
            }

            if (post.Values.TryGetValue(ScriptNames, out var listed))
            {
                names = listed.GetBoolean();
            }

            if (post.Values.TryGetValue(CutoutsOn, out var cutting))
            {
                cutoutsOn = cutting.GetBoolean();
            }

            if (post.Values.TryGetValue(OpeningsOn, out var making))
            {
                openings = openings with { On = making.GetBoolean() };
            }

            if (post.Values.TryGetValue(OvernightStart, out var start))
            {
                hours = hours with { StartHour = Number(start) };
            }

            if (post.Values.TryGetValue(OvernightEnd, out var end))
            {
                hours = hours with { EndHour = Number(end) };
            }

            if (post.Values.TryGetValue(OpeningsSpace, out var space))
            {
                openings = openings with { MaxMegabytes = Number(space) };
            }

            if (post.Values.TryGetValue(MomentsOn, out var momentsOn))
            {
                moments = moments with { On = momentsOn.GetBoolean() };
            }

            if (post.Values.TryGetValue(MomentsSpace, out var momentsSpace))
            {
                moments = moments with { MaxMegabytes = Number(momentsSpace) };
            }

            if (post.Values.TryGetValue(MetadataEditors, out var chosen))
            {
                editors = chosen.ValueKind == JsonValueKind.Array ? chosen.EnumerateArray().Select(p => Guid.Parse(p.GetString() ?? string.Empty)).ToList() : new List<Guid>();
            }
        }
        catch (Exception e) when (e is FormatException or InvalidOperationException)
        {
            return BadRequest(Said.It("settings_wrong_kind", "A setting has a value of the wrong kind.").Body);
        }

        _chats.Save(settings);
        _openings.Save(openings);
        _moments.Save(moments);
        _overnight.Save(hours);
        if (cutoutsOn is { } c && _cutouts != null)
        {
            _cutouts.On = c;
        }

        if (editors is not null)
        {
            SaveEditors(editors);
        }

        SavePlugin(chatOn, names);
        return Page(_chats.Settings, _editors.Editors(), ChatIsOn, NamesListed, _openings.Settings, _overnight.Settings, _moments.Settings, CutoutsAreOn);
    }

    // A whole number sent as a number or as text (the page's number boxes); anything else is 0.
    private static int Number(JsonElement value) =>
        value.ValueKind == JsonValueKind.String ? (int.TryParse(value.GetString(), out var n) ? n : 0) : value.ValueKind == JsonValueKind.Number ? value.GetInt32() : 0;

    private bool CutoutsAreOn => _cutouts?.On ?? true;

    private static bool ChatIsOn => Plugin.Instance?.Configuration.EnableChat ?? true;

    private static bool NamesListed => Plugin.Instance?.Configuration.ListUsersForSharing ?? true;

    // The two that the plugin itself keeps (its configuration, read by the shell's contract): saved only when changed.
    private static void SavePlugin(bool? chatOn, bool? names)
    {
        if (Plugin.Instance is not { } plugin || (chatOn is null || chatOn == plugin.Configuration.EnableChat) && (names is null || names == plugin.Configuration.ListUsersForSharing))
        {
            return;
        }

        plugin.Configuration.EnableChat = chatOn ?? plugin.Configuration.EnableChat;
        plugin.Configuration.ListUsersForSharing = names ?? plugin.Configuration.ListUsersForSharing;
        plugin.SaveConfiguration();
    }

    /// <summary>The settings page: chat, writing, opening clips and metadata editors.</summary>
    public static LogicSettingsPage Page(ChatKeepingSettings chats, IReadOnlyList<Nitrate.Companion.Metadata.EditorScope> editors, bool chatOn = true, bool namesListed = true, Nitrate.Companion.Openings.OpeningSettings? openings = null, Nitrate.Companion.Overnight.OvernightSettings? hours = null, Nitrate.Companion.Openings.OpeningSettings? moments = null, bool cutoutsOn = true) => new(new[]
    {
        new LogicSettingsSection(
            "Chat",
            "People chat while they watch: in a watch group's conversation, or in their own Individual one, which they can share. Each conversation (a thread in the apps) belongs to one title, and anyone can start a new one and replay the earlier ones. Everyone reads only what they were there for.",
            new[]
            {
                new LogicSetting(ChatOn, "Chat while watching", "When this is off, the Nitrate apps show no chat and nothing new is kept. Conversations kept so far stay, under the rules below.", "check", JsonSerializer.SerializeToElement(chatOn)),
                new LogicSetting(ChatDays, "Delete conversations after (days)", "Counted from a conversation's newest message, so one still going is never cut short. This applies to group and Individual conversations alike. The default is 3650 (ten years); 0 keeps them forever.", "number", JsonSerializer.SerializeToElement(chats.DeleteAfterDays)),
                new LogicSetting(ChatKeepFrom, "Always keep conversations with these people", "A conversation with a message from anyone ticked here is never deleted, for example to remember someone. A conversation marked as a favourite (the heart in the apps) is never deleted either.", "users", JsonSerializer.SerializeToElement(chats.Kept.Select(g => g.ToString("D")).ToList())),
            }),
        new LogicSettingsSection(
            "Writing",
            string.Empty,
            new[]
            {
                new LogicSetting(ScriptNames, "Show everyone's names when sharing a script", "When this is off, people invite others by typing their exact user name.", "check", JsonSerializer.SerializeToElement(namesListed)),
            }),
        OvernightSection(openings ?? new Nitrate.Companion.Openings.OpeningSettings(), hours ?? new Nitrate.Companion.Overnight.OvernightSettings(), moments ?? new Nitrate.Companion.Openings.OpeningSettings(MaxMegabytes: Nitrate.Companion.Moments.MomentStore.DefaultMegabytes), cutoutsOn),
        new LogicSettingsSection(
            "Metadata editors",
            "People ticked here can edit titles' details, matches and images, and refresh them in Nitrate's apps, as an administrator can (but never files or paths). Every change is logged, and an administrator can undo detail changes from the log.",
            new[]
            {
                new LogicSetting(MetadataEditors, "Metadata editors", "Someone ticked here can edit every library; to limit someone to certain libraries, choose them in a Nitrate app (Settings, Metadata editors).", "users", JsonSerializer.SerializeToElement(editors.Select(e => e.UserId.ToString("D")).ToList())),
            },
            "people"),
    });

    /// <summary>
    /// Clips and cutouts, one section (<see cref="Nitrate.Companion.Overnight.OvernightWork"/>): the hours, then
    /// each kind the overnight work makes, which the apps show together (Settings, Clips and cutouts).
    /// </summary>
    private static LogicSettingsSection OvernightSection(Nitrate.Companion.Openings.OpeningSettings openings, Nitrate.Companion.Overnight.OvernightSettings hours, Nitrate.Companion.Openings.OpeningSettings moments, bool cutoutsOn) => new LogicSettingsSection(
        "Clips and cutouts",
        "What the Companion makes from the library's own files for the Nitrate apps: title cutouts (characters cut out of backdrops and frames), opening clips (each show's opening titles) and moments (a short clip from early in each film or show, and later ones from a show's episodes). Never a trailer. Anything taken from an episode is shown to a person only once they have watched that far, so nothing is spoiled. Behind a show, its opening plays until someone reaches a later moment, then the latest moment they have reached. Work happens only during the hours below, one piece at a time at the lowest priority, and stops whenever anyone plays anything. Every clip and cutout is checked first, frame by frame and by its subtitles' sound cues, and anything showing violence or nudity is left out; the check is strict, so a tense but harmless scene is sometimes left out too. In the Nitrate apps (Settings, While watching, Clips and cutouts, or a title's details page), an administrator can look at everything made for a title, make it again now, turn it off for one title, remove one clip or cutout for everyone, and restore what was removed; anyone can hide a clip for themselves.",
        new[]
        {
            new LogicSetting(OvernightStart, "Start at (hour, 0 to 23)", "Server time. The default is 2.", "number", JsonSerializer.SerializeToElement(hours.StartHour)),
            new LogicSetting(OvernightEnd, "Stop by (hour, 0 to 23)", "Server time; a piece being made is finished. The default is 6. The same hour as the start allows any time.", "number", JsonSerializer.SerializeToElement(hours.EndHour)),
            new LogicSetting(CutoutsOn, "Make cutouts", "For Nitrate's title themes and the player's menus: a title's characters cut out of its own backdrops and frames, for titles someone has opened. They take at most 250 MB together. When this is off, the apps show no cutouts; those made so far are kept.", "check", JsonSerializer.SerializeToElement(cutoutsOn)),
            new LogicSetting(OpeningsOn, "Make opening clips", "Each show's opening titles, from its first season, as a short, silent 720p clip. A show needs its opening marked for Skip Intro (Nitrate's \"Find intros\" task, or another intro plugin). When this is off, the apps show no openings; clips made so far are kept.", "check", JsonSerializer.SerializeToElement(openings.On)),
            new LogicSetting(OpeningsSpace, "Space for opening clips (MB)", "A clip takes up to about 11 MB. Shows are made in order: those someone is watching or marked a favourite, then the acclaimed (rated 7.5 or higher, or 80% by critics, or in a collection whose best is), then those added in the last 30 days, then the rest, best rated first, and last those everyone has finished. Past this, a show gives up its clip only to one ranked clearly higher, and isn't made again for 30 days unless it moves up. The default is 2048.", "number", JsonSerializer.SerializeToElement(openings.MaxMegabytes)),
            new LogicSetting(MomentsOn, "Make moments", "20-second moments from early in each film, or in a show's first episode, chosen by what their frames show. For titles someone is watching, marked a favourite or acclaimed, a film gets five (a different one each visit) and a show later moments from up to 12 episodes spread through it, each shown to a person only once they have watched that far. When this is off, the apps show no moments; those made so far are kept.", "check", JsonSerializer.SerializeToElement(moments.On)),
            new LogicSetting(MomentsSpace, "Space for moments (MB)", "A moment takes about 2 to 4 MB. Titles are made in the same order as opening clips; only those being watched, marked a favourite or acclaimed get a film's five moments and a show's later ones. Past this, later moments give way first, then a title gives up its moment only to one ranked clearly higher, and isn't made again for 30 days unless it moves up. The default is 1024.", "number", JsonSerializer.SerializeToElement(moments.MaxMegabytes)),
        });

    // Ticked: an editor (a new one edits every library; one already an editor keeps their libraries). Unticked: not an editor.
    private void SaveEditors(IReadOnlyCollection<Guid> chosen)
    {
        var now = _editors.Editors();
        foreach (var editor in now.Where(e => !chosen.Contains(e.UserId)))
        {
            _editors.Remove(editor.UserId);
        }

        foreach (var user in chosen.Distinct().Where(u => now.All(e => e.UserId != u) && _users.GetUserById(u) is not null))
        {
            _editors.Put(new Nitrate.Companion.Metadata.EditorScope(user, true, []));
        }
    }

    private ActionResult? Admin()
    {
        var user = Guid.TryParse(User.FindFirst(UserIdClaim)?.Value, out var id) ? _users.GetUserById(id) : null;
        if (user is null)
        {
            return Unauthorized();
        }

        return user.HasPermission(PermissionKind.IsAdministrator) ? null : StatusCode(StatusCodes.Status403Forbidden);
    }
}
