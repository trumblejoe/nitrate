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
}
