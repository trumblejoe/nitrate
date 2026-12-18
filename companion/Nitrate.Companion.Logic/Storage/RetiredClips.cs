using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.Storage;

/// <summary>
/// Clears away what the retired title clips left on a server: the opening clips, moments and cutouts
/// the Companion once made overnight (their folders, their records and settings) and the two picture
/// models they used. Runs once each start and finds nothing after the first, so the space comes back
/// without the admin doing anything.
/// </summary>
public static class RetiredClips
{
    /// <summary>The folders under the Companion's data folder the clips were kept in.</summary>
    public static readonly string[] Folders = { "openings", "moments", "cutouts" };

    /// <summary>The picture models in the Companion's models folder (the speech models beside them stay).</summary>
    public static readonly string[] Models = { "birefnet-lite.onnx", "clip-vit-b32-vision-q8.onnx" };

    /// <summary>The database kinds the clips' records were kept under (results, pairs and records alike).</summary>
    public static readonly string[] Kinds = { "openings", "moments", "latermoments", "cutouts", "clipsoff", "cliphidden" };

    /// <summary>The clips' settings (pairs of kind <c>settings</c>).</summary>
    public static readonly string[] Settings = { "openings", "moments", "latermoments", "cutouts", "overnight" };

    /// <summary>Removes everything above from <paramref name="folder"/> (the Companion's data folder) and <paramref name="db"/>: how many bytes of files went.</summary>
    public static long Forget(CompanionDb? db, string folder)
    {
        long freed = 0;
        foreach (var name in Folders)
        {
            var path = Path.Combine(folder, name);
            if (Directory.Exists(path))
            {
                freed += new DirectoryInfo(path).EnumerateFiles("*", SearchOption.AllDirectories).Sum(f => f.Length);
                Directory.Delete(path, true);
            }
        }

        foreach (var name in Models)
        {
            var path = Path.Combine(folder, "models", name);
            if (File.Exists(path))
            {
                freed += new FileInfo(path).Length;
                File.Delete(path);
            }
        }

        if (db != null)
        {
            foreach (var kind in Kinds)
            {
                db.Execute("DELETE FROM results WHERE kind = $k", ("$k", kind));
                db.Execute("DELETE FROM pairs WHERE kind = $k", ("$k", kind));
                db.Execute("DELETE FROM records WHERE kind = $k", ("$k", kind));
            }

            foreach (var key in Settings)
            {
                db.DeletePair("settings", key);
            }
        }

        return freed;
    }
}

/// <summary>Runs <see cref="RetiredClips.Forget"/> once as the Companion starts, off the start's path.</summary>
public sealed class RetiredClipsCleaner(CompanionDb db, string folder, ILogger<RetiredClipsCleaner> log) : IHostedService
{
    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        _ = Task.Run(
            () =>
            {
                try
                {
                    var freed = RetiredClips.Forget(db, folder);
                    if (freed > 0)
                    {
                        log.LogInformation("Removed the retired title clips, cutouts and picture models: {Megabytes} MB freed", freed / (1024 * 1024));
                    }
                }
                catch (Exception e) when (e is IOException or UnauthorizedAccessException or Microsoft.Data.Sqlite.SqliteException)
                {
                    log.LogWarning(e, "Couldn't remove all of the retired title clips; trying again at the next start");
                }
            },
            CancellationToken.None);
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public Task StopAsync(CancellationToken cancellationToken) => Task.CompletedTask;
}
