using Jellyfin.Database.Implementations;
using MediaBrowser.Common.Extensions;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Configuration;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion;

/// <summary>
/// The plugin's name in Jellyfin, and the one it had first. Jellyfin 12.4 finds a plugin's updates by
/// its id, but at a start it takes copies for versions of one plugin (loading the newest, deleting the
/// rest) only when the names in their <c>meta.json</c> are the same. So a package always carries
/// <see cref="First"/> there, which every copy installed before the change has; Jellyfin writes
/// <see cref="Shown"/> over it when the plugin first loads; and <see cref="Updates.SelfUpdater"/> gives
/// a version waiting for a restart the running copy's name.
/// </summary>
public static class OwnName
{
    /// <summary>What Jellyfin lists the plugin and its media segment provider as.</summary>
    public const string Shown = "Raven Companion";

    /// <summary>The name until December 2026, still in every package's <c>meta.json</c> (tools/companion-manifest.py).</summary>
    public const string First = "Nitrate Companion";

    /// <summary>The id Jellyfin keeps a segment provider's segments under (its MediaSegmentManager.GetProviderId).</summary>
    public static string SegmentsId(string name) =>
        name.ToLowerInvariant().GetMD5().ToString("N", System.Globalization.CultureInfo.InvariantCulture);

    /// <summary>[names] with the first name (or its id) as the new one, in its place; the same array when it isn't there.</summary>
    public static string[] Renamed(string[] names)
    {
        static string New(string name) =>
            string.Equals(name, First, StringComparison.OrdinalIgnoreCase) ? Shown
            : string.Equals(name, SegmentsId(First), StringComparison.OrdinalIgnoreCase) ? SegmentsId(Shown)
            : name;
        return names.Any(n => New(n) != n) ? names.Select(New).Distinct(StringComparer.OrdinalIgnoreCase).ToArray() : names;
    }

    /// <summary>Renames the provider in one library's settings; whether anything changed.</summary>
    public static bool Rename(LibraryOptions options)
    {
        var disabled = Renamed(options.DisabledMediaSegmentProviders ?? []);
        var order = Renamed(options.MediaSegmentProviderOrder ?? []);
        var changed = !ReferenceEquals(disabled, options.DisabledMediaSegmentProviders ?? disabled) || !ReferenceEquals(order, options.MediaSegmentProviderOrder ?? order);
        if (changed)
        {
            options.DisabledMediaSegmentProviders = disabled;
            options.MediaSegmentProviderOrder = order;
        }

        return changed;
    }
}

/// <summary>
/// Carries what Jellyfin keeps under the segment provider's first name over to its new one, as the
/// server starts: the segments already found, and each library's choices. Nothing to do from the
/// second start on.
/// </summary>
public sealed class SegmentsRenamed : IHostedService
{
    private readonly ILibraryManager _library;
    private readonly IDbContextFactory<JellyfinDbContext> _database;
    private readonly ILogger<SegmentsRenamed> _log;

    /// <summary>Initializes a new instance of the <see cref="SegmentsRenamed"/> class.</summary>
    public SegmentsRenamed(ILibraryManager library, IDbContextFactory<JellyfinDbContext> database, ILogger<SegmentsRenamed> log)
    {
        _library = library;
        _database = database;
        _log = log;
    }

    /// <inheritdoc />
    public async Task StartAsync(CancellationToken cancellationToken)
    {
        // Each part by itself: neither may keep the server or the other from its work.
        try
        {
            var libraries = 0;
            foreach (var folder in _library.GetUserRootFolder().Children.OfType<CollectionFolder>())
            {
                var options = folder.GetLibraryOptions();
                if (OwnName.Rename(options))
                {
                    folder.UpdateLibraryOptions(options);
                    libraries++;
                }
            }

            if (libraries > 0)
            {
                _log.LogInformation("Raven Companion: its new name was put into {Count} libraries' settings", libraries);
            }
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            _log.LogWarning(e, "Raven Companion: couldn't put its new name into the libraries' settings");
        }

        try
        {
            var from = OwnName.SegmentsId(OwnName.First);
            var to = OwnName.SegmentsId(OwnName.Shown);
            var database = await _database.CreateDbContextAsync(cancellationToken).ConfigureAwait(false);
            await using (database.ConfigureAwait(false))
            {
                var moved = await database.MediaSegments.Where(s => s.SegmentProviderId == from)
                    .ExecuteUpdateAsync(s => s.SetProperty(x => x.SegmentProviderId, to), cancellationToken).ConfigureAwait(false);
                if (moved > 0)
                {
                    _log.LogInformation("Raven Companion: {Count} intros and credits found before now go by its new name", moved);
                }
            }
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            _log.LogWarning(e, "Raven Companion: couldn't move the intros and credits found before to its new name");
        }
    }

    /// <inheritdoc />
    public Task StopAsync(CancellationToken cancellationToken) => Task.CompletedTask;
}
