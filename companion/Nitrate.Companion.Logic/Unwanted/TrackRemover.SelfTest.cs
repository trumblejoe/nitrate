using System.Diagnostics;
using System.Security.Cryptography;
using MediaBrowser.Controller.Entities;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.Unwanted;

/// <summary>
/// The self-test, before every removal: in each library folder with a file to change, a small test
/// video goes through all of it on that very storage (made, hard-linked, a track removed, swapped in,
/// put back) and must come out as it went in. Unless every folder passes, no file is changed.
/// </summary>
public sealed partial class TrackRemover
{
    /// <summary>The folder a test is done in: hidden, so nothing lists or scans it.</summary>
    public const string TestFolder = ".nitrate-self-test";

    private const string TestKind = "trackselftest";

    /// <summary>Everything a test may leave behind; nothing else is ever deleted.</summary>
    private static readonly string[] TestFiles = ["test.mkv", "test.mkv" + NewEnd, "test.mkv" + RemovedEnd, "test.mkv" + AsideEnd, "test.srt", "linked.mkv"];

    /// <summary>The library folders [paths] are in, each with one of those files: what a test is done for.</summary>
    public static IReadOnlyList<(string Folder, string File)> Folders(IEnumerable<string> paths, IEnumerable<string> locations)
    {
        var roots = locations.Select(l => l.TrimEnd('/', '\\')).Where(l => l.Length > 0).OrderByDescending(l => l.Length).ToList();
        return paths.Select(p => (Folder: roots.FirstOrDefault(r => p.StartsWith(r + "/", StringComparison.Ordinal) || p.StartsWith(r + "\\", StringComparison.Ordinal)) ?? Path.GetDirectoryName(p)!, File: p))
            .GroupBy(p => p.Folder).Select(g => g.First()).ToList();
    }

    /// <summary>Tests every folder [plans] would change a file in; throws why when one fails.</summary>
    private async Task TestAsync(IReadOnlyList<FilePlan> plans, CancellationToken stop)
    {
        Update(r => r with { Test = "running" });
        var paths = plans.Select(p => _library.GetItemById(p.ItemId)).OfType<Video>().Select(v => v.Path).Where(File.Exists);
        foreach (var (folder, file) in Folders(paths, _library.GetVirtualFolders().SelectMany(f => f.Locations ?? [])))
        {
            await TestAsync(folder, file, stop).ConfigureAwait(false);
            _log.LogInformation("Unwanted tracks: the self-test in {Folder} passed", folder);
        }

        Update(r => r with { Test = "passed" });
    }

    /// <summary>The whole test in [folder], which holds the real [file] (only looked at, for its owner).</summary>
    public async Task TestAsync(string folder, string file, CancellationToken stop)
    {
        var place = Path.Combine(folder, TestFolder);
        // Else Jellyfin's folder watch takes the test video for a new one, and scans the whole library folder again.
        _monitor.ReportFileSystemChangeBeginning(place);
        try
        {
            ClearTest(place);
            _db.PutPair(TestKind, place, string.Empty);
            Directory.CreateDirectory(place);
            await TryAllAsync(folder, place, file, stop).ConfigureAwait(false);
        }
        catch (Exception e) when (e is not (OperationCanceledException or NoRoomException or OutOfMemoryException))
        {
            _log.LogWarning(e, "Unwanted tracks: the self-test in {Folder} failed", folder);
            throw new NoRoomException(e is SaidException { Said.Code: "mkv_unusual_layout" or "unwanted_check_failed" }
                ? Changed(folder)
                : Said.It("unwanted_test_error", "The self-test in " + folder + " could not be completed, so no files were changed: " + e.Message, folder, e.Message));
        }
        finally
        {
            Alone(place, () =>
            {
                ClearTest(place);
                _db.DeletePair(TestKind, place);
            });
            _monitor.ReportFileSystemChangeComplete(place, false);
        }
    }

    private static Said Changed(string folder) =>
        Said.It("unwanted_test_files", "The self-test in " + folder + " failed: the test video did not come out as it should. No files were changed.", folder);

