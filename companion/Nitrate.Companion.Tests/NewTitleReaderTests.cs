using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Nitrate.Companion.Tracks;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>New titles' subtitles are read soon after they're added: once their tracks are known and nobody is watching.</summary>
public class NewTitleReaderTests
{
    private readonly HashSet<Guid> _probed = new();
    private readonly List<Guid> _read = new();
    private bool _playing;

    private NewTitleReader Reader() => new(SmartCollectionTriggerTests.Fake.Of<ILibraryManager>(_ => { }), _probed.Contains, () => _playing, _read.AddRange);

    private static Guid Add(NewTitleReader reader, BaseItem item)
    {
        item.Id = Guid.NewGuid();
        reader.Added(null, new ItemChangeEventArgs { Item = item });
        return item.Id;
    }

    [Fact]
    public void ANewTitleIsReadOnceItsTracksAreKnownAndNothingPlays()
    {
        using var reader = Reader();
        var film = Add(reader, new Movie { Path = "/m/Film.mkv" });
        reader.Look();
        Assert.Empty(_read);

        _probed.Add(film);
        _playing = true;
        reader.Look();
        Assert.Empty(_read);
        Assert.Equal(1, reader.Waiting);

        _playing = false;
        reader.Look();
        reader.Look();
        Assert.Equal(film, Assert.Single(_read));
        Assert.Equal(0, reader.Waiting);
    }

    [Fact]
    public void OtherItemsAreLeftAloneAndOneNeverProbedIsLeftForTheNight()
    {
        using var reader = Reader();
        Add(reader, new Series { Path = "/tv/Show" });
        Add(reader, new Episode { Path = string.Empty });
        Assert.Equal(0, reader.Waiting);

        Add(reader, new Episode { Path = "/tv/Show/1.mkv" });
        for (var i = 0; i < NewTitleReader.MaxLooks; i++)
        {
            Assert.Equal(1, reader.Waiting);
            reader.Look();
        }

        Assert.Equal(0, reader.Waiting);
        Assert.Empty(_read);
    }

    [Fact]
    public void ALargeImportIsLeftForTheNightBeyondTheFirst()
    {
        using var reader = Reader();
        for (var i = 0; i < Nitrate.Companion.TrackFixes.TrackFixer.MaxReadsWaiting + 5; i++)
        {
            Add(reader, new Episode { Path = "/tv/Show/" + i + ".mkv" });
        }

        Assert.Equal(Nitrate.Companion.TrackFixes.TrackFixer.MaxReadsWaiting, reader.Waiting);
    }
}
