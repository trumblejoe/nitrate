using MediaBrowser.Controller.Library;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Storage;
using Nitrate.Companion.TrackFixes;

namespace Nitrate.Companion.Unwanted;

/// <summary>An MKV's track list as read from the file, and what the file was then.</summary>
/// <param name="Reader">Which <see cref="TrackLists.Reader"/> read it.</param>
/// <param name="Path">The file.</param>
/// <param name="Length">Its size.</param>
/// <param name="Written">When it was last changed (UTC ticks).</param>
/// <param name="Tracks">Every track, in the file's order.</param>
public record TrackList(int Reader, string Path, long Length, long Written, IReadOnlyList<MkvTrack> Tracks);

/// <summary>
/// MKV files' track lists, kept in companion.db (results kind "tracklists") so a file is read once
/// and again only when its place, size or date changes. Good for showing what would happen; anything
/// that changes a file must read that file itself first (<see cref="MkvTags"/>), never go by these.
/// </summary>
public sealed class TrackLists
{
    /// <summary>Raised when <see cref="MkvTags"/> reads more or otherwise from a track, so every file is read again.</summary>
    public const int Reader = 1;

    private const string Kind = "tracklists";
    private readonly CompanionDb _db;
    private readonly ILibraryManager _library;
    private readonly ILogger<TrackLists> _log;
    private readonly Func<string, IReadOnlyList<MkvTrack>> _read;

    /// <summary>Initializes a new instance of the <see cref="TrackLists"/> class.</summary>
    public TrackLists(CompanionDb db, ILibraryManager library, ILogger<TrackLists> log)
        : this(db, library, log, MkvTags.Read)
    {
    }

    /// <summary>Initializes a new instance of the <see cref="TrackLists"/> class reading files with [read].</summary>
    public TrackLists(CompanionDb db, ILibraryManager library, ILogger<TrackLists> log, Func<string, IReadOnlyList<MkvTrack>> read)
    {
        _db = db;
        _library = library;
        _log = log;
        _read = read;
    }

    /// <summary>Whether [path] is a file whose own track list is read.</summary>
    public static bool Reads(string? path) => path?.EndsWith(".mkv", StringComparison.OrdinalIgnoreCase) == true;

    /// <summary>The tracks of [item]'s file at [path]: as kept while the file is the same one, else read from it. A file that can't be read throws, and nothing is kept.</summary>
    public IReadOnlyList<MkvTrack> Of(Guid item, string path)
    {
        var now = Stamp(path);
        if (_db.Result<TrackList>(Kind, item) is { } kept && kept.Reader == Reader && kept.Path == path && (kept.Length, kept.Written) == now)
        {
            return kept.Tracks;
        }

        var tracks = _read(path);
        // Changed while it was being read: right for now, not to be kept.
        if (Stamp(path) == now)
        {
            _db.PutResult(Kind, item, new TrackList(Reader, path, now.Length, now.Written, tracks));
        }

        return tracks;
    }

    /// <summary>Reads the lists of [ids], just added (<see cref="Nitrate.Companion.Tracks.NewTitleWork"/>), while their disk is awake.</summary>
    public Task ReadNewAsync(IReadOnlyCollection<Guid> ids, CancellationToken cancellationToken)
    {
        foreach (var item in Nitrate.Companion.Tracks.NewTitleWork.Items(_library, ids).Where(i => !i.IsShortcut && Reads(i.Path)))
        {
            cancellationToken.ThrowIfCancellationRequested();
            try
            {
                Of(item.Id, item.Path);
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException or SaidException)
            {
                // Asked for later, it is read then, and says why it can't be.
                _log.LogDebug(e, "Track lists: could not read {Path}", item.Path);
            }
        }

        return Task.CompletedTask;
    }

    /// <summary>Forgets titles that have left the library.</summary>
    public void ForgetGone() => _db.DeleteResults(Kind, _db.Results<TrackList>(Kind).Keys.Where(id => _library.GetItemById(id) == null).ToList());

    private static (long Length, long Written) Stamp(string path)
    {
        var file = new FileInfo(path);
        return (file.Length, file.LastWriteTimeUtc.Ticks);
    }
}