    private async Task TryAllAsync(string folder, string place, string file, CancellationToken stop)
    {
        var film = Path.Combine(place, "test.mkv");
        var made = film + NewEnd;
        var removed = film + RemovedEnd;
        if (new DriveInfo(place).AvailableFreeSpace <= 0)
        {
            throw new NoRoomException(Said.It("unwanted_test_space", "The self-test in " + folder + " failed: the free space there cannot be read. No files were changed.", folder));
        }

        await MakeTestVideoAsync(place, film, stop).ConfigureAwait(false);

        // A file with two names must be told from one with one. Storage that can't link has none to mistake.
        var linked = Path.Combine(place, "linked.mkv");
        var alone = HardLinks.Count(film);
        if (alone != 1 || (HardLinks.Make(film, linked) && (HardLinks.Count(film) != 2 || HardLinks.Count(linked) != 2)))
        {
            throw new NoRoomException(Said.It("unwanted_test_links", "The self-test in " + folder + " failed: the server cannot tell whether a file there is hard-linked. No files were changed.", folder));
        }

        Gone(linked);
        if (HardLinks.Count(film) != 1)
        {
            throw Unsound();
        }

        var before = new FileInfo(film);
        var (length, written) = (before.Length, before.LastWriteTimeUtc);
        var whole = Hash(film);
        HashSet<int> going = [2, 4];

        // Removed as from any file.
        await Task.Run(() => MakeAndCheck(film, made, removed, going, stop, tell: false), CancellationToken.None).ConfigureAwait(false);
        await ReadAsBeforeAsync(film, made, going, 12, stop).ConfigureAwait(false);
        var shorter = Hash(made);
        if (!HardLinks.OwnAs(file, made))
        {
            throw new NoRoomException(Said.It("unwanted_test_owner", "The self-test in " + folder + " failed: the server cannot give a new file the owner and permissions of the files there. No files were changed.", folder));
        }

        var size = new FileInfo(made).Length;
        Swap(film, made, () => { });
        Gone(film + AsideEnd);
        if (Hash(film) != shorter || new FileInfo(film).Length != size || File.Exists(made) || File.Exists(film + AsideEnd) || HardLinks.Count(film) != 1)
        {
            throw Unsound();
        }

        // And put back.
        await Task.Run(() => Restore(film, removed, made, length, false, stop), CancellationToken.None).ConfigureAwait(false);
        File.SetLastWriteTimeUtc(made, written);
        Swap(film, made, () => { });
        Gone(film + AsideEnd);
        if (Hash(film) != whole || new FileInfo(film).LastWriteTimeUtc != written || File.Exists(made) || File.Exists(film + AsideEnd))
        {
            throw Unsound();
        }
    }

    /// <summary>Twelve seconds of a test picture, two audio tracks and two of subtitles.</summary>
    private async Task MakeTestVideoAsync(string place, string film, CancellationToken stop)
    {
        var lines = Path.Combine(place, "test.srt");
        await File.WriteAllTextAsync(lines, string.Concat(Enumerable.Range(0, 11).Select(i => $"{i + 1}\n00:00:{i:00},100 --> 00:00:{i:00},900\nLine {i + 1}\n\n")), stop).ConfigureAwait(false); // English on purpose: a test file nobody sees.
        await FfmpegAsync(
            [
                "-v", "error", "-y", "-f", "lavfi", "-i", "testsrc=s=320x180:r=12:d=12", "-f", "lavfi", "-i", "sine=440:d=12", "-f", "lavfi", "-i", "sine=880:d=12", "-i", lines, "-i", lines,
                "-map", "0", "-map", "1", "-map", "2", "-map", "3", "-map", "4", "-c:v", "mpeg4", "-g", "12", "-c:a", "ac3", "-c:s", "srt",
                "-metadata:s:a:0", "language=eng", "-metadata:s:a:1", "language=fre", "-metadata:s:s:0", "language=eng", "-metadata:s:s:1", "language=fre", "-f", "matroska", film,
            ],
            stop).ConfigureAwait(false);
    }

    private static string Hash(string path)
    {
        using var file = Open(path);
        return Convert.ToHexString(SHA256.HashData(file));
    }

    /// <summary>Deletes a test's own files and its folder, which goes only when nothing else is in it.</summary>
    private static void ClearTest(string place)
    {
        if (!Directory.Exists(place))
        {
            return;
        }

        foreach (var name in TestFiles)
        {
            Gone(Path.Combine(place, name));
        }

        Directory.Delete(place);
    }
}
