using System.Globalization;
using System.Reflection;
using System.Text.RegularExpressions;
using Jellyfin.Database.Implementations;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Common.Extensions;
using MediaBrowser.Model.Tasks;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace Raven.Companion;

/// <summary>
/// Where the plugin keeps its files in the server's data and cache folders. Always asked here, never
/// put together elsewhere: a folder still under its first name because it couldn't be moved goes on
/// being used there, so nothing in it is ever missing.
/// </summary>
public static class CompanionFolders
{
    /// <summary>The folder's name.</summary>
    public const string Name = "raven-companion";

    /// <summary>Its name until December 2026.</summary>
    public const string First = "nitrate-companion";

    /// <summary>What must last: the database, shared scripts, channels, downloaded logic.</summary>
    public static string Data(IApplicationPaths paths) => In(paths.DataPath);

    /// <summary>What can be made again.</summary>
    public static string Cache(IApplicationPaths paths) => In(paths.CachePath);

    private static string In(string parent)
    {
        var (now, first) = (Path.Combine(parent, Name), Path.Combine(parent, First));
        return !Directory.Exists(now) && Directory.Exists(first) ? first : now;
    }

    /// <summary>Moves the folder in [parent] to its name now; whether there was one to move.</summary>
    internal static bool Move(string parent)
    {
        var (now, first) = (Path.Combine(parent, Name), Path.Combine(parent, First));
        if (!Directory.Exists(first) || (Directory.Exists(now) && Directory.EnumerateFileSystemEntries(now).Any()))
        {
            return false;
        }

        if (Directory.Exists(now))
        {
            Directory.Delete(now);
        }

        Directory.Move(first, now);
        return true;
    }
}

/// <summary>
/// Carries over the files Jellyfin and the plugin kept under the plugin's first name (Nitrate, until
/// December 2026): its folders, its settings, and its scheduled tasks' schedules and history. Done as
/// the plugin is made, which is before the server reads any of them. Nothing to do from the second
/// start on. What is in Jellyfin's database is <see cref="KeptRenamed"/>'s.
/// </summary>
public static class FirstNames
{
    /// <summary>Gets what was done or went wrong, for the log once there is one.</summary>
    internal static List<(string Said, Exception? Wrong)> Log { get; } = [];

    /// <summary>Moves everything; each part by itself, so none keeps another from being moved.</summary>
    public static void Move(IApplicationPaths paths, Assembly plugin)
    {
        foreach (var parent in new[] { paths.DataPath, paths.CachePath }.Where(p => !string.IsNullOrEmpty(p)).Distinct())
        {
            Try(Path.Combine(parent, CompanionFolders.First), () => CompanionFolders.Move(parent) ? 1 : 0);
        }

        if (!string.IsNullOrEmpty(paths.PluginConfigurationsPath))
        {
            // Jellyfin names it after the assembly.
            var settings = plugin.GetName().Name + ".xml";
            Try("the plugin's settings", () => MoveFile(Path.Combine(paths.PluginConfigurationsPath, First(settings)), Path.Combine(paths.PluginConfigurationsPath, settings)));
        }

        var tasks = plugin.GetTypes().Where(t => !t.IsAbstract && typeof(IScheduledTask).IsAssignableFrom(t)).Select(t => t.FullName!).ToList();
        foreach (var folder in new[] { paths.ConfigurationDirectoryPath, paths.DataPath }.Where(p => !string.IsNullOrEmpty(p)))
        {
            Try("the scheduled tasks in " + folder, () => tasks.Sum(name =>
                MoveFile(Path.Combine(folder, "ScheduledTasks", TaskFile(First(name))), Path.Combine(folder, "ScheduledTasks", TaskFile(name)))));
        }
    }

    /// <summary>What [name] (an assembly's, or a type's with its namespace) was called at first.</summary>
    internal static string First(string name) =>
        name.StartsWith("Raven.", StringComparison.Ordinal) ? "Nitrate." + name["Raven.".Length..] : name;

    /// <summary>The file Jellyfin keeps a task's schedule or history in (its ScheduledTaskWorker).</summary>
    internal static string TaskFile(string typeName) => typeName.GetMD5().ToString("D", CultureInfo.InvariantCulture) + ".js";

    private static int MoveFile(string from, string to)
    {
        if (from == to || !File.Exists(from) || File.Exists(to))
        {
            return 0;
        }

        File.Move(from, to);
        return 1;
    }

