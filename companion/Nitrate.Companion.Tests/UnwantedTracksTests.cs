using System.Diagnostics;
using Nitrate.Companion.TrackFixes;
using Nitrate.Companion.Unwanted;
using Xunit;

namespace Nitrate.Companion.Tests;

public class UnwantedTracksTests
{
    private static readonly TrackRules English = new(["en"], ["eng"]);

    private static FileTrack Audio(int index, string? language, string? name = null) => new(index, true, language, name);

    private static FileTrack Subs(int index, string? language, string? name = null, bool forced = false, bool sdh = false) => new(index, false, language, name, Forced: forced, Sdh: sdh);

    private static int[] Removed(TrackPlan plan) => plan.Tracks.Where(t => t.Remove).Select(t => t.Track.Index).ToArray();

    private static string Why(TrackPlan plan, int index) => plan.Tracks.Single(t => t.Track.Index == index).Why;

    [Fact]
    public void OtherLanguagesGoAndTheOriginalStays()
    {
        var plan = TrackPlanner.Plan(English, "ja", [Audio(1, "jpn"), Audio(2, "en-US"), Audio(3, "fre"), Subs(4, "eng"), Subs(5, "ger")]);
        Assert.Equal([3, 5], Removed(plan));
        Assert.Equal("original", Why(plan, 1));
        Assert.Null(plan.Unsure);
    }

    [Fact]
    public void WithoutTheOriginalRuleItGoesToo() =>
        Assert.Equal([1], Removed(TrackPlanner.Plan(English with { KeepOriginal = false }, "ja", [Audio(1, "jpn"), Audio(2, "eng")])));

    [Fact]
    public void NoRulesRemoveNothing() =>
        Assert.Empty(Removed(TrackPlanner.Plan(TrackRules.None with { KeepCommentary = false, KeepSdh = false }, "en", [Audio(1, "fra"), Audio(2, "eng", "Commentary"), Subs(3, "eng", sdh: true), Subs(4, "eng")])));

    [Fact]
    public void OnlyTheKindAskedForIsTouched() =>
        Assert.Equal([3], Removed(TrackPlanner.Plan(new TrackRules([], ["eng"]), null, [Audio(1, "fra"), Audio(2, "eng"), Subs(3, "fra")])));

    [Fact]
    public void AFileKeepsItsAudioWhenNoneIsWanted()
    {
        var plan = TrackPlanner.Plan(English with { KeepOriginal = false }, "ja", [Audio(1, "jpn"), Audio(2, "kor")]);
        Assert.Empty(Removed(plan));
        Assert.Equal("last_audio", Why(plan, 1));
    }

    [Fact]
    public void CommentaryIsNeverTheOnlyAudioLeft()
    {
        var plan = TrackPlanner.Plan(English with { KeepOriginal = false }, "ja", [Audio(1, "jpn"), Audio(2, "eng", "Director's Commentary")]);
        Assert.Empty(Removed(plan));
        Assert.Equal("last_audio", Why(plan, 1));
    }

    [Fact]
    public void AnUnlabelledAudioTrackLeavesTheWholeFileAlone()
    {
        var plan = TrackPlanner.Plan(English, "en", [Audio(1, "eng"), Audio(2, "und"), Audio(3, "fra"), Subs(4, "fra")]);
        Assert.Empty(Removed(plan));
        Assert.Equal("unwanted_audio_language_unknown", plan.Unsure?.Code);
        Assert.Equal("unsure", Why(plan, 4));
    }

    [Fact]
    public void AnUnknownOriginalLanguageLeavesAudioAloneOnlyWhenItMatters()
    {
        Assert.Equal("unwanted_original_unknown", TrackPlanner.Plan(English, null, [Audio(1, "eng"), Audio(2, "fra")]).Unsure?.Code);
        Assert.Equal([2], Removed(TrackPlanner.Plan(English, null, [Audio(1, "eng"), Subs(2, "fra")])));
        Assert.Equal([2], Removed(TrackPlanner.Plan(English with { KeepOriginal = false }, null, [Audio(1, "eng"), Audio(2, "fra")])));
        Assert.Equal([2], Removed(TrackPlanner.Plan(English, null, [Audio(1, "eng") with { Original = true }, Audio(2, "fra")])));
    }

