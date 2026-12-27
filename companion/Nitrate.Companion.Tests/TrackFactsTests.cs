using System.Globalization;
using System.Text;
using Nitrate.Companion.Lines;
using Nitrate.Companion.Tracks;
using Xunit;

namespace Nitrate.Companion.Tests;

public class TrackFactsTests
{
    private const long Runtime = 24 * 60_000;

    /// <summary>An SRT with [count] lines of [length] ms spaced evenly from [from] to [to].</summary>
    private static string Srt(int count, long from, long to, long length = 2000, Func<int, string>? text = null)
    {
        var sb = new StringBuilder();
        var step = count > 1 ? (to - from) / (count - 1) : 0;
        for (var i = 0; i < count; i++)
        {
            var start = from + (i * step);
            sb.Append(CultureInfo.InvariantCulture, $"{i + 1}\n{Time(start)} --> {Time(start + length)}\n{text?.Invoke(i) ?? "Words, words."}\n\n");
        }

        return sb.ToString();
    }

    private static string Time(long ms) => TimeSpan.FromMilliseconds(ms).ToString(@"hh\:mm\:ss\,fff", CultureInfo.InvariantCulture);

    [Fact]
    public void FullSubtitlesSpreadThroughAndCoverTheTalking()
    {
        var cues = SubtitleText.Parse(Srt(320, 0, Runtime - 3000), keepAll: true);
        var facts = TrackMeasure.FromCues(3, cues, Runtime);
        Assert.Equal(320, facts.Lines);
        Assert.Equal(1.0, facts.Spread);
        Assert.True(facts.SpokenMs > 0.4 * Runtime);
        Assert.Equal(0, facts.Sounds);
    }

    [Fact]
    public void SignsBunchAtTheSongsAndCoverLittle()
    {
        // Opening song (first 90 s) and ending song (last 90 s), a few signs between.
        var srt = Srt(20, 0, 90_000) + Srt(4, 600_000, 700_000) + Srt(20, Runtime - 90_000, Runtime - 3000);
        var facts = TrackMeasure.FromCues(4, SubtitleText.Parse(srt, keepAll: true), Runtime);
        Assert.Equal(44, facts.Lines);
        Assert.True(facts.Spread <= 0.3, facts.Spread.ToString(CultureInfo.InvariantCulture));
        Assert.True(facts.SpokenMs < 0.1 * Runtime);
    }

    [Fact]
    public void SoundDescriptionsAndSpeakersAreCountedOnlyWhenReadingKinds()
    {
        var srt = Srt(10, 0, 60_000, text: i => i % 2 == 0 ? "[door slams]" : "JOHN: Who's there?");
        var all = SubtitleText.Parse(srt, keepAll: true);
        Assert.Equal(10, all.Count);
        Assert.Equal(1.0, TrackMeasure.FromCues(5, all, Runtime).Sounds);
        // Spoken-line search still drops cues with nothing said, and marks no sounds.
        var plain = SubtitleText.Parse(srt);
        Assert.Equal(5, plain.Count);
        Assert.DoesNotContain(plain, c => c.Marks.HasFlag(CueMarks.Sounds));
    }

    [Fact]
    public void OverlappingLinesCountOnceAndAnEmptyTrackHasNoSpread()
    {
        var cues = new List<LineCue> { new(0, 4000, "a"), new(2000, 6000, "b"), new(10_000, 11_000, "c") };
        var facts = TrackMeasure.FromCues(3, cues, Runtime);
        Assert.Equal(7000, facts.SpokenMs);
        var empty = TrackMeasure.FromCues(4, Array.Empty<LineCue>(), Runtime);
        Assert.Equal(0, empty.Lines);
        Assert.Equal(0, empty.Spread);
    }

