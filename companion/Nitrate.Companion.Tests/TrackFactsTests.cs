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
        Assert.Equal((1500L, (long?)2000, 4096), LineIndexJob.ParsePacket("1.500000,2.000000,4096"));
        Assert.Equal((1500L, (long?)null, 30), LineIndexJob.ParsePacket("1.500000,N/A,30"));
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
    public void HouseholdWaysCountPeopleNeverNames()
    {
        var ways = new HouseholdWays(new Nitrate.Companion.Storage.CompanionDb(":memory:"), TimeProvider.System);
        Assert.True(ways.SetHousehold("jpn", "ORIGINAL_SUBTITLES"));
        Assert.False(ways.SetHousehold("jpn", "SOMETHING"));
        Assert.False(ways.SetHousehold("../x", "DUB"));
        Assert.True(ways.SetHousehold("*", "DUB"));
        var (a, b, c, gone) = (Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid());
        ways.SetMine(a, new Dictionary<string, string> { ["jpn"] = "DUB", ["kor"] = "ORIGINAL_SUBTITLES" });
        ways.SetMine(b, new Dictionary<string, string> { ["jpn"] = "DUB", ["bad"] = "NOPE" });
        ways.SetMine(c, new Dictionary<string, string> { ["JPN"] = "ORIGINAL_SUBTITLES" });
        ways.SetMine(gone, new Dictionary<string, string> { ["jpn"] = "DUB" });
        var all = ways.All(id => id != gone);
        var jpn = all.Languages.Single(l => l.Language == "jpn");
        Assert.Equal("ORIGINAL_SUBTITLES", jpn.Way);
        Assert.Equal(2, jpn.People["DUB"]);
        Assert.Equal(1, jpn.People["ORIGINAL_SUBTITLES"]);
        Assert.Null(all.Languages.Single(l => l.Language == "kor").Way);
        // "Every other language" comes last.
        Assert.Equal("*", all.Languages[^1].Language);
        // Clearing the admin's way: the line stays while people watch the language.
        ways.SetHousehold("jpn", null);
        Assert.Null(ways.All().Languages.Single(l => l.Language == "jpn").Way);
    }
}
