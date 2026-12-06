using MediaBrowser.Model.Entities;
using Nitrate.Companion.TrackFixes;
using Xunit;

namespace Nitrate.Companion.Tests;

public class TrackPickingTests
{
    private const string Srt = """
        1
        00:00:01,000 --> 00:00:03,000
        Where are you going?

        2
        00:00:02,000 --> 00:00:04,500
        {\an8}NORTH GATE

        3
        00:00:05,000 --> 00:00:07,000
        ♪ The river runs to the sea ♪

        4
        00:00:08,000 --> 00:00:09,000
        CLOSED

        5
        00:00:10,000 --> 00:00:12,000
        I don't know yet.

        """;

    private const string Ass = """
        [Script Info]
        Title: Episode 5

        [V4+ Styles]
        Format: Name, Fontname, Fontsize
        Style: Default,Arial,40
        Style: Sign,Arial,30

        [Events]
        Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
        Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,Hello there.
        Dialogue: 0,0:00:02.00,0:00:04.00,Sign,,0,0,0,,{\pos(320,80)}Ramen Shop
        Dialogue: 0,0:00:05.00,0:00:06.00,Default,,0,0,0,,{\pos(100,60)}Station
        Dialogue: 0,0:00:07.00,0:00:08.00,Default,,0,0,0,,Goodbye.
        """;

    [Fact]
    public void SrtSignsNeedThePictureUnlessTheyAreSongs()
    {
        var picked = TrackPicking.Signs(TrackPicking.Read(Srt, "srt").Cues);
        // The top-placed sign, the song, and the capital-letter sign; the overlapping dialogue line too (only kept if the picture shows writing).
        Assert.Contains(picked, p => p.Cue.Text.Contains("NORTH GATE", StringComparison.Ordinal) && p.NeedsPicture);
        Assert.Contains(picked, p => p.Why == "song" && !p.NeedsPicture);
        Assert.Contains(picked, p => p.Cue.Text == "CLOSED" && p.NeedsPicture);
        Assert.DoesNotContain(picked, p => p.Cue.Text == "I don't know yet.");
    }

    [Fact]
    public void AssSignsByStyleAndPositionAreCertainAndTheScriptKeepsItsStyles()
    {
        var subs = TrackPicking.Read(Ass, "ass");
        Assert.True(subs.IsAss);
        Assert.Equal(4, subs.Cues.Count);
        var picked = TrackPicking.Signs(subs.Cues);
        Assert.Equal(new[] { "sign style", "placed on screen" }, picked.Select(p => p.Why).ToArray());
        Assert.All(picked, p => Assert.False(p.NeedsPicture));
        var written = TrackPicking.Write(subs, picked.Select(p => p.Cue));
        Assert.Contains("Style: Sign,Arial,30", written, StringComparison.Ordinal);
        Assert.Contains("Ramen Shop", written, StringComparison.Ordinal);
        Assert.DoesNotContain("Hello there.", written, StringComparison.Ordinal);
        Assert.Equal(2, TrackPicking.Read(written, "ass").Cues.Count);
    }

    [Fact]
    public void ForeignLinesComeFromHearingImpairedMarksAndTheConversationAfterThem()
    {
        var full = TrackPicking.Read("""
            1
            00:00:01,000 --> 00:00:02,000
            We ride at dawn.

            2
            00:00:03,000 --> 00:00:04,000
            The horses are ready.

            3
            00:00:10,000 --> 00:00:11,000
            Did you hear that?

            """, "srt").Cues;
        var sdh = TrackPicking.Read("""
            1
            00:00:01,000 --> 00:00:02,000
            [speaking Dothraki] We ride at dawn.

            2
            00:00:03,000 --> 00:00:04,000
            The horses are ready.

            3
            00:00:10,000 --> 00:00:11,000
            [in English] Did you hear that?

            """, "srt").Cues;
        var picked = TrackPicking.Foreign(full, sdh, Array.Empty<IReadOnlyList<RawCue>>());
        Assert.Equal(new[] { "We ride at dawn.", "The horses are ready." }, picked.Select(p => p.Cue.Text).ToArray());
        Assert.All(picked, p => Assert.Equal("marked as Dothraki in the hearing-impaired track", p.Why));
    }

    [Fact]
    public void ForeignLinesMatchAnExistingForcedTrackByTime()
    {
        var full = new List<RawCue> { new(1000, 2000, "Hello."), new(5000, 6000, "Valar morghulis."), new(9000, 10_000, "Bye.") };
        var forced = new List<RawCue> { new(5100, 6000, "All men must die.") };
        var picked = TrackPicking.Foreign(full, null, new[] { forced });
        Assert.Equal("Valar morghulis.", picked.Single().Cue.Text);
    }