    private static void Try(string what, Func<int> move)
    {
        try
        {
            if (move() is > 0 and var moved)
            {
                Log.Add(($"moved {what} to the plugin's new name ({moved})", null));
            }
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            Log.Add(($"couldn't move {what} to the plugin's new name; trying again at the next start", e));
        }
    }
}

/// <summary>
/// Carries over what Jellyfin's database keeps by the apps' and the plugin's first name, as the server
/// starts: the apps' synced settings, device backups and scripts (Jellyfin's display preferences, by an
/// id made from a name), the marks on collections and watch groups' playlists (kept as provider ids),
/// and where the watch orders' covers are. Nothing to do from the second start on.
/// </summary>
public sealed partial class KeptRenamed : IHostedService
{
    private const string First = "nitrate";
    private const string Now = "raven";

    /// <summary>The names whose whole is known; a device's or a saved backup's has an id after it.</summary>
    private static readonly string[] Whole = ["", "-display", "-writing", "-devices"];

    /// <summary>The marks on Jellyfin's items: from, to.</summary>
    internal static readonly (string From, string To)[] Marks = [("NitrateFranchise", "RavenFranchise"), ("NitrateGroup", "RavenGroup")];

    private readonly IDbContextFactory<JellyfinDbContext> _database;
    private readonly IApplicationPaths _paths;
    private readonly ILogger<KeptRenamed> _log;

    /// <summary>Initializes a new instance of the <see cref="KeptRenamed"/> class.</summary>
    public KeptRenamed(IDbContextFactory<JellyfinDbContext> database, IApplicationPaths paths, ILogger<KeptRenamed> log)
    {
        _database = database;
        _paths = paths;
        _log = log;
    }

    /// <inheritdoc />
    public async Task StartAsync(CancellationToken cancellationToken)
    {
        foreach (var (said, wrong) in FirstNames.Log)
        {
            _log.Log(wrong is null ? LogLevel.Information : LogLevel.Warning, wrong, "Raven Companion: {Said}", said);
        }

        FirstNames.Log.Clear();
        await Part("the apps' saved settings", PreferencesAsync, cancellationToken).ConfigureAwait(false);
        await Part("the marks on collections and playlists", MarksAsync, cancellationToken).ConfigureAwait(false);
        await Part("the covers of the watch orders' playlists", CoversAsync, cancellationToken).ConfigureAwait(false);
    }

    /// <inheritdoc />
    public Task StopAsync(CancellationToken cancellationToken) => Task.CompletedTask;

    /// <summary>By itself: neither may keep the server or the other from its work.</summary>
    private async Task Part(string what, Func<JellyfinDbContext, CancellationToken, Task<int>> move, CancellationToken cancellationToken)
    {
        try
        {
            var database = await _database.CreateDbContextAsync(cancellationToken).ConfigureAwait(false);
            await using (database.ConfigureAwait(false))
            {
                if (await move(database, cancellationToken).ConfigureAwait(false) is > 0 and var moved)
                {
                    _log.LogInformation("Raven Companion: {What} now go by the new name ({Count})", what, moved);
                }
            }
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            _log.LogWarning(e, "Raven Companion: couldn't move {What} to the new name; trying again at the next start", what);
        }
    }

    private async Task<int> PreferencesAsync(JellyfinDbContext database, CancellationToken cancellationToken)
    {
        var settings = await database.CustomItemDisplayPreferences.Where(p => p.Client == First).ToListAsync(cancellationToken).ConfigureAwait(false);
        var pages = await database.DisplayPreferences.Where(p => p.Client == First).ToListAsync(cancellationToken).ConfigureAwait(false);
        if (settings.Count == 0 && pages.Count == 0)
        {
            return 0;
        }

        var there = (await database.CustomItemDisplayPreferences.Where(p => p.Client == Now).Select(p => new { p.UserId, p.ItemId, p.Key }).ToListAsync(cancellationToken).ConfigureAwait(false))
            .Select(p => (p.UserId, p.ItemId, p.Key)).ToHashSet();
        var pagesThere = (await database.DisplayPreferences.Where(p => p.Client == Now).Select(p => new { p.UserId, p.ItemId }).ToListAsync(cancellationToken).ConfigureAwait(false))
            .Select(p => (p.UserId, p.ItemId)).ToHashSet();
        var ids = Ids(settings.Select(p => p.Key).Concat(settings.Select(p => p.Value).OfType<string>()));
        var unknown = 0;
        foreach (var p in settings)
        {
            if (!ids.TryGetValue(p.ItemId, out var id))
            {
                unknown++;
            }
            else if (there.Contains((p.UserId, id, p.Key)))
            {
                // Set in the new app already: that choice is the later one.
                database.Remove(p);
            }
            else
            {
                // Scripts are the person's own words: never touched.
                var words = p.ItemId == (First + "-writing").GetMD5();
                (p.ItemId, p.Client, p.Value) = (id, Now, words ? p.Value : Renamed(p.Value));
            }
        }

        foreach (var p in pages)
        {
            if (!ids.TryGetValue(p.ItemId, out var id))
            {
                continue;
            }

            if (pagesThere.Contains((p.UserId, id)))
            {
                database.Remove(p);
            }
            else
            {
                (p.ItemId, p.Client) = (id, Now);
            }
        }

        if (unknown > 0)
        {
            _log.LogWarning("Raven Companion: {Count} of the apps' saved settings are of something unknown and stay under the first name", unknown);
        }

        await database.SaveChangesAsync(cancellationToken).ConfigureAwait(false);
        return settings.Count - unknown;
    }

