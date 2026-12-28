using System.Xml.Linq;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Common.Plugins;

namespace Nitrate.Companion.WatchOrders;

/// <summary>
/// The Watch Order Playlists plugin, whose work this is now. While the server still runs it, nothing
/// is done here: the two would undo each other's changes. Its settings are read from its files, which
/// stay when it's uninstalled.
/// </summary>
public class OldPlugin
{
    private const string Name = "Jellyfin.Plugin.WatchOrder";
    private static readonly Guid Id = Guid.Parse("6f0c9a51-2b7e-4d8a-9c3f-1e5a7b2d4c60");
    private readonly Func<bool> _running;
    private readonly string _settings;

    /// <summary>Initializes a new instance of the <see cref="OldPlugin"/> class.</summary>
    public OldPlugin(IPluginManager plugins, IApplicationPaths paths)
        : this(() => plugins.GetPlugin(Id)?.Instance is not null, Path.Combine(paths.PluginConfigurationsPath, Name + ".xml"), Path.Combine(paths.PluginsPath, Name))
    {
    }

    /// <summary>Initializes a new instance of the <see cref="OldPlugin"/> class, with its settings file and data folder.</summary>
    public OldPlugin(Func<bool> running, string settings, string data)
    {
        _running = running;
        _settings = settings;
        DataFolder = data;
    }

    /// <summary>What was set in it.</summary>
    /// <param name="Lists">The lists ticked.</param>
    /// <param name="People">Who they're for (none: the first admin).</param>
    /// <param name="Without">"userId|List" for lists someone was left out of.</param>
    /// <param name="Recommended">Lists marked Recommended.</param>
    /// <param name="HideMissing">Lists whose missing label is off.</param>
    /// <param name="Aliases">Its series aliases.</param>
    /// <param name="StartAtNext">Whether its playlists drop watched titles from the front.</param>
    public sealed record Choices(
        IReadOnlyList<string> Lists,
        IReadOnlyList<Guid> People,
        IReadOnlySet<string> Without,
        IReadOnlyList<string> Recommended,
        IReadOnlyList<string> HideMissing,
        string Aliases,
        bool StartAtNext);

    /// <summary>Whether the server runs it.</summary>
    public bool Running => _running();

    /// <summary>Its data folder, with the admin's own lists in "own".</summary>
    public string DataFolder { get; }

    /// <summary>Its settings, or null when it was never here.</summary>
    public Choices? Read()
    {
        XElement root;
        try
        {
            if (!File.Exists(_settings) || XDocument.Load(_settings).Root is not { } r)
            {
                return null;
            }

            root = r;
        }
        catch (Exception e) when (e is IOException or System.Xml.XmlException or UnauthorizedAccessException)
        {
            return null;
        }

        bool Is(string name, bool otherwise = false) => bool.TryParse(root.Element(name)?.Value, out var v) ? v : otherwise;
        List<string> Many(string name) => root.Element(name)?.Elements().Select(e => e.Value.Trim()).Where(v => v.Length > 0).ToList() ?? [];

        var lists = Many("EnabledLists");
        if (Is("EnableArrowverse", true))
        {
            lists.Add(ArrowverseSource.PlaylistName);
        }

        foreach (var order in Enum.GetValues<McuOrder>())
        {
            if (Is("EnableMcu" + order, order == McuOrder.Release))
            {
                lists.Add(McuSource.PlaylistName(order, false));
            }

            if (Is("EnableMcu" + order + "Extended"))
            {
                lists.Add(McuSource.PlaylistName(order, true));
            }
        }

        var people = Many("UserIds");
        return new Choices(
            lists,
            (people.Count > 0 ? people : [root.Element("OwnerUserId")?.Value ?? string.Empty]).Select(p => Guid.TryParse(p, out var id) ? id : Guid.Empty).Where(id => id != Guid.Empty).Distinct().ToList(),
            Many("ExcludedUserPlaylists").Select(x => x.Split('|', 2)).Where(x => x.Length == 2 && Guid.TryParse(x[0], out _))
                .Select(x => Without(Guid.Parse(x[0]), x[1].Trim())).ToHashSet(StringComparer.OrdinalIgnoreCase),
            Many("RecommendedPlaylists"),
            Many("HideMissingPlaylists"),
            root.Element("SeriesAliases")?.Value ?? string.Empty,
            Is("RemoveWatched", true));
    }

    /// <summary>How a list someone is left out of is written.</summary>
    public static string Without(Guid person, string list) => person.ToString("N") + "|" + list;

    /// <summary>Copies the admin's own lists into [folder] (never over one already there).</summary>
    public void CopyOwnLists(string folder)
    {
        var from = Path.Combine(DataFolder, "own");
        if (!Directory.Exists(from))
        {
            return;
        }

        Directory.CreateDirectory(folder);
        foreach (var file in Directory.EnumerateFiles(from, "*.txt"))
        {
            var to = Path.Combine(folder, Path.GetFileName(file));
            if (!File.Exists(to))
            {
                File.Copy(file, to);
            }
        }
    }
}
