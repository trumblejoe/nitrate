using System.Diagnostics;

namespace Nitrate.Companion.Cutouts;

/// <summary>
/// Title themes' cutouts: one <see cref="CutoutSet"/> per show or film in the Companion's database
/// (kind <c>cutouts</c>), their pictures in a folder of the server's data (<c>cutouts/</c>), each
/// named by its id. Pictures no set holds any more are removed, and the pictures together never take
/// more than <see cref="MaxBytes"/>: past it, the titles asked for longest ago are forgotten (made
/// again the next time someone asks).
/// </summary>
public class CutoutStore
{
    /// <summary>The most the pictures may take on disk together.</summary>
    public const long MaxBytes = 250L * 1024 * 1024;

    /// <summary>How often a title's last ask is written down at most (it orders what goes first past the cap).</summary>
    public static readonly TimeSpan AskedEvery = TimeSpan.FromHours(1);

    private readonly Nitrate.Companion.Storage.CompanionDb? _db;
    private readonly string _folder;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, CutoutSet> _sets;
    private readonly Dictionary<string, string> _files = new();
    private readonly Dictionary<string, string> _scenes = new();
    private readonly Dictionary<string, long> _sizes = new();
    private readonly long _maxBytes;
    private bool _onMemory = true;

    /// <summary>Initializes a new instance of the <see cref="CutoutStore"/> class ([db] null: in memory only; [maxBytes]: the cap, smaller in tests).</summary>
    public CutoutStore(Nitrate.Companion.Storage.CompanionDb? db, string folder, long maxBytes = MaxBytes)
    {
        _db = db;
        _folder = folder;
        _maxBytes = maxBytes;
        _sets = db?.Results<CutoutSet>("cutouts") ?? new();
        foreach (var c in _sets.Values.SelectMany(s => s.Cutouts))
        {
            Hold(c);
        }

        lock (_lock)
        {
            Trim(null);
        }
    }

    /// <summary>Whether the admin has cutouts made ("Make cutouts", on unless turned off); off, the apps get none and nothing is made, the pictures kept.</summary>
    public bool On
    {
        get => _db?.Pair("settings", "cutouts") is { } v ? v != "off" : _onMemory;
        set
        {
            _onMemory = value;
            _db?.PutPair("settings", "cutouts", value ? "on" : "off");
        }
    }

