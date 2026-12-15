using System.Diagnostics;

namespace Nitrate.Companion.Cutouts;

/// <summary>
/// Title themes' cutouts: one <see cref="CutoutSet"/> per show or film in the Companion's database
/// (kind <c>cutouts</c>), their pictures in a folder of the server's data (<c>cutouts/</c>), each
/// named by its id. Pictures no set holds any more are removed.
/// </summary>
public class CutoutStore
{
    private readonly Nitrate.Companion.Storage.CompanionDb? _db;
    private readonly string _folder;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, CutoutSet> _sets;
    private readonly Dictionary<string, string> _files = new();

    /// <summary>Initializes a new instance of the <see cref="CutoutStore"/> class ([db] null: in memory only).</summary>
    public CutoutStore(Nitrate.Companion.Storage.CompanionDb? db, string folder)
    {
        _db = db;
        _folder = folder;
        _sets = db?.Results<CutoutSet>("cutouts") ?? new();
        foreach (var c in _sets.Values.SelectMany(s => s.Cutouts))
        {
            _files[c.Id] = c.File;
        }
    }

    /// <summary>[owner]'s cutouts, if made.</summary>
    public CutoutSet? Get(Guid owner)
    {
        lock (_lock)
        {
            return _sets.TryGetValue(owner, out var s) ? s : null;
        }
    }

    /// <summary>The path of cutout [id]'s picture, when a set still holds it and it's on disk.</summary>
    public string? FileOf(string id)
    {
        if (id.Length != 32 || !id.All(Uri.IsHexDigit))
        {
            return null;
        }

        lock (_lock)
        {
            return _files.TryGetValue(id, out var file) && File.Exists(Path.Combine(_folder, file)) ? Path.Combine(_folder, file) : null;
        }
    }

    /// <summary>Keeps [set] for [owner] as it is (a failed try keeping the cutouts it had).</summary>
    public void Put(Guid owner, CutoutSet set)
    {
        lock (_lock)
        {
            _sets[owner] = set;
            _db?.PutResult("cutouts", owner, set);
        }
    }

    /// <summary>Keeps [set] for [owner], removing the pictures of the set it replaces.</summary>
    public void Replace(Guid owner, CutoutSet set)
    {
        lock (_lock)
        {
            if (_sets.TryGetValue(owner, out var old))
            {
                foreach (var c in old.Cutouts.Where(c => set.Cutouts.All(n => n.Id != c.Id)))
                {
                    _files.Remove(c.Id);
                    DeleteFile(c.File);
                }
            }

            foreach (var c in set.Cutouts)
            {
                _files[c.Id] = c.File;
            }

            _sets[owner] = set;
            _db?.PutResult("cutouts", owner, set);
        }
    }

    /// <summary>Forgets titles no longer in the library, and their pictures.</summary>
    public void KeepOnly(ISet<Guid> present)
    {
        lock (_lock)
        {
            var gone = _sets.Keys.Where(k => !present.Contains(k)).ToList();
            foreach (var owner in gone)
            {
                foreach (var c in _sets[owner].Cutouts)
                {
                    _files.Remove(c.Id);
                    DeleteFile(c.File);
                }

                _sets.Remove(owner);
            }

            if (gone.Count > 0)
            {
                _db?.DeleteResults("cutouts", gone);
            }
        }
    }

    /// <summary>Removes a picture file (one never kept, or no longer).</summary>
    public void DeleteFile(string file)
    {
        try
        {
            File.Delete(Path.Combine(_folder, Path.GetFileName(file)));
        }
        catch (IOException)
        {
        }
        catch (UnauthorizedAccessException)
        {
        }
    }

    /// <summary>
    /// Writes [rgba] ([width] by [height]) at [outWidth] by [outHeight] as cutout [id]'s picture:
    /// WebP with transparency, else PNG where the server's ffmpeg has no WebP. Its file name, or null.
    /// </summary>
    public async Task<string?> WriteAsync(string id, byte[] rgba, int width, int height, int outWidth, int outHeight, string ffmpeg, CancellationToken cancellationToken)
    {
        Directory.CreateDirectory(_folder);
        foreach (var (extension, codec) in new[] { (".webp", new[] { "-c:v", "libwebp", "-lossless", "0", "-quality", "88", "-pix_fmt", "yuva420p" }), (".png", new[] { "-c:v", "png", "-pix_fmt", "rgba" }) })
        {
            var file = id + extension;
            var path = Path.Combine(_folder, file);
            var info = new ProcessStartInfo(ffmpeg)
            {
                RedirectStandardInput = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                UseShellExecute = false,
                CreateNoWindow = true,
            };
            var args = new List<string> { "-hide_banner", "-y", "-f", "rawvideo", "-pix_fmt", "rgba", "-s", width + "x" + height, "-i", "-", "-frames:v", "1" };
            if (outWidth != width || outHeight != height)
            {
                args.AddRange(new[] { "-vf", "scale=" + outWidth + ":" + outHeight + ":flags=lanczos" });
            }

            args.AddRange(codec);
            args.Add(path);
            args.ForEach(info.ArgumentList.Add);
            using var process = Process.Start(info);
            if (process == null)
            {
                return null;
            }

            var errors = process.StandardError.ReadToEndAsync(CancellationToken.None);
            var output = process.StandardOutput.ReadToEndAsync(CancellationToken.None);
            try
            {
                await process.StandardInput.BaseStream.WriteAsync(rgba, cancellationToken).ConfigureAwait(false);
                process.StandardInput.Close();
            }
            catch (IOException)
            {
                // ffmpeg stopped reading (no such encoder): its exit code says so.
            }

            await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
            await errors.ConfigureAwait(false);
            await output.ConfigureAwait(false);
            if (process.ExitCode == 0 && File.Exists(path) && new FileInfo(path).Length > 0)
            {
                return file;
            }

            DeleteFile(file);
        }

        return null;
    }
}
