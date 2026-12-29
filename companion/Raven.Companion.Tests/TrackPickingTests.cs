using MediaBrowser.Model.Entities;
using Raven.Companion.TrackFixes;
using Xunit;

namespace Raven.Companion.Tests;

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
    public void TheHearingImpairedTrackDecidesWhetherAForeignLineIsMeantToBeFollowed()
    {
        var foreign = new List<PickedCue>
        {
            // The SDH track translates it: meant to be followed.
            new(new RawCue(1000, 3000, "We ride at dawn."), TrackPicking.HeardForeign, Group: TrackPicking.GroupForeign),
            // The SDH track only describes it, although the full track translates it: not meant to be followed.
            new(new RawCue(5000, 7000, "Leave him, he is nothing."), TrackPicking.HeardForeign, Group: TrackPicking.GroupForeign),
            // The SDH track writes it as spoken.
            new(new RawCue(9000, 11_000, "Where is the money?"), TrackPicking.HeardForeign, Group: TrackPicking.GroupForeign),
            // Nothing in the SDH track then: kept.
            new(new RawCue(13_000, 15_000, "The horses are ready."), TrackPicking.HeardForeign, Group: TrackPicking.GroupForeign),
            // From an existing forced track: someone chose it.
            new(new RawCue(17_000, 19_000, "Run."), TrackPicking.FromForcedTrack, Group: TrackPicking.GroupForeign),
        };
        var sdh = new List<RawCue>
        {
            new(1000, 3000, "[speaking Dothraki] We ride at dawn."),
            new(5000, 7000, "[speaking Spanish]"),
            new(9000, 11_000, "MAN: ¿Dónde está el dinero?"),
            new(17_000, 19_000, "[in Spanish]"),
        };
        var (kept, leftOut, judged) = TrackPicking.SdhDecides(foreign, sdh, "eng");
        Assert.True(judged);
        Assert.Equal(new[] { "We ride at dawn.", "The horses are ready.", "Run." }, kept.Select(p => p.Cue.Text).ToArray());
        Assert.Equal(2, leftOut);
        Assert.Equal(foreign, TrackPicking.SdhDecides(foreign, null, "eng").Kept);
    }

    [Fact]
    public void AHearingImpairedTrackThatNeverTranslatesDoesNotJudge()
    {
        // Defiance: Nolan speaks Irathient, subtitled on screen; the SDH track only ever describes it.
        var foreign = new List<PickedCue>
        {
            new(new RawCue(1000, 3000, "Put the gun down."), TrackPicking.HeardForeign, Group: TrackPicking.GroupForeign),
            new(new RawCue(5000, 7000, "I know who you are."), TrackPicking.HeardForeign, Group: TrackPicking.GroupForeign),
        };
        var sdh = new List<RawCue> { new(1000, 3000, "[speaking Irathient]"), new(5000, 7000, "[Irathient]"), new(9000, 10_000, "[in English] Let's go.") };
        var (kept, leftOut, judged) = TrackPicking.SdhDecides(foreign, sdh, "eng");
        Assert.False(judged);
        Assert.Equal(foreign, kept);
        Assert.Equal(0, leftOut);
    }

    [Fact]
    public void LinesWithTheirTranslationBurnedIntoThePictureAreLeftOut()
    {
        var foreign = new List<PickedCue>
        {
            new(new RawCue(1000, 3000, "Put the gun down."), TrackPicking.HeardForeign, Group: TrackPicking.GroupForeign),
            new(new RawCue(5000, 7000, "I know who you are."), TrackPicking.HeardForeign, Group: TrackPicking.GroupForeign),
            new(new RawCue(9000, 11_000, "Run."), TrackPicking.FromForcedTrack, Group: TrackPicking.GroupForeign),
        };
        // Writing low in the picture under the first and the third; the second only briefly.
        var low = new List<(long, long)> { (900, 3100), (6500, 7000), (8000, 12_000) };
        var (kept, leftOut) = TrackPicking.BurnedIn(foreign, low);
        Assert.Equal(new[] { "I know who you are.", "Run." }, kept.Select(p => p.Cue.Text).ToArray());
        Assert.Equal(1, leftOut);
        Assert.Equal(foreign, TrackPicking.BurnedIn(foreign, null).Kept);
    }

    [Fact]
    public void ABareMarkCountsOnceTheTrackNamesTheLanguageInFull()
    {
        var sdh = new List<RawCue> { new(1000, 2000, "[speaking Irathient] Put it down."), new(5000, 6000, "[Castithan]"), new(8000, 9000, "[Irathient]") };
        var named = TrackPicking.NamedLanguages(sdh);
        Assert.Equal("Irathient", TrackPicking.LanguageMark("[Irathient]", named));
        Assert.Null(TrackPicking.LanguageMark("[Irathient]"));
        // Never named in full in this track: still unknown.
        Assert.Null(TrackPicking.LanguageMark("[Castithan]", named));
        var full = new List<RawCue> { new(1000, 2000, "Put it down."), new(8000, 9000, "Not here.") };
        Assert.Equal(new[] { "Put it down.", "Not here." }, TrackPicking.Foreign(full, sdh, Array.Empty<IReadOnlyList<RawCue>>()).Select(p => p.Cue.Text).ToArray());
    }

    [Fact]
    public void SongsSungInTheAudiosLanguageAreLeftOut()
    {
        var japanese = new PickedCue(new RawCue(1000, 5000, "♪ Fly over the sea ♪"), "song", Group: TrackPicking.GroupSong);
        var english = new PickedCue(new RawCue(6000, 9000, "♪ Hold on to me ♪"), "song", Group: TrackPicking.GroupSong);
        var music = new PickedCue(new RawCue(10_000, 12_000, "♪ La la la ♪"), "song", Group: TrackPicking.GroupSong);
        var songs = new[] { japanese, english, music };
        var heard = new List<(RawCue, Raven.Companion.Hosting.Heard)>
        {
            (japanese.Cue, new Raven.Companion.Hosting.Heard(true, 0.05f)),
            (english.Cue, new Raven.Companion.Hosting.Heard(true, 0.9f)),
            // No voice heard over the music: kept.
            (music.Cue, new Raven.Companion.Hosting.Heard(false, 0.9f)),
        };
        var (kept, leftOut) = TrackPicking.SongsToKeep(songs, heard);
        Assert.Equal(new[] { japanese, music }, kept);
        Assert.Equal(1, leftOut);
        // Not listened to: every song kept.
        Assert.Equal(songs, TrackPicking.SongsToKeep(songs, null).Kept);
    }

    [Fact]
    public void SignsAndSongsAreGroupedApart()
    {
        var picked = TrackPicking.Signs(TrackPicking.Read(Srt, "srt").Cues);
        Assert.Equal(TrackPicking.GroupSong, picked.Single(p => p.Cue.Text.Contains('♪')).Group);
        Assert.All(picked.Where(p => !p.Cue.Text.Contains('♪')), p => Assert.Equal(TrackPicking.GroupSign, p.Group));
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
        Assert.Equal("foreign", TrackPicking.MadeKind("/tv/Show/S03E01.eng.Raven foreign lines.forced.srt"));
        Assert.Equal("signs", TrackPicking.MadeKind("/tv/Show/S03E01.eng.Raven signs and songs.forced.ass"));
        Assert.Equal("foreign", TrackPicking.MadeKind("/tv/Show/S03E01.eng.Foreign lines.forced.srt"));
        Assert.Equal("signs", TrackPicking.MadeKind("/tv/Show/S03E01.eng.Signs and songs.forced.srt"));
        Assert.Equal("foreign", TrackPicking.MadeKind("/tv/Show/S03E01.eng.Nitrate foreign lines.forced.srt"));
        Assert.Equal("signs", TrackPicking.MadeKind("/tv/Show/S03E01.eng.Nitrate signs and songs.forced.ass"));
        Assert.Null(TrackPicking.MadeKind("/tv/Show/S03E01.eng.forced.srt"));
        Assert.Null(TrackPicking.MadeKind("/tv/Show/S03E01.eng.srt"));
        Assert.Null(TrackPicking.MadeKind(null));
    }

    [Fact]
    public void AMadeTrackIsNamedForRavenAndEveryEarlierNameIsCheckedBeforeMakingAnother()
    {
        var names = TrackPicking.MadeNames(Path.Combine("tv", "Show", "S03E01.mkv"), "eng", "foreign", "srt");
        Assert.Equal(Path.Combine("tv", "Show", "S03E01.eng.Raven foreign lines.forced.srt"), names[0]);
        Assert.Contains(Path.Combine("tv", "Show", "S03E01.eng.Foreign lines.forced.srt"), names);
        Assert.Contains(Path.Combine("tv", "Show", "S03E01.eng.Raven foreign lines.forced.ass"), names);
        Assert.Contains(Path.Combine("tv", "Show", "S03E01.eng.Nitrate foreign lines.forced.srt"), names);
        Assert.All(names, n => Assert.Equal("foreign", TrackPicking.MadeKind(n)));
    }

    [Fact]
    public void AMadeAssScriptSaysItIsRavensInItsHeader()
    {
        var marked = TrackPicking.MarkMade("[Script Info]\nTitle: Episode 1\nScriptType: v4.00+\n", TrackPicking.MadeSigns);
        Assert.Equal("[Script Info]\n; Made by Raven: Raven signs and songs\nTitle: Episode 1\nScriptType: v4.00+\n", marked);
        Assert.Equal("1\n00:00:01,000 --> 00:00:02,000\nHi\n", TrackPicking.MarkMade("1\n00:00:01,000 --> 00:00:02,000\nHi\n", TrackPicking.MadeSigns));
    }
}
