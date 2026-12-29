using MediaBrowser.Common.Configuration;
using MediaBrowser.Common.Plugins;
using MediaBrowser.Model.Plugins;
using MediaBrowser.Model.Serialization;
using Raven.Companion.Configuration;

namespace Raven.Companion;

/// <summary>
/// Raven Companion: server-side features for the Raven apps that Jellyfin has no API for,
/// starting with chat during watch-together sessions.
/// </summary>
public class Plugin : BasePlugin<PluginConfiguration>, IHasWebPages
{
    /// <summary>The plugin's id. Jellyfin stores its settings under it: never change it.</summary>
    public static readonly Guid PluginId = Guid.Parse("04250121-a5d6-40da-99fc-242a178b3d2c");

    /// <summary>Initializes a new instance of the <see cref="Plugin"/> class.</summary>
    public Plugin(IApplicationPaths applicationPaths, IXmlSerializer xmlSerializer)
        : base(applicationPaths, xmlSerializer)
    {
        // Before anything reads the settings or opens a file, and before the server reads its tasks' schedules.
        FirstNames.Move(applicationPaths, typeof(Plugin).Assembly);
        Instance = this;
    }

    /// <summary>Gets the running plugin, once the server has loaded it.</summary>
    public static Plugin? Instance { get; private set; }

    /// <summary>The name in Jellyfin's lists. Changing it takes care: see <see cref="OwnName"/>.</summary>
    public override string Name => OwnName.Shown;

    /// <inheritdoc />
    public override Guid Id => PluginId;

    /// <inheritdoc />
    public override string Description => "Chat during watch-together sessions, shared screenplays, single sign-on and channels for the Raven apps.";

    /// <summary>Gets or sets the updater, once the server has started it: it knows the versions running.</summary>
    internal Updates.SelfUpdater? Updater { get; set; }

    /// <summary>What Jellyfin's plugin page shows: the version and description with the running logic in them (<see cref="Updates.ShownVersion"/>).</summary>
    public override PluginInfo GetPluginInfo()
    {
        var info = base.GetPluginInfo();
        Updater?.Show(info);
        return info;
    }

    /// <inheritdoc />
    public IEnumerable<PluginPageInfo> GetPages() => new[]
    {
        new PluginPageInfo { Name = Name, EmbeddedResourcePath = GetType().Namespace + ".Configuration.configPage.html" },
    };
}