    private static async Task<int> MarksAsync(JellyfinDbContext database, CancellationToken cancellationToken)
    {
        var moved = 0;
        foreach (var (from, to) in Marks)
        {
            var both = database.BaseItemProviders.Where(p => p.ProviderId == from && database.BaseItemProviders.Any(q => q.ItemId == p.ItemId && q.ProviderId == to));
            await both.ExecuteDeleteAsync(cancellationToken).ConfigureAwait(false);
            moved += await database.BaseItemProviders.Where(p => p.ProviderId == from)
                .ExecuteUpdateAsync(s => s.SetProperty(p => p.ProviderId, to), cancellationToken).ConfigureAwait(false);
        }

        return moved;
    }

    /// <summary>Playlists' covers are kept in the plugin's folder, and Jellyfin keeps where each one is.</summary>
    private async Task<int> CoversAsync(JellyfinDbContext database, CancellationToken cancellationToken)
    {
        if (Path.GetFileName(CompanionFolders.Data(_paths)) != CompanionFolders.Name)
        {
            return 0;
        }

        // Its path as it is, or (as Jellyfin writes one in its own folders) after "%AppDataPath%".
        var covers = await database.BaseItemImageInfos.Where(i => i.Path.Contains("/" + CompanionFolders.First + "/") || i.Path.Contains("\\" + CompanionFolders.First + "\\"))
            .ToListAsync(cancellationToken).ConfigureAwait(false);
        foreach (var cover in covers)
        {
            cover.Path = cover.Path.Replace(CompanionFolders.First, CompanionFolders.Name, StringComparison.Ordinal);
        }

        await database.SaveChangesAsync(cancellationToken).ConfigureAwait(false);
        return covers.Count;
    }

    /// <summary>
    /// The new id for each old one. Jellyfin keeps only a hash of the name, so the names with a device's
    /// or a display profile's id in them are made again from the ids found in [texts], what is kept there.
    /// </summary>
    internal static Dictionary<Guid, Guid> Ids(IEnumerable<string> texts)
    {
        var ids = new Dictionary<Guid, Guid>();
        void Add(string rest) => ids[(First + rest).GetMD5()] = (Now + rest).GetMD5();
        foreach (var rest in Whole)
        {
            Add(rest);
        }

        foreach (var text in texts)
        {
            // The list of backups goes by the devices' ids; a backup itself says whose it is.
            foreach (var id in OwnerId().Matches(text).Select(m => m.Groups[1].Value).Append(text).Where(id => id.Length <= 200).Distinct())
            {
                Add("-saved-" + id);
                var device = new string(id.Where(c => char.IsLetterOrDigit(c) || c == '-').ToArray());
                Add("-device-" + device[..Math.Min(64, device.Length)]);
            }
        }

        return ids;
    }

    /// <summary>[value] with the settings' and decoders' names in it as they are now (a device's backup holds its settings by name).</summary>
    internal static string? Renamed(string? value) => value is null ? null : InSettings().Replace(value, m => m.Value == "NITRATE" ? "RAVEN" : Now);

    [GeneratedRegex("\"(?:deviceId|profileId)\"\\s*:\\s*\"([^\"\\\\]+)\"")]
    private static partial Regex OwnerId();

    // nitrateDecoder, nitrate.ffmpeg.h264, "nitrate", NITRATE_SOFTWARE: names, never the word in a sentence.
    [GeneratedRegex("(?<![A-Za-z])(?:nitrate(?=[A-Z|\"\\\\]|\\.ffmpeg)|NITRATE(?=[_\"\\\\]))")]
    private static partial Regex InSettings();
}