    [Fact]
    public void LanguageMarksAreReadButSoundsAreNot()
    {
        Assert.Equal("Dothraki", TrackPicking.LanguageMark("[Dothraki]"));
        Assert.Equal("High Valyrian", TrackPicking.LanguageMark("(speaking High Valyrian)"));
        Assert.Null(TrackPicking.LanguageMark("[Music playing]"));
        Assert.Null(TrackPicking.LanguageMark("[Door slams]"));
    }

    [Fact]
    public void AServerStreamAndAMatroskaTrackLineUpByTypeAndLanguage()
    {
        Assert.True(TrackFixer.SameTrack(new MediaStream { Type = MediaStreamType.Subtitle, Language = "eng" }, new MkvTrack(3, 17, "eng", false, true)));
        Assert.True(TrackFixer.SameTrack(new MediaStream { Type = MediaStreamType.Audio, Language = "jpn" }, new MkvTrack(1, 2, "ja-JP", true, false)));
        Assert.False(TrackFixer.SameTrack(new MediaStream { Type = MediaStreamType.Audio, Language = "eng" }, new MkvTrack(1, 17, "eng", true, false)));
        Assert.False(TrackFixer.SameTrack(new MediaStream { Type = MediaStreamType.Subtitle, Language = "eng" }, new MkvTrack(3, 17, "fre", false, false)));
    }

    [Fact]
    public void ABlankFrameShowsNoWriting()
    {
        Assert.False(FrameText.HasWriting(new byte[FrameText.Width * FrameText.Height], FrameText.Width, FrameText.Height));
    }

    [Fact]
    public void AForcedTrackIsPartialOnlyWhenItHoldsAFewOfTheFullTracksLines()
    {
        // A short forced track goes with audio in its own language; a full one translates everything.
        Assert.True(TrackPicking.Partial(40, 600));
        Assert.False(TrackPicking.Partial(590, 600));
        Assert.False(TrackPicking.Partial(210, 600));
        Assert.False(TrackPicking.Partial(10, 0));
    }

    [Fact]
    public void MadeTracksAreKnownByTheirNamesEarlierOnesIncluded()
    {
        Assert.Equal("foreign", TrackPicking.MadeKind("/tv/Show/S03E01.eng.Nitrate foreign lines.forced.srt"));
        Assert.Equal("signs", TrackPicking.MadeKind("/tv/Show/S03E01.eng.Nitrate signs and songs.forced.ass"));
        Assert.Equal("foreign", TrackPicking.MadeKind("/tv/Show/S03E01.eng.Foreign lines.forced.srt"));
        Assert.Equal("signs", TrackPicking.MadeKind("/tv/Show/S03E01.eng.Signs and songs.forced.srt"));
        Assert.Null(TrackPicking.MadeKind("/tv/Show/S03E01.eng.forced.srt"));
        Assert.Null(TrackPicking.MadeKind("/tv/Show/S03E01.eng.srt"));
        Assert.Null(TrackPicking.MadeKind(null));
    }

    [Fact]
    public void AMadeTrackIsNamedForNitrateAndEveryEarlierNameIsCheckedBeforeMakingAnother()
    {
        var names = TrackPicking.MadeNames(Path.Combine("tv", "Show", "S03E01.mkv"), "eng", "foreign", "srt");
        Assert.Equal(Path.Combine("tv", "Show", "S03E01.eng.Nitrate foreign lines.forced.srt"), names[0]);
        Assert.Contains(Path.Combine("tv", "Show", "S03E01.eng.Foreign lines.forced.srt"), names);
        Assert.Contains(Path.Combine("tv", "Show", "S03E01.eng.Nitrate foreign lines.forced.ass"), names);
        Assert.All(names, n => Assert.Equal("foreign", TrackPicking.MadeKind(n)));
    }

    [Fact]
    public void AMadeAssScriptSaysItIsNitratesInItsHeader()
    {
        var marked = TrackPicking.MarkMade("[Script Info]\nTitle: Episode 1\nScriptType: v4.00+\n", TrackPicking.MadeSigns);
        Assert.Equal("[Script Info]\n; Made by Nitrate: Nitrate signs and songs\nTitle: Episode 1\nScriptType: v4.00+\n", marked);
        Assert.Equal("1\n00:00:01,000 --> 00:00:02,000\nHi\n", TrackPicking.MarkMade("1\n00:00:01,000 --> 00:00:02,000\nHi\n", TrackPicking.MadeSigns));
    }
}