    /// <summary>What the kept pictures take on disk together.</summary>
    public long Bytes
    {
        get
        {
            lock (_lock)
            {
                return _sizes.Values.Sum();
            }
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

    /// <summary>The path of cutout [id]'s scene (its frame blurred and darkened), when a set still holds it and it's on disk.</summary>
    public string? SceneOf(string id)
    {
        if (id.Length != 32 || !id.All(Uri.IsHexDigit))
        {
            return null;
        }

        lock (_lock)
        {
            return _scenes.TryGetValue(id, out var file) && File.Exists(Path.Combine(_folder, file)) ? Path.Combine(_folder, file) : null;
        }
    }

    /// <summary>Notes that someone asked for [owner]'s cutouts now (written at most every <see cref="AskedEvery"/>).</summary>
    public void Asked(Guid owner)
    {
        lock (_lock)
        {
            var now = DateTimeOffset.UtcNow;
            if (_sets.TryGetValue(owner, out var set) && (set.Asked is not { } asked || now - asked >= AskedEvery))
            {
                _sets[owner] = set with { Asked = now };
                _db?.PutResult("cutouts", owner, _sets[owner]);
            }
        }
    }

    /// <summary>Keeps [set] for [owner] as it is (a failed try keeping the cutouts it had).</summary>
    public void Put(Guid owner, CutoutSet set)
    {
        lock (_lock)
        {
            set = set with { Asked = set.Asked ?? DateTimeOffset.UtcNow };
            _sets[owner] = set;
            _db?.PutResult("cutouts", owner, set);
        }
    }

    /// <summary>
    /// Keeps [set] for [owner], removing the pictures of the set it replaces, then forgets the titles
    /// asked for longest ago while the pictures take more than the cap (never [owner]'s own). How
    /// many titles were forgotten.
    /// </summary>
    public int Replace(Guid owner, CutoutSet set)
    {
        lock (_lock)
        {
            if (_sets.TryGetValue(owner, out var old))
            {
                foreach (var c in old.Cutouts.Where(c => set.Cutouts.All(n => n.Id != c.Id)))
                {
                    Forget(c);
                }
            }

            foreach (var c in set.Cutouts)
            {
                Hold(c);
            }

            set = set with { Asked = set.Asked ?? DateTimeOffset.UtcNow };
            _sets[owner] = set;
            _db?.PutResult("cutouts", owner, set);
            return Trim(owner);
        }
    }

    /// <summary>While the pictures take more than the cap, forgets the title asked for longest ago (never [keep]); how many. Under the lock.</summary>
    private int Trim(Guid? keep)
    {
        var total = _sizes.Values.Sum();
        if (total <= _maxBytes)
        {
            return 0;
        }

        var gone = new List<Guid>();
        foreach (var (owner, set) in _sets.Where(e => e.Key != keep && e.Value.Cutouts.Count > 0).OrderBy(e => e.Value.Asked ?? e.Value.Made).ToList())
        {
            if (total <= _maxBytes)
            {
                break;
            }

            foreach (var c in set.Cutouts)
            {
                total -= _sizes.GetValueOrDefault(c.Id);
                Forget(c);
            }

            gone.Add(owner);
            Let(owner, set);
        }

        return gone.Count;
    }

    /// <summary>Lists a cutout's picture (and scene) and their size on disk. Under the lock.</summary>
    private void Hold(Cutout c)
    {
        _files[c.Id] = c.File;
        _sizes[c.Id] = SizeOf(c.File) + (c.Scene == null ? 0 : SizeOf(c.Scene));
        if (c.Scene != null)
        {
            _scenes[c.Id] = c.Scene;
        }
    }

    /// <summary>Drops a cutout's picture (and scene) from disk and from the lists. Under the lock.</summary>
    private void Forget(Cutout c)
    {
        _files.Remove(c.Id);
        _scenes.Remove(c.Id);
        _sizes.Remove(c.Id);
        DeleteFiles(c);
    }

    /// <summary>Removes a cutout's picture and scene (one never kept, or no longer).</summary>
    public void DeleteFiles(Cutout c)
    {
        DeleteFile(c.File);
        if (c.Scene != null)
        {
            DeleteFile(c.Scene);
        }
    }

    /// <summary>The size on disk of a picture, 0 when it's gone.</summary>
    private long SizeOf(string file)
    {
        try
        {
            var info = new FileInfo(Path.Combine(_folder, Path.GetFileName(file)));
            return info.Exists ? info.Length : 0;
        }
        catch (IOException)
        {
            return 0;
        }
        catch (UnauthorizedAccessException)
        {
            return 0;
        }
    }

    /// <summary>
    /// Removes [owner]'s cutout [id] and its pictures (an administrator's choice); the picture it was
    /// cut from ([source]) isn't cut again until Restore. False when the set doesn't hold it.
    /// </summary>
    public bool Remove(Guid owner, string id, Func<Cutout, string> source)
    {
        lock (_lock)
        {
            if (!_sets.TryGetValue(owner, out var set) || set.Cutouts.FirstOrDefault(c => c.Id == id) is not { } gone)
            {
                return false;
            }

            Forget(gone);
            var removed = (set.Removed ?? Array.Empty<string>()).Append(source(gone)).Distinct().ToList();
            _sets[owner] = set with { Cutouts = set.Cutouts.Where(c => c.Id != id).ToList(), Removed = removed };
            _db?.PutResult("cutouts", owner, _sets[owner]);
            return true;
        }
    }

    /// <summary>How many of [owner]'s pictures an administrator removed a cutout of.</summary>
    public int RemovedCount(Guid owner)
    {
        lock (_lock)
        {
            return _sets.TryGetValue(owner, out var set) ? set.Removed?.Count ?? 0 : 0;
        }
    }

    /// <summary>Restore: [owner]'s removed cutouts are cut again, with the rest, when next made (asked for, or Make now). False when none was removed.</summary>
    public bool Restore(Guid owner)
    {
        lock (_lock)
        {
            if (!_sets.TryGetValue(owner, out var set) || (set.Removed?.Count ?? 0) == 0)
            {
                return false;
            }

            _sets[owner] = set with { Removed = null, Version = string.Empty };
            _db?.PutResult("cutouts", owner, _sets[owner]);
            return true;
        }
    }

    /// <summary>Forgets [owner]'s cutouts and their pictures (clips turned off for the title); made again when asked for after they're back on.</summary>
    public void Drop(Guid owner) => KeepOnly(new HashSet<Guid>(), owner);

    /// <summary>Forgets titles no longer in the library, and their pictures.</summary>
    public void KeepOnly(ISet<Guid> present) => KeepOnly(present, null);

    private void KeepOnly(ISet<Guid> present, Guid? only)
    {
        lock (_lock)
        {
            var gone = _sets.Keys.Where(k => only is { } o ? k == o : !present.Contains(k)).ToList();
            foreach (var owner in gone)
            {
                var set = _sets[owner];
                foreach (var c in set.Cutouts)
                {
                    Forget(c);
                }

                // A title gone from the library is forgotten whole; one turned off keeps what was removed.
                if (only is null)
                {
                    _sets.Remove(owner);
                    _db?.DeleteResults("cutouts", new[] { owner });
                }
                else
                {
                    Let(owner, set);
                }
            }
        }
    }

    /// <summary>
    /// Lets [owner]'s cutouts go (their pictures already forgotten): the set is forgotten, but what an
    /// administrator removed is kept, so it isn't cut again when the title's made again. Under the lock.
    /// </summary>
    private void Let(Guid owner, CutoutSet set)
    {
        if ((set.Removed?.Count ?? 0) == 0)
        {
            _sets.Remove(owner);
            _db?.DeleteResults("cutouts", new[] { owner });
            return;
        }

        _sets[owner] = set with { Cutouts = Array.Empty<Cutout>(), Version = string.Empty };
        _db?.PutResult("cutouts", owner, _sets[owner]);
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

    /// <summary>The longest side of a scene picture: it's shown blurred, so small is enough.</summary>
    public const int SceneSize = 960;

    /// <summary>
    /// Writes [rgb] ([width] by [height]) as cutout [id]'s scene: at most <see cref="SceneSize"/> across,
    /// blurred, a little darker and less saturated, as a JPEG. Its file name, or null.
    /// </summary>
    public async Task<string?> WriteSceneAsync(string id, byte[] rgb, int width, int height, string ffmpeg, CancellationToken cancellationToken)
    {
        Directory.CreateDirectory(_folder);
        var file = id + ".scene.jpg";
        var path = Path.Combine(_folder, file);
        var info = new ProcessStartInfo(ffmpeg)
        {
            RedirectStandardInput = true,
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var arg in SceneArguments(width, height, path))
        {
            info.ArgumentList.Add(arg);
        }

        using var process = Process.Start(info);
        if (process == null)
        {
            return null;
        }

        var errors = process.StandardError.ReadToEndAsync(CancellationToken.None);
        var output = process.StandardOutput.ReadToEndAsync(CancellationToken.None);
        try
        {
            await process.StandardInput.BaseStream.WriteAsync(rgb, cancellationToken).ConfigureAwait(false);
            process.StandardInput.Close();
        }
        catch (IOException)
        {
            // ffmpeg stopped reading: its exit code says so.
        }

        await process.WaitForExitAsync(cancellationToken).ConfigureAwait(false);
        await errors.ConfigureAwait(false);
        await output.ConfigureAwait(false);
        if (process.ExitCode == 0 && File.Exists(path) && new FileInfo(path).Length > 0)
        {
            return file;
        }

        DeleteFile(file);
        return null;
    }

    /// <summary>ffmpeg's arguments for a scene: raw RGB in, smaller, blurred, darker, JPEG out.</summary>
    public static IReadOnlyList<string> SceneArguments(int width, int height, string output) => new[]
    {
        "-hide_banner", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", width + "x" + height, "-i", "-", "-frames:v", "1",
        "-vf", "scale=w=" + SceneSize + ":h=" + SceneSize + ":force_original_aspect_ratio=decrease:flags=bicubic,scale=trunc(iw/2)*2:trunc(ih/2)*2,gblur=sigma=12,eq=brightness=-0.08:saturation=0.85",
        "-q:v", "5", output,
    };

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
