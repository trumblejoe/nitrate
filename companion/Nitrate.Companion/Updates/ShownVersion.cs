using Microsoft.AspNetCore.Builder;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Http;

namespace Nitrate.Companion.Updates;

/// <summary>
/// The version Jellyfin's plugin page shows. The logic updates without the plugin, so the plugin's own
/// number says little: the running logic's is shown once it is as new as the plugin or newer. Jellyfin
/// itself keeps the plugin's number (updates, restarts, the folder), and only the page is told the other.
/// </summary>
public static class ShownVersion
{
    /// <summary>
    /// The version to show for the running copy: the logic's when it's at least the plugin's, unless a newer
    /// copy waits for a restart (the page then has two copies, which it tells apart by their numbers).
    /// </summary>
    public static Version For(Version plugin, Version? logic, bool updateWaiting) =>
        logic is not null && logic >= plugin && !updateWaiting ? logic : plugin;

    /// <summary>Both versions and what the last look for updates found, added to the plugin's description.</summary>
    public static string Describe(string description, Version plugin, string? logic, DateTimeOffset? checkedAt, string? found)
    {
        var said = $"{description} Running now: plugin {plugin}, " + (logic is null ? "with no logic." : $"logic {logic}.");
        return checkedAt is { } at && !string.IsNullOrWhiteSpace(found)
            ? FormattableString.Invariant($"{said} Last check for updates ({at.ToLocalTime():yyyy-MM-dd HH:mm}, server time): {found}")
            : said;
    }

    /// <summary>
    /// Where a request about this plugin's shown version belongs. Jellyfin's page puts the version it was told
    /// into the paths that enable, disable and uninstall a plugin (<c>/Plugins/{id}/{version}/…</c>), and the
    /// server only knows the plugin's own. Null when the path is anything else, and when an installed copy
    /// really has that version.
    /// </summary>
    public static string? RealPath(string? path, Version? plugin, Version? logic, IEnumerable<Version> installed)
    {
        if (path is null || plugin is null || logic is null)
        {
            return null;
        }

        // The server's base URL, if it has one, may still be in front.
        var parts = path.Split('/');
        var at = Array.FindIndex(parts, p => p.Equals("Plugins", StringComparison.OrdinalIgnoreCase));
        if (at < 0 || at + 2 >= parts.Length
            || !Guid.TryParse(parts[at + 1], out var id) || id != Plugin.PluginId
            || !Version.TryParse(parts[at + 2], out var asked) || asked != logic || installed.Contains(asked))
        {
            return null;
        }

        parts[at + 2] = plugin.ToString();
        return string.Join('/', parts);
    }
}

/// <summary>Sends Jellyfin's requests about the shown version to the plugin's own (<see cref="ShownVersion.RealPath"/>), before routing.</summary>
public sealed class ShownVersionStartupFilter : IStartupFilter
{
    /// <inheritdoc />
    public Action<IApplicationBuilder> Configure(Action<IApplicationBuilder> next) => app =>
    {
        app.Use((HttpContext context, RequestDelegate go) =>
        {
            if (context.Request.Path.Value?.Contains("/Plugins/", StringComparison.OrdinalIgnoreCase) == true
                && Plugin.Instance?.Updater?.RealPath(context.Request.Path.Value) is { } real)
            {
                context.Request.Path = new PathString(real);
            }

            return go(context);
        });
        next(app);
    };
}
