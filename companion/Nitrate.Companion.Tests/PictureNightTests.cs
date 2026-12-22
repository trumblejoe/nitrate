using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Logging.Abstractions;
using Nitrate.Companion.Lines;
using Nitrate.Companion.Storage;
using Nitrate.Companion.TrackFixes;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Overnight, only shows someone watches in a smart look have their pictures read ahead.</summary>
public class PictureNightTests
{
    [Fact]
    public async Task OnlyShowsWatchedInASmartLookAreReadAhead()
    {
        using var db = new CompanionDb(":memory:");
        var show = Guid.NewGuid();
        var film = new Movie { Id = Guid.NewGuid(), Path = "/not/film.mkv" };
        var episodes = Enumerable.Range(1, 3).Select(i => new Episode { Id = Guid.NewGuid(), SeriesId = show, ParentIndexNumber = 1, IndexNumber = i, Path = "/not/" + i + ".mkv" }).ToList();
        var other = new Episode { Id = Guid.NewGuid(), SeriesId = Guid.NewGuid(), Path = "/not/other.mkv" };
        var all = episodes.Cast<BaseItem>().Append(film).Append(other).ToList();
        var library = SmartCollectionTriggerTests.Fake.Of<ILibraryManager>(f =>
        {
            f.Answers["GetItemById"] = args => all.FirstOrDefault(i => i.Id == (Guid)args![0]!);
            f.Answers["GetItemList"] = args => args![0] is InternalItemsQuery { AncestorIds: { Length: > 0 } under }
                ? all.Where(i => i is Episode e && under.Contains(e.SeriesId)).ToList()
                : all;
        });
        var looked = new List<Guid>();
        var sources = SmartCollectionTriggerTests.Fake.Of<IMediaSourceManager>(f => f.Answers["GetMediaStreams"] = args =>
        {
            looked.Add((Guid)args![0]!);
            return new List<MediaStream>();
        });
        var lines = new LineIndexJob(new LineIndex(Path.Combine(Directory.CreateTempSubdirectory().FullName, "lines.db")), library, sources, SmartCollectionTriggerTests.Fake.Of<ISubtitleEncoder>(_ => { }), NullLogger<LineIndexJob>.Instance, db);
        var pictures = new PictureLines(db, library, sources, lines, TimeProvider.System, NullLogger<PictureLines>.Instance, SmartCollectionTriggerTests.Fake.Of<IMediaEncoder>(_ => { }));

        // Nobody has watched anything so: nothing is looked at.
        await pictures.NightAsync(default);
        Assert.Empty(looked);

        db.PutRecord(PictureLines.ShowsKind, "server", show.ToString("N"), "{}", 1);
        await pictures.NightAsync(default);
        Assert.Equal(episodes.Select(e => e.Id), looked);
    }
}
