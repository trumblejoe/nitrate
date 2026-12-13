using Jellyfin.Data.Enums;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Api;
using Nitrate.Companion.Formats;
using Nitrate.Companion.QueryTimes;
using Nitrate.Companion.Recommendations;
using Xunit;

namespace Nitrate.Companion.Tests;

public class OptimizationTests
{
    private static Guid G(int n) => new(n, 0, 0, new byte[8]);

    [Fact]
    public void BecauseGathersSimilarForTheShowsAndFilmsPlayed()
    {
        var recent = new[]
        {
            new BecauseRecent(G(1), "Episode", "Pilot", G(10), "The Night Reel"),
            new BecauseRecent(G(2), "Episode", "Two", G(10), "The Night Reel"),
            new BecauseRecent(G(3), "Movie", "Dune", null, null),
            new BecauseRecent(G(4), "Movie", "Alien", null, null),
        };
        // Episodes count as their show, each once, most recent first; nothing else is decided here.
        Assert.Equal(new[] { G(10), G(3) }, BecauseGather.TitlesOf(recent, 2));
        Assert.Equal(new[] { G(10), G(3), G(4) }, BecauseGather.TitlesOf(recent, 9));
    }

    [Fact]
    public void BecauseIsKeptPerPerson()
    {
        var store = new BecauseStore();
        Assert.Null(store.Get(G(1)));
        store.Put(G(1), new BecauseFacts(DateTimeOffset.UnixEpoch, Array.Empty<BecauseRecent>(), new[] { new BecauseSimilar(G(2), new[] { G(3) }) }));
        Assert.Equal(G(3), store.Get(G(1))!.Similar.Single().ItemIds.Single());
        Assert.Null(store.Get(G(9)));
    }

    [Fact]
    public void LatestListsOnlyFilmsAndShows()
    {
        var parsed = HomeController.ParseLatest($"{G(1)}:Movie, {G(2)}:Series,{G(3)}:Music,nonsense,{G(1)}:Movie");
        Assert.Equal(new[] { (G(1), BaseItemKind.Movie), (G(2), BaseItemKind.Series) }, parsed);
        Assert.Empty(HomeController.ParseLatest(null));
    }

    [Fact]
    public void FormatsSummarizeStreams()
    {
        var (video, audio) = FormatIndex.Summarize(new[]
        {
            new MediaStream { Type = MediaStreamType.Video, Codec = "hevc", BitDepth = 10, DvProfile = 8 },
            new MediaStream { Type = MediaStreamType.Audio, Codec = "eac3" },
            new MediaStream { Type = MediaStreamType.Audio, Codec = "eac3" },
            new MediaStream { Type = MediaStreamType.Audio, Codec = "truehd" },
            new MediaStream { Type = MediaStreamType.Subtitle, Codec = "srt" },
        });
        var v = video.Single();
        Assert.Equal(("hevc", 10, 8), (v.Codec, v.BitDepth, v.DvProfile));
        Assert.False(string.IsNullOrEmpty(v.RangeType));
        Assert.Equal(new[] { "eac3", "truehd" }, audio);
    }

    [Fact]
    public void TheHeaviestFileIsTheMostPixelsThenTheHighestBitRate()
    {
        HeaviestFile F(int n, string codec, int w, int h, double? fps, int? rate) =>
            FormatIndex.LoadsOf(G(n), new[] { new MediaStream { Type = MediaStreamType.Video, Codec = codec, Width = w, Height = h, RealFrameRate = (float?)fps, BitRate = rate } }, 60_000_0000).Single();
        var picked = FormatIndex.Pick(new[]
        {
            F(1, "VC1", 1920, 1080, 23.976, 18_000_000),
            F(2, "vc1", 1920, 1080, 23.976, 24_000_000),
            F(3, "vc1", 1280, 720, 29.97, 30_000_000),
            F(4, "mpeg2video", 720, 480, 29.97, 8_000_000),
        });
        Assert.Equal(new[] { ("mpeg2video", G(4)), ("vc1", G(2)) }, picked.Select(f => (f.Codec, f.ItemId)));
        Assert.Equal(60_000L, picked[1].RunTimeMs);
        Assert.Empty(FormatIndex.LoadsOf(G(5), new[] { new MediaStream { Type = MediaStreamType.Video, Codec = "vc1" } }, null));
    }