    [Fact]
    public void PictureTracksAreMeasuredFromTheirPackets()
    {
        // PGS: a picture, then a small packet clearing it.
        var packets = new List<(long, long?, int)>();
        for (var i = 0; i < 300; i++)
        {
            var start = i * (Runtime / 300);
            packets.Add((start, null, 4000));
            packets.Add((start + 2500, null, 30));
        }

        var facts = TrackMeasure.FromPackets(6, packets, Runtime);
        Assert.Equal(300, facts.Lines);
        Assert.True(facts.Picture);
        Assert.Equal(1.0, facts.Spread);
        Assert.InRange(facts.SpokenMs, 300 * 2400L, 300 * 2600L);
        Assert.Equal(new LineIndexJob.SubtitlePacket(3, 1500, 2000, 4096), LineIndexJob.ParsePacket("3,1.500000,2.000000,4096"));
        Assert.Equal(new LineIndexJob.SubtitlePacket(12, 1500, null, 30), LineIndexJob.ParsePacket("12,1.500000,N/A,30"));
        Assert.Null(LineIndexJob.ParsePacket("garbage"));
    }

    [Fact]
    public void ASupFileBesideTheVideoListsEachPartOfADisplaySet()
    {
        // As ffprobe lists a .sup: composition, window, palette, picture and end at one moment, then
        // the clearing set's composition, window and end. The same 300 lines as inside a video.
        var packets = new List<(long, long?, int)>();
        for (var i = 0; i < 300; i++)
        {
            var start = i * (Runtime / 300);
            packets.AddRange(new (long, long?, int)[] { (start, null, 22), (start, null, 13), (start, null, 10), (start, null, 3900), (start, null, 3) });
            packets.AddRange(new (long, long?, int)[] { (start + 2500, null, 14), (start + 2500, null, 13), (start + 2500, null, 3) });
        }

        var facts = TrackMeasure.FromPackets(6, packets, Runtime);
        Assert.Equal(300, facts.Lines);
        Assert.InRange(facts.SpokenMs, 300 * 2400L, 300 * 2600L);
    }

    [Fact]
    public void ReadingsAreKeptPerFileVersion()
    {
        var store = new TrackFactsStore(new Nitrate.Companion.Storage.CompanionDb(":memory:"));
        var item = Guid.NewGuid();
        Assert.True(store.Needs(item, "v1"));
        store.Put(item, new TrackFactsResult("v1", Runtime, new[] { new SubtitleFacts(3, 10, 1000, 0.2) }, DateTimeOffset.UtcNow));
        Assert.False(store.Needs(item, "v1"));
        Assert.True(store.Needs(item, "v2"));
        store.KeepOnly(new HashSet<Guid>());
        Assert.Null(store.Get(item));
    }

    [Fact]
    public void WhetherReadingsAreCurrentIsToldWithoutTheDisk()
    {
        // The film's disk can't be asked here (no such file): a page only looked at must not need it.
        var film = new MediaBrowser.Controller.Entities.Movies.Movie { Id = Guid.NewGuid(), Path = "/asleep/Film.mkv", RunTimeTicks = Runtime * TimeSpan.TicksPerMillisecond };
        var streams = new List<MediaBrowser.Model.Entities.MediaStream>
        {
            new() { Type = MediaBrowser.Model.Entities.MediaStreamType.Subtitle, Index = 2, Codec = "subrip" },
        };
        var library = SmartCollectionTriggerTests.Fake.Of<MediaBrowser.Controller.Library.ILibraryManager>(f => f.Answers["GetItemById"] = _ => film);
        var sources = SmartCollectionTriggerTests.Fake.Of<MediaBrowser.Controller.Library.IMediaSourceManager>(f => f.Answers["GetMediaStreams"] = _ => streams);
        using var db = new Nitrate.Companion.Storage.CompanionDb(":memory:");
        using var index = new LineIndex(":memory:");
        var job = new LineIndexJob(index, library, sources, null!, Microsoft.Extensions.Logging.Abstractions.NullLogger<LineIndexJob>.Instance, db);
        var fixer = new Nitrate.Companion.TrackFixes.TrackFixer(db, library, sources, job, TimeProvider.System, Microsoft.Extensions.Logging.Abstractions.NullLogger<Nitrate.Companion.TrackFixes.TrackFixer>.Instance);

        Assert.Null(job.FactsVersion(film));
        var listed = job.FactsVersion(film, onDisk: false);
        Assert.NotNull(listed);
        var facts = new TrackFactsResult(listed.Value.Version, Runtime, Array.Empty<SubtitleFacts>(), DateTimeOffset.UtcNow);
        Assert.True(fixer.FactsCurrent(film.Id, facts));

        // A track made since moves the indexes: the library's list says so on its own.
        streams.Insert(0, new() { Type = MediaBrowser.Model.Entities.MediaStreamType.Subtitle, Index = 1, Codec = "subrip", IsExternal = true, Path = "/asleep/Film.en.forced.srt" });
        Assert.False(fixer.FactsCurrent(film.Id, facts));
    }