    [Fact]
    public void CommentaryGoesWhenAsked() =>
        Assert.Equal([2, 4], Removed(TrackPlanner.Plan(English with { KeepCommentary = false }, "en", [Audio(1, "eng"), Audio(2, "eng", "Commentary with the cast"), Subs(3, "eng"), Subs(4, "eng", "Commentary")])));

    [Fact]
    public void HearingImpairedSubtitlesGoOnlyWithPlainOnesToUseInstead()
    {
        var rules = English with { KeepSdh = false };
        Assert.Equal([3], Removed(TrackPlanner.Plan(rules, "en", [Audio(1, "eng"), Subs(2, "eng"), Subs(3, "eng", "English SDH")])));
        var alone = TrackPlanner.Plan(rules, "en", [Audio(1, "eng"), Subs(2, "eng", forced: true), Subs(3, "eng", sdh: true)]);
        Assert.Empty(Removed(alone));
        Assert.Equal("only_subtitles", Why(alone, 3));
    }

    [Fact]
    public void SubtitlesInNoKnownLanguageStay() =>
        Assert.Empty(Removed(TrackPlanner.Plan(English, "en", [Audio(1, "eng"), Subs(2, null), Subs(3, "und")])));

    [Fact]
    public void RulesAreKeptAsOneCodePerLanguage()
    {
        var tidy = TrackPlanner.Tidy(new TrackRules(["en", "eng", "fre", "und", ""], null!));
        Assert.Equal(["eng", "fra"], tidy.Audio);
        Assert.Empty(tidy.Subtitles);
        Assert.True(tidy.Same(new TrackRules(["fra", "eng"], [])));
    }

    [Fact]
    public void AKeptRunThatCannotBeReadIsForgotten() =>
        Assert.Null(UnwantedTracks.ReadRun("""{"Running":false,"ParentId":null}"""));

    [Fact]
    public void CountsAddUp()
    {
        var plan = TrackPlanner.Plan(English, "en", [Audio(1, "eng"), Audio(2, "fra") with { Bytes = 500 }, Subs(3, "fra")]);
        var counts = new DryRunCounts().With(new FilePlan(Guid.Empty, "A", null, null, null, "linked", null, 1, plan.Tracks)).With(new FilePlan(Guid.Empty, "B", null, null, null, "nothing", null, 1, []));
        Assert.Equal(new DryRunCounts(Nothing: 1, Linked: 1, Tracks: 2, FreedBytes: 500, UnknownSizes: 1), counts);
    }

    [Fact]
    public void ATracksNameFormatAndTagsAreReadFromTheFile()
    {
        static byte[] E(uint id, params byte[][] parts) => MkvTags.Element(id, parts.SelectMany(p => p).ToArray());
        static byte[] T(uint id, string s) => MkvTags.Element(id, System.Text.Encoding.UTF8.GetBytes(s));
        var track = E(0xAE, E(0x83, [17]), T(0x22B59C, "eng"), T(0x536E, "SDH é"), T(0x86, "S_HDMV/PGS"), E(0x55AB, [1]), E(0x55AF, [1]));
        var file = E(0x1A45DFA3, E(0x4286, [1])).Concat(E(0x18538067, E(0x1654AE6B, track))).ToArray();
        Assert.Equal(new MkvTrack(0, 17, "eng", true, false, "SDH é", "S_HDMV/PGS", HearingImpaired: true, Commentary: true), MkvTags.Read(new MemoryStream(file))[0]);
    }

    [Fact]
    public void HardLinksAreCounted()
    {
        if (!OperatingSystem.IsLinux())
        {
            return;
        }

        var folder = Directory.CreateTempSubdirectory();
        try
        {
            var file = Path.Combine(folder.FullName, "é.mkv");
            File.WriteAllText(file, "x");
            Assert.Equal(1, HardLinks.Count(file));
            using (var ln = Process.Start("ln", [file, Path.Combine(folder.FullName, "seeding.mkv")]))
            {
                ln.WaitForExit();
            }

            Assert.Equal(2, HardLinks.Count(file));
            Assert.Null(HardLinks.Count(Path.Combine(folder.FullName, "none")));
        }
        finally
        {
            folder.Delete(true);
        }
    }
}