    [Fact]
    public void TheSoundFileIsOneTheyWatchedThenAFilmThenTheRichest()
    {
        const long Hour = 3_600_000;
        (SoundFile, bool) S(int n, string codec, string? profile, int channels, bool watched, bool film, long ms = Hour) =>
            (new SoundFile(codec, G(n), profile, channels, ms, watched), film);
        var picked = FormatIndex.PickSound(new[]
        {
            S(1, "dts", "DTS-HD MA", 8, watched: false, film: true),
            S(2, "dts", "DTS", 6, watched: true, film: false),
            S(3, "dts", "DTS", 6, watched: true, film: true),
            S(4, "dts", "DTS-HD MA", 6, watched: true, film: true),
            S(5, "truehd", null, 8, watched: false, film: false),
            S(6, "eac3", null, 6, watched: true, film: true, ms: 60_000),
        });
        Assert.Equal(new[] { ("dts", G(4)), ("truehd", G(5)) }, picked.Select(f => (f.Codec, f.ItemId)));

        var streams = new[]
        {
            new MediaStream { Type = MediaStreamType.Audio, Codec = "DTS", Profile = "DTS", Channels = 6 },
            new MediaStream { Type = MediaStreamType.Audio, Codec = "dts", Profile = "DTS-HD MA", Channels = 8 },
            new MediaStream { Type = MediaStreamType.Audio, Codec = "ac3", Channels = 6 },
            new MediaStream { Type = MediaStreamType.Video, Codec = "h264" },
        };
        var sound = FormatIndex.SoundOf(G(7), streams, 72_000_000_000, watched: true);
        Assert.Equal(new[] { ("dts", "DTS-HD MA"), ("ac3", (string?)null) }, sound.Select(f => (f.Codec, f.Profile)));
        Assert.Equal(7_200_000L, sound[0].RunTimeMs);

        // HE-AAC is also named on its own, for the apps' HE-AAC test on the library's own files.
        var aac = FormatIndex.SoundOf(G(8), new[]
        {
            new MediaStream { Type = MediaStreamType.Audio, Codec = "aac", Profile = "LC", Channels = 2 },
            new MediaStream { Type = MediaStreamType.Audio, Codec = "aac", Profile = "HE-AAC", Channels = 2 },
        }, 72_000_000_000, watched: false);
        Assert.Equal(new[] { ("aac", (string?)"LC"), (FormatIndex.HeAac, (string?)"HE-AAC") }, aac.Select(f => (f.Codec, f.Profile)));
        Assert.DoesNotContain(FormatIndex.SoundOf(G(9), new[] { new MediaStream { Type = MediaStreamType.Audio, Codec = "aac", Profile = "LC" } }, 1, false), f => f.Codec == FormatIndex.HeAac);
    }

    [Fact]
    public void AProfile7FileIsAlsoNamedOnItsOwn()
    {
        var loads = FormatIndex.LoadsOf(G(10), new[] { new MediaStream { Type = MediaStreamType.Video, Codec = "hevc", Width = 3840, Height = 2160, DvProfile = 7, BitDepth = 10 } }, 60_000_0000);
        Assert.Equal(new[] { "hevc", FormatIndex.DolbyVision7 }, loads.Select(f => f.Codec));
        var p8 = FormatIndex.LoadsOf(G(11), new[] { new MediaStream { Type = MediaStreamType.Video, Codec = "hevc", Width = 3840, Height = 2160, DvProfile = 8 } }, 60_000_0000);
        Assert.Equal(new[] { "hevc" }, p8.Select(f => f.Codec));
        Assert.Equal(new[] { (FormatIndex.DolbyVision7, G(10)) }, FormatIndex.Pick(loads.Concat(p8).Where(f => f.Codec == FormatIndex.DolbyVision7)).Select(f => (f.Codec, f.ItemId)));
    }