    [Fact]
    public async Task ASubtitleFileEditedUnderItsOldNameIsReadAgainWhenTheTitleIsInUse()
    {
        var folder = Directory.CreateTempSubdirectory().FullName;
        var video = Path.Combine(folder, "Film.mkv");
        var full = Path.Combine(folder, "Film.en.srt");
        var forced = Path.Combine(folder, "Film.en.forced.srt");
        File.WriteAllText(video, "video");
        File.WriteAllText(full, Srt(320, 0, Runtime - 3000));
        File.WriteAllText(forced, string.Empty);
        var film = new MediaBrowser.Controller.Entities.Movies.Movie { Id = Guid.NewGuid(), Path = video, RunTimeTicks = Runtime * TimeSpan.TicksPerMillisecond };
        var streams = new List<MediaBrowser.Model.Entities.MediaStream>
        {
            new() { Type = MediaBrowser.Model.Entities.MediaStreamType.Subtitle, Index = 2, Codec = "subrip", Language = "eng", IsExternal = true, Path = full },
            new() { Type = MediaBrowser.Model.Entities.MediaStreamType.Subtitle, Index = 3, Codec = "subrip", Language = "eng", IsExternal = true, IsForced = true, Path = forced },
        };
        var asked = new List<int>();
        var library = SmartCollectionTriggerTests.Fake.Of<MediaBrowser.Controller.Library.ILibraryManager>(f => f.Answers["GetItemById"] = _ => film);
        var sources = SmartCollectionTriggerTests.Fake.Of<MediaBrowser.Controller.Library.IMediaSourceManager>(f => f.Answers["GetMediaStreams"] = _ => streams);
        var text = SmartCollectionTriggerTests.Fake.Of<MediaBrowser.Controller.MediaEncoding.ISubtitleEncoder>(f => f.Answers["GetSubtitles"] = args =>
        {
            var index = (int)args![2]!;
            asked.Add(index);
            return Task.FromResult<Stream>(new MemoryStream(File.ReadAllBytes(streams.Single(s => s.Index == index).Path)));
        });
        using var db = new Nitrate.Companion.Storage.CompanionDb(":memory:");
        using var index = new LineIndex(":memory:");
        var store = new TrackFactsStore(db);
        var job = new LineIndexJob(index, library, sources, text, Microsoft.Extensions.Logging.Abstractions.NullLogger<LineIndexJob>.Instance, db, facts: store);
        int Lines(int stream) => store.Get(film.Id)!.Subtitles.Single(f => f.Index == stream).Lines;

        await job.MeasureTracksAsync(film, default);
        Assert.Equal((320, 0), (Lines(2), Lines(3)));
        Assert.Empty(job.BesideChanged(film, store.Get(film.Id)!));

        // The forced file gets its two lines. The nightly read doesn't look; a title in use does, at that file alone.
        File.WriteAllText(forced, Srt(2, 60_000, 70_000));
        asked.Clear();
        await job.MeasureTracksAsync(film, default);
        Assert.Empty(asked);
        Assert.Equal(new[] { 3 }, job.BesideChanged(film, store.Get(film.Id)!));
        await job.MeasureTracksAsync(film, default, inUse: true);
        Assert.Equal(new[] { 3 }, asked);
        Assert.Equal((320, 2), (Lines(2), Lines(3)));

        // Unchanged since: nothing more to read, also once kept and loaded again.
        await job.MeasureTracksAsync(film, default, inUse: true);
        Assert.Equal(new[] { 3 }, asked);
        Assert.Empty(job.BesideChanged(film, new TrackFactsStore(db).Get(film.Id)!));

        // The track spoken lines come from: they are read again with it.
        File.WriteAllText(full, Srt(300, 0, Runtime - 3000, text: _ => "A golden crown."));
        await job.MeasureTracksAsync(film, default, inUse: true);
        Assert.Equal(300, Lines(2));
        Assert.Equal(new[] { 3, 2, 2 }, asked);
        Directory.Delete(folder, true);
    }
}
