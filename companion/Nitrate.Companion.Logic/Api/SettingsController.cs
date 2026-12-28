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

    /// <summary>"Keep playlists in watch orders".</summary>
    public const string WatchOrdersOn = "WatchOrders.On";

    /// <summary>"Make a collection for each franchise".</summary>
    public const string FranchisesOn = "Franchises.On";

    /// <summary>"At least this many titles".</summary>
    public const string FranchisesLeast = "Franchises.Least";

    /// <summary>"Studios' films and other lists too".</summary>
    public const string FranchisesLists = "Franchises.Lists";

    /// <summary>"Replace other tools' collections".</summary>
    public const string FranchisesReplace = "Franchises.Replace";

    /// <summary>"Delete them when this is turned off".</summary>
    public const string FranchisesDelete = "Franchises.DeleteWhenOff";

    private const string UserIdClaim = "Jellyfin-UserId";
    private readonly IUserManager _users;
    private readonly ChatKeeping _chats;
    private readonly Nitrate.Companion.Metadata.MetadataEditorStore _editors;
    private readonly Nitrate.Companion.Franchises.FranchiseStore _franchises;
    private readonly MediaBrowser.Model.Tasks.ITaskManager _tasks;
    private readonly Nitrate.Companion.WatchOrders.WatchOrderStore _orders;

    /// <summary>Initializes a new instance of the <see cref="SettingsController"/> class.</summary>
    public SettingsController(IUserManager users, ChatKeeping chats, Nitrate.Companion.Metadata.MetadataEditorStore editors, Nitrate.Companion.Franchises.FranchiseStore franchises, MediaBrowser.Model.Tasks.ITaskManager tasks, Nitrate.Companion.WatchOrders.WatchOrderStore orders)
    {
        _orders = orders;
        _editors = editors;
        _franchises = franchises;
        _tasks = tasks;
        _users = users;
        _chats = chats;
    }

    /// <summary>The settings as they are now, by section.</summary>
    [HttpGet]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status403Forbidden)]
    public ActionResult<LogicSettingsPage> Get() => Admin() is { } refused ? refused : Page(_chats.Settings, _editors.Editors(), ChatIsOn, NamesListed, _franchises.Settings, _orders.Settings.On);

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
        var franchises = _franchises.Settings;
        List<Guid>? editors = null;
        bool? chatOn = null, names = null, orders = null;
        try
        {
            if (post.Values.TryGetValue(ChatDays, out var days))
            {
                settings = settings with { DeleteAfterDays = Whole(days) };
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

            if (post.Values.TryGetValue(WatchOrdersOn, out var ordered))
            {
                orders = ordered.GetBoolean();
            }

            franchises = franchises with
            {
                On = post.Values.TryGetValue(FranchisesOn, out var made) ? made.GetBoolean() : franchises.On,
                Least = post.Values.TryGetValue(FranchisesLeast, out var least) ? Math.Clamp(Whole(least), 2, 50) : franchises.Least,
                Lists = post.Values.TryGetValue(FranchisesLists, out var lists) ? lists.GetBoolean() : franchises.Lists,
                Replace = post.Values.TryGetValue(FranchisesReplace, out var replace) ? replace.GetBoolean() : franchises.Replace,
                DeleteWhenOff = post.Values.TryGetValue(FranchisesDelete, out var delete) ? delete.GetBoolean() : franchises.DeleteWhenOff,
            };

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
        if (editors is not null)
        {
            SaveEditors(editors);
        }

        SavePlugin(chatOn, names);
        var changed = franchises != _franchises.Settings;
        if (changed)
        {
            _franchises.Settings = franchises;
        }

        if (orders is { } wanted && wanted != _orders.Settings.On)
        {
            _orders.Settings = _orders.Settings with { On = wanted };
            changed = true;
        }

        if (changed)
        {
            // Made (or deleted) now rather than tonight.
            Nitrate.Companion.SmartCollections.SmartCollectionWatcher.RunNow(_tasks);
        }

        return Page(_chats.Settings, _editors.Editors(), ChatIsOn, NamesListed, _franchises.Settings, _orders.Settings.On);
    }

    private static int Whole(JsonElement value) => value.ValueKind switch
    {
        JsonValueKind.String => int.TryParse(value.GetString(), out var n) ? n : 0,
        JsonValueKind.Number => value.GetInt32(),
        _ => 0,
    };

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

    /// <summary>The settings page: chat, writing and metadata editors.</summary>
    public static LogicSettingsPage Page(ChatKeepingSettings chats, IReadOnlyList<Nitrate.Companion.Metadata.EditorScope> editors, bool chatOn = true, bool namesListed = true, Nitrate.Companion.Franchises.FranchiseSettings? franchises = null, bool watchOrders = false) => new(new[]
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
        new LogicSettingsSection(
            "Metadata editors",
            "People ticked here can edit titles' details, matches and images, and refresh them in Nitrate's apps, as an administrator can (but never files or paths). Every change is logged, and an administrator can undo detail changes from the log.",
            new[]
            {
                new LogicSetting(MetadataEditors, "Metadata editors", "Someone ticked here can edit every library; to limit someone to certain libraries, choose them in a Nitrate app (Settings, Metadata editors).", "users", JsonSerializer.SerializeToElement(editors.Select(e => e.UserId.ToString("D")).ToList())),
            },
            "people"),
        new LogicSettingsSection(
            "Franchise collections",
            "An ordinary Jellyfin collection for each franchise in your libraries, films and shows together, such as every Star Wars film and series. They come from the Nitrate Metadata DB plugin; a title it has in no collection goes by the TMDB or TheTVDB collection in its own metadata. Your changes stay: a title you take out isn't put back, one you add stays, and a collection you rename or delete is left that way. They are updated every night and ten minutes after titles are added or removed.",
            Franchise(franchises ?? new Nitrate.Companion.Franchises.FranchiseSettings()),
            "collections"),
        new LogicSettingsSection(
            "Watch orders",
            "Playlists that put a franchise's films and episodes in the order to watch them, such as Star Wars by release or by story. The orders come from the Watch Order Playlists project on GitHub, checked for updates once a day. They hold no episode titles or summaries. If the Watch Order Playlists plugin is installed, uninstall it and restart Jellyfin: its playlists and settings are taken over, and everyone keeps their place.",
            new[]
            {
                new LogicSetting(WatchOrdersOn, "Keep playlists in watch orders", "Each person chooses which orders to follow and gets a private playlist of each. Turning this off leaves the playlists as they are.", "check", JsonSerializer.SerializeToElement(watchOrders)),
            },
            "collections"),
    });

    private static LogicSetting[] Franchise(Nitrate.Companion.Franchises.FranchiseSettings f) => new[]
    {
        new LogicSetting(FranchisesOn, "Make a collection for each franchise", "The first ones are made as soon as you save. Turning this off and on again also brings back collections and titles you removed.", "check", JsonSerializer.SerializeToElement(f.On)),
        new LogicSetting(FranchisesLeast, "Fewest titles in a collection", "A franchise gets a collection once your libraries have this many of its titles. The default is 2, which is also the fewest.", "number", JsonSerializer.SerializeToElement(f.Least)),
        new LogicSetting(FranchisesLists, "Include studio lists", "Also makes collections of a studio's films and similar lists, such as Pixar films.", "check", JsonSerializer.SerializeToElement(f.Lists)),
        new LogicSetting(FranchisesReplace, "Replace collections made by other tools", "Deletes a collection that Jellyfin or another plugin made from TMDB or TheTVDB when a franchise collection has everything in it. Collections you made yourself, someone's favourites and those a watch group uses are kept, and no film or show is ever deleted. Turn those tools off as well (in each library, \"Automatically add to collection\"), or they will make theirs again.", "check", JsonSerializer.SerializeToElement(f.Replace)),
        new LogicSetting(FranchisesDelete, "Delete them when this is turned off", "Otherwise they stay as ordinary collections. Any you added a title to yourself are kept.", "check", JsonSerializer.SerializeToElement(f.DeleteWhenOff)),
    };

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