    [Fact]
    public void H264KindsLeftToSoftwareAreNamedOnTheirOwnAndCounted()
    {
        IReadOnlyList<HeaviestFile> L(int n, string? profile, int bits) =>
            FormatIndex.LoadsOf(G(n), new[] { new MediaStream { Type = MediaStreamType.Video, Codec = "h264", Width = 1440, Height = 1080, Profile = profile, BitDepth = bits } }, 60_000_0000);
        Assert.Equal(new[] { "h264", FormatIndex.H264Chroma }, L(20, "High 4:2:2", 10).Select(f => f.Codec));
        Assert.Equal(new[] { "h264", FormatIndex.H264Chroma }, L(21, "High 4:4:4 Predictive", 8).Select(f => f.Codec));
        Assert.Equal(new[] { "h264", FormatIndex.H264TenBit }, L(22, "High 10", 10).Select(f => f.Codec));
        Assert.Equal(new[] { "h264" }, L(23, "High", 8).Select(f => f.Codec));

        var picked = FormatIndex.Pick(L(20, "High 4:2:2", 10).Concat(L(21, "High 4:4:4 Predictive", 8)).Concat(L(22, "High 10", 10)).Concat(L(23, "High", 8)));
        Assert.Equal(4, picked.Single(f => f.Codec == "h264").Files);
        Assert.Equal(2, picked.Single(f => f.Codec == FormatIndex.H264Chroma).Files);
        Assert.Equal(1, picked.Single(f => f.Codec == FormatIndex.H264TenBit).Files);
    }

    [Fact]
    public void HouseholdShowsShapesNeverValues()
    {
        var time = new FakeTimeProvider(DateTimeOffset.FromUnixTimeMilliseconds(1_000));
        var store = new QueryTimeStore(time);
        var shape = QueryTimeStore.ShapeOf("GET", $"/Items/{G(5)}/Similar", new[] { "limit", "userId", "searchTerm" });
        Assert.Equal("/Items/{id}/Similar?searchterm&userid", shape);
        Assert.Equal("POST /Sessions/Playing", QueryTimeStore.ShapeOf("POST", "/Sessions/Playing", Array.Empty<string>()));
        store.Record(G(1), "a-1", 100, shape);
        store.Record(G(1), "a-2", 300, shape);
        store.Record(G(2), "b-1", 2_000, shape);
        store.Record(G(2), "b-2", 10, "/Shows/NextUp");
        var household = store.Household();
        Assert.Equal(shape, household[0].Shape);
        Assert.Equal(3, household[0].Count);
        Assert.Equal(2, household[0].People);
        Assert.Equal(300, household[0].MedianMs);
        Assert.Equal(2_000, household[0].MaxMs);
        time.Advance(QueryTimeStore.Keep + TimeSpan.FromMinutes(1));
        Assert.Empty(store.Household());
    }

    [Fact]
    public void ChangeCountersSayWhatChanged()
    {
        var counters = new Nitrate.Companion.Changes.ChangeCounters();
        var before = counters.For(G(1), null);
        counters.ItemChanged(Nitrate.Companion.Changes.ChangeCounters.Kind.Title);
        counters.WatchChanged(G(2));
        var after = counters.For(G(1), null);
        Assert.Equal(before.Epoch, after.Epoch);
        Assert.Equal(before.Library + 1, after.Library);
        // Someone else's watching isn't this person's change.
        Assert.Equal(before.Watch, after.Watch);
        Assert.Equal(before.Views, after.Views);
        counters.ItemChanged(Nitrate.Companion.Changes.ChangeCounters.Kind.Playlist);
        Assert.Equal(after.Library, counters.For(G(1), null).Library);
        Assert.Equal(after.Playlists + 1, counters.For(G(1), null).Playlists);
        counters.ItemChanged(Nitrate.Companion.Changes.ChangeCounters.Kind.Library);
        Assert.Equal(after.Views + 1, counters.For(G(1), null).Views);
        counters.WatchChanged(G(1));
        Assert.Equal(1, counters.For(G(1), null).Watch);
        Assert.Equal(new DateTimeOffset(2026, 1, 1, 0, 0, 0, TimeSpan.Zero).UtcTicks, counters.For(G(1), new DateTimeOffset(2026, 1, 1, 0, 0, 0, TimeSpan.Zero)).Because);
        // A new run of the logic: a new epoch, so apps load everything once.
        Assert.NotEqual(counters.Epoch, new Nitrate.Companion.Changes.ChangeCounters().Epoch);
    }
}
