using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Controller.MediaSegments;
using Microsoft.Extensions.Logging.Abstractions;
using Nitrate.Companion.Bars;
using Nitrate.Companion.Credits;
using Nitrate.Companion.Intros;
using Nitrate.Companion.Lines;
using Nitrate.Companion.Mix;
using Nitrate.Companion.Storage;
using Nitrate.Companion.Timing;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>The night's jobs over just-added titles: only those are read, and what's kept for every other title stays.</summary>
public class NewTitleJobsTests
{
    private readonly CompanionDb _db = new(":memory:");
    private readonly Dictionary<Guid, BaseItem> _items = new();
    private readonly Guid _other = Guid.NewGuid();

    private ILibraryManager Library() => SmartCollectionTriggerTests.Fake.Of<ILibraryManager>(f =>
    {
        f.Answers["GetItemById"] = args => _items.GetValueOrDefault((Guid)args![0]!);
        f.Answers["GetItemList"] = _ => _items.Values.ToList();
        f.Answers["GetLibraryOptions"] = _ => new MediaBrowser.Model.Configuration.LibraryOptions();
    });

    private static IMediaEncoder Encoder() => SmartCollectionTriggerTests.Fake.Of<IMediaEncoder>(f =>
    {
        f.Answers["EncoderPath"] = _ => "ffmpeg";
        f.Answers["ProbePath"] = _ => "ffprobe";
    });

    private static IMediaSegmentManager Segments() => SmartCollectionTriggerTests.Fake.Of<IMediaSegmentManager>(f =>
        f.Answers["RunSegmentPluginProviders"] = _ => Task.CompletedTask);

    private T Add<T>(T item, string path, long minutes)
        where T : BaseItem
    {
        item.Id = Guid.NewGuid();
        item.Path = path;
        item.RunTimeTicks = TimeSpan.FromMinutes(minutes).Ticks;
        _items[item.Id] = item;
        return item;
    }

    [Fact]
    public async Task WhatIsKeptForOtherTitlesStays()
    {
        var film = Add(new Movie { Name = "Film" }, "/not/there.mkv", 90);
        var at = DateTimeOffset.UtcNow;
        var (timing, intros, credits, bars, mix) = (new TimingStore(_db), new IntroStore(_db), new CreditStore(_db), new BarStore(_db), new MixStore(_db));
        timing.Put(_other, new TimingResult("v", Array.Empty<TimingIssue>(), at, TimingResult.CurrentFormat));
        intros.Put(_other, new IntroResult("v", null, at));
        credits.Put(_other, new CreditResult("v", Array.Empty<CreditSkip>(), at));
        bars.Put(_other, new BarResult("v", 0.1, 0.1, true, at));

        var ids = new[] { film.Id };
        var job = new CreditScanJob(credits, Library(), Encoder(), Segments(), new LineIndex(Path.Combine(Directory.CreateTempSubdirectory().FullName, "lines.db")), NullLogger<CreditScanJob>.Instance, _db, bars, mix);
        await new TimingScanJob(timing, Library(), Encoder(), NullLogger<TimingScanJob>.Instance, _db).ReadNewAsync(ids, default);
        await new IntroScanJob(intros, Library(), Encoder(), Segments(), NullLogger<IntroScanJob>.Instance, _db).ReadNewAsync(ids, default);
        await job.ReadNewAsync(ids, default);
        await job.MeasureNewBarsAsync(ids, default);

        Assert.NotNull(timing.Get(_other));
        Assert.NotNull(intros.Get(_other));
        Assert.NotNull(credits.Get(_other));
        Assert.NotNull(bars.Get(_other));
    }

    [Fact]
    public async Task TheNightLearnsLogosAndComparesAgainWithoutReadingAFile()
    {
        var store = new IntroStore(_db);
        var random = new Random(5);
        uint[] Noise(int frames) => Enumerable.Range(0, frames).Select(_ => (uint)random.Next(1, int.MaxValue)).ToArray();
        var logo = Noise(65);
        Guid Show(string name)
        {
            var (series, theme) = (Guid.NewGuid(), Noise(400));
            for (var n = 1; n <= 3; n++)
            {
                var e = Add(new Episode { Name = "E" + n, SeriesId = series, SeriesName = name, ParentIndexNumber = 1, IndexNumber = n }, $"/not/there/{name}/{n}.mkv", 40);
                store.SavePrint(e.Id, IntroScanJob.VersionOf(e), logo.Concat(theme).Concat(Noise(500)).ToArray());
                // As older rules left it.
                store.Put(e.Id, new IntroResult(IntroScanJob.VersionOf(e), new Intro(0, 29_700), DateTimeOffset.UnixEpoch));
            }

            return series;
        }

        Show("One Show");
        IntroScanJob Job() => new(store, Library(), Encoder(), Segments(), NullLogger<IntroScanJob>.Instance, _db);
        await Job().ExecuteAsync(new Progress<double>(), default);
        // A service with one show here can't be told from it.
        Assert.All(_items.Keys, id => Assert.Equal(0, store.Get(id)!.Intro!.LogoMs));

        Show("Another");
        await Job().ExecuteAsync(new Progress<double>(), default);
        Assert.Equal(6, _items.Count);
        Assert.All(_items.Keys, id =>
        {
            var intro = store.Get(id)!.Intro!;
            Assert.InRange(intro.LogoMs, 3_900, 4_400);
            Assert.InRange(intro.EndMs, 29_000, 30_500);
        });

        // Nothing new: nothing compared again.
        var at = _items.Keys.ToDictionary(id => id, id => store.Get(id)!.Checked);
        await Job().ExecuteAsync(new Progress<double>(), default);
        Assert.All(at, a => Assert.Equal(a.Value, store.Get(a.Key)!.Checked));
    }
}
