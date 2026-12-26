using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Library;
using Microsoft.Extensions.Logging.Abstractions;
using Nitrate.Companion.Storage;
using Nitrate.Companion.TrackFixes;
using Nitrate.Companion.Unwanted;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>A file's track list is read once, and again whenever the file isn't the one that was read.</summary>
public sealed class TrackListsTests : IDisposable
{
    private static readonly IReadOnlyList<MkvTrack> Tracks = [new(0, 1, null, true, false), new(1, 2, "eng", true, false, "Main", "A_TRUEHD", Original: true), new(2, 17, null, false, true, "Dothraki", "S_HDMV/PGS", true, Commentary: true)];
    private readonly string _folder = Directory.CreateTempSubdirectory("nitrate-tracklists").FullName;
    private readonly CompanionDb _db = new(":memory:");
    private readonly Movie _film;
    private readonly HashSet<Guid> _library = [];
    private int _reads;

    public TrackListsTests()
    {
        _film = new Movie { Id = Guid.NewGuid(), Path = Path.Combine(_folder, "film.mkv") };
        _library.Add(_film.Id);
        File.WriteAllText(_film.Path, "a film");
    }

    public void Dispose() => Directory.Delete(_folder, true);

    private TrackLists Lists(Func<string, IReadOnlyList<MkvTrack>>? read = null) => new(
        _db,
        SmartCollectionTriggerTests.Fake.Of<ILibraryManager>(f => f.Answers["GetItemById"] = args => _library.Contains((Guid)args![0]!) ? _film : null),
        NullLogger<TrackLists>.Instance,
        path =>
        {
            _reads++;
            return read?.Invoke(path) ?? Tracks;
        });

    [Fact]
    public void AFileIsReadOnceAndKeptWhole()
    {
        Assert.Equal(Tracks, Lists().Of(_film.Id, _film.Path));
        // Kept past a restart, every tag with it.
        Assert.Equal(Tracks, Lists().Of(_film.Id, _film.Path));
        Assert.Equal(1, _reads);
    }

    [Fact]
    public void AChangedFileIsReadAgain()
    {
        var lists = Lists();
        lists.Of(_film.Id, _film.Path);
        // Same size, later date: tags changed in place.
        File.SetLastWriteTimeUtc(_film.Path, File.GetLastWriteTimeUtc(_film.Path).AddSeconds(1));
        lists.Of(_film.Id, _film.Path);
        Assert.Equal(2, _reads);
        // Another size with the date put back.
        var date = File.GetLastWriteTimeUtc(_film.Path);
        File.WriteAllText(_film.Path, "a film made smaller");
        File.SetLastWriteTimeUtc(_film.Path, date);
        lists.Of(_film.Id, _film.Path);
        Assert.Equal(3, _reads);
        // Another file under the same title.
        var other = Path.Combine(_folder, "other.mkv");
        File.Copy(_film.Path, other);
        File.SetLastWriteTimeUtc(other, date);
        lists.Of(_film.Id, other);
        Assert.Equal(4, _reads);
    }

    [Fact]
    public void AFileChangedWhileItIsReadIsNotKept()
    {
        Lists(path =>
        {
            File.AppendAllText(path, "more");
            return Tracks;
        }).Of(_film.Id, _film.Path);
        Lists().Of(_film.Id, _film.Path);
        Assert.Equal(2, _reads);
    }

    [Fact]
    public void AFileThatCannotBeReadIsTriedAgain()
    {
        var broken = Lists(_ => throw new IOException("no"));
        Assert.Throws<IOException>(() => broken.Of(_film.Id, _film.Path));
        Assert.Equal(Tracks, Lists().Of(_film.Id, _film.Path));
    }

    [Fact]
    public async Task ANewTitleIsReadAsItArrives()
    {
        await Lists().ReadNewAsync([_film.Id, Guid.NewGuid()], CancellationToken.None);
        Lists().Of(_film.Id, _film.Path);
        Assert.Equal(1, _reads);
        // One that can't be read stops nothing.
        File.Delete(_film.Path);
        await Lists().ReadNewAsync([_film.Id], CancellationToken.None);
    }

    [Fact]
    public void TitlesGoneFromTheLibraryAreForgotten()
    {
        var lists = Lists();
        lists.Of(_film.Id, _film.Path);
        lists.ForgetGone();
        lists.Of(_film.Id, _film.Path);
        Assert.Equal(1, _reads);
        _library.Clear();
        lists.ForgetGone();
        lists.Of(_film.Id, _film.Path);
        Assert.Equal(2, _reads);
    }
}
