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

    private static TrackPlan Plan(TrackRules rules, string? original, FileTrack[] tracks) => TrackPlanner.Plan(rules, ["en"], [original], tracks);

    private static int[] Removed(TrackPlan plan) => plan.Tracks.Where(t => t.Remove).Select(t => t.Track.Index).ToArray();

    private static string Why(TrackPlan plan, int index) => plan.Tracks.Single(t => t.Track.Index == index).Why;

    [Fact]
    public void OtherLanguagesGoAndTheOriginalStays()
    {
        var plan = Plan(English, "ja", [Audio(1, "jpn"), Audio(2, "en-US"), Audio(3, "fre"), Subs(4, "eng"), Subs(5, "ger")]);
        Assert.Equal([3, 5], Removed(plan));
        Assert.Equal("original", Why(plan, 1));
        Assert.Null(plan.Unsure);
    }

    [Fact]
    public void AllLanguagesKeptMeansNoneGoForTheirs()
    {
        FileTrack[] tracks = [Audio(1, "fra"), Audio(2, "eng"), Subs(3, "fra"), Subs(4, "eng")];
        Assert.Equal([3], Removed(Plan(new TrackRules([], [], AllAudio: true), "en", tracks)));
        Assert.Equal([1], Removed(Plan(new TrackRules([], [], AllSubtitles: true), "en", tracks)));
        Assert.Equal("all", Why(Plan(new TrackRules([], [], AllAudio: true), "en", tracks), 1));
    }

    [Fact]
    public void BeforeAnyoneChoosesOnlyTheLanguagesAlwaysKeptAreKept() =>
        Assert.Equal([3, 5], Removed(Plan(TrackRules.Unset, "ja", [Audio(1, "jpn"), Audio(2, "eng"), Audio(3, "fra"), Subs(4, "eng"), Subs(5, "fra")])));

    [Fact]
    public void AFileKeepsItsAudioWhenNoneIsWanted()
    {
        var plan = Plan(English, "de", [Audio(1, "jpn"), Audio(2, "kor")]);
        Assert.Empty(Removed(plan));
        Assert.Equal("last_audio", Why(plan, 1));
    }

    [Fact]
    public void CommentaryIsNeverTheOnlyAudioLeft()
    {
        var plan = Plan(English, "de", [Audio(1, "jpn"), Audio(2, "eng", "Director's Commentary")]);
        Assert.Empty(Removed(plan));
        Assert.Equal("last_audio", Why(plan, 1));
    }

    [Fact]
    public void AnUnlabelledAudioTrackLeavesTheWholeFileAlone()
    {
        var plan = Plan(English, "en", [Audio(1, "eng"), Audio(2, "und"), Audio(3, "fra"), Subs(4, "fra"), Subs(5, "eng")]);
        Assert.Empty(Removed(plan));
        Assert.Equal("unwanted_audio_language_unknown", plan.Unsure?.Code);
        Assert.Equal("unsure", Why(plan, 4));
    }

    [Fact]
    public void AnUnknownOriginalLanguageLeavesTheWholeFileAlone()
    {
        Assert.Equal("unwanted_original_unknown", Plan(English, null, [Audio(1, "eng"), Audio(2, "fra")]).Unsure?.Code);
        Assert.Equal("unwanted_original_unknown", Plan(English, "xx", [Audio(1, "eng"), Subs(2, "eng"), Subs(3, "fra")]).Unsure?.Code);
        Assert.Null(Plan(English, null, [Audio(1, "eng"), Subs(2, "eng")]).Unsure);
    }

    [Theory]
    [InlineData("cn", "yue")]
    [InlineData("cn", "chi")]
    [InlineData("hy", "arm")]
    [InlineData("ka", "geo")]
    [InlineData("sh", "hrv")]
    [InlineData("sr", "scc")]
    [InlineData("nb", "nor")]
    [InlineData("tl", "fil")]
    [InlineData("id", "may")]
    [InlineData("fa", "per")]
    [InlineData("iw", "heb")]
    [InlineData("pt-BR", "por")]
    public void TheOriginalIsKnownByAnyOfItsCodes(string original, string tagged) =>
        Assert.Equal([3], Removed(Plan(English, original, [Audio(1, tagged), Audio(2, "eng"), Audio(3, "fra")])));

    [Theory]
    [InlineData("xx")]
    [InlineData("qq")]
    [InlineData("English")]
    [InlineData(" ")]
    [InlineData("zxx")]
    [InlineData("tlh")]
    [InlineData("art-x-dothraki")]
    [InlineData("qtz")]
    public void ACodeNotRecognisedIsNoLanguage(string code) => Assert.Null(TrackPlanner.Language(code));

    /// <summary>Klingon, Sindarin, Quenya, "artificial", "no code of its own", private codes and one mistyped.</summary>
    [Theory]
    [InlineData("tlh")]
    [InlineData("sjn")]
    [InlineData("qya")]
    [InlineData("art")]
    [InlineData("art-x-dothraki")]
    [InlineData("mis")]
    [InlineData("qaa")]
    [InlineData("qtz")]
    [InlineData("dothraki")]
    [InlineData("frx")]
    public void AnInventedLanguagesTracksStay(string code)
    {
        var plan = Plan(English, "en", [Audio(1, "eng"), Audio(2, "eng", "Commentary"), Subs(3, "eng"), Subs(4, code, "Dothraki"), Subs(5, "fra")]);
        Assert.Equal([5], Removed(plan));
        Assert.Equal("unrecognized", Why(plan, 4));
        Assert.Equal(code, plan.Tracks.Single(t => t.Track.Index == 4).Track.Language);
        Assert.Empty(Removed(Plan(English, "en", [Audio(1, "eng"), Audio(2, code), Audio(3, "fra")])));
    }

    /// <summary>Jellyfin may keep a language's name it has no code for on an episode: the show's language still counts.</summary>
    [Fact]
    public void AnEpisodesUnknownLanguageDoesNotHideItsShows()
    {
        FileTrack[] tracks = [Audio(1, "eng"), Audio(2, "jpn"), Audio(3, "fra")];
        Assert.Equal(["eng"], OriginalLanguages.Named(["American Sign Language", "en", null, "eng"]));
        Assert.Equal([2, 3], Removed(TrackPlanner.Plan(English, ["en"], ["American Sign Language", "en"], tracks)));
        // Two answers protect both.
        Assert.Equal([3], Removed(TrackPlanner.Plan(English, ["en"], ["en", "ja"], tracks)));
        Assert.Equal(TrackPlanner.OriginalUnknown, TrackPlanner.Plan(English, ["en"], ["American Sign Language", null], tracks).Unsure?.Code);
    }

    /// <summary>A provider that went by the name alone may have found another title.</summary>
    [Fact]
    public void AProvidersAnswerCountsOnlyForTheSameTitle()
    {
        var asked = new Dictionary<string, string> { ["Imdb"] = "tt1", ["Tvdb"] = string.Empty };
        Assert.True(OriginalLanguages.SameTitle(asked, new Dictionary<string, string> { ["imdb"] = "tt1", ["Tmdb"] = "5" }));
        Assert.False(OriginalLanguages.SameTitle(asked, new Dictionary<string, string> { ["Imdb"] = "tt2", ["Tvdb"] = string.Empty }));
        Assert.False(OriginalLanguages.SameTitle(asked, null));
    }

    [Fact]
    public void LanguagesPeopleChooseAreAllRecognized() =>
        Assert.All("eng jpn spa fra deu ita por kor zho rus nld swe nor dan fin pol hin ara".Split(' '), c => Assert.Equal(c, TrackPlanner.Language(c)));

    [Fact]
    public void WithoutAServerLanguageNothingGoesForItsLanguage()
    {
        var plan = TrackPlanner.Plan(English, [null, ""], ["ja"], [Audio(1, "jpn"), Audio(2, "eng"), Audio(3, "fra")]);
        Assert.Empty(Removed(plan));
        Assert.Equal("unwanted_no_server_language", plan.Unsure?.Code);
    }

    [Fact]
    public void ALostLanguageChoiceStillKeepsTheServersAndTheOriginal()
    {
        // The choice reads only Spanish: English (the server's) and Japanese (the original) stay all the same.
        var plan = Plan(new TrackRules(["es"], ["es"]), "ja", [Audio(1, "jpn"), Audio(2, "eng"), Audio(3, "fra"), Subs(4, "jpn"), Subs(5, "eng"), Subs(6, "fra")]);
        Assert.Equal([3, 6], Removed(plan));
        Assert.Equal(["original", "server", "original", "server"], new[] { 1, 2, 4, 5 }.Select(i => Why(plan, i)));
    }

    /// <summary>The promise itself, tried on every choice of rules and every mix of tracks in four languages and none.</summary>
    [Fact]
    public void NoRulesEverRemoveTheServersOrTheOriginalLanguage()
    {
        string?[] languages = ["eng", "jpn", "fra", "deu", null];
        IReadOnlyList<string>[] choices = [[], ["eng"], ["fra"], ["jpn", "deu"], ["spa"]];
        var rules = from a in choices from s in choices select new TrackRules(a, s);
        var mixes = Enumerable.Range(1, 1023).Select(m => Enumerable.Range(0, 10).Where(i => (m & (1 << i)) != 0).Select(i => i < 5 ? Audio(i, languages[i]) : Subs(i, languages[i - 5])).ToArray()).ToList();
        foreach (var rule in rules)
        {
            foreach (var original in new[] { "en", "ja", "fr", null })
            {
                foreach (var mix in mixes)
                {
                    var plan = Plan(rule, original, mix);
                    var gone = plan.Tracks.Where(t => t.Remove).Select(t => t.Track).ToList();
                    Assert.DoesNotContain(gone, t => t.Language is null or "eng" || t.Language == TrackPlanner.Language(original));
                    Assert.True(original != null || gone.Count == 0);
                    Assert.All(new[] { true, false }, audio => Assert.True(!mix.Any(t => t.Audio == audio) || plan.Tracks.Any(t => t.Track.Audio == audio && !t.Remove)));
                }
            }
        }
    }

    [Fact]
    public void AFileNeverLosesAllItsSubtitles()
    {
        var plan = Plan(English, "en", [Audio(1, "eng"), Subs(2, "fra"), Subs(3, "deu")]);
        Assert.Empty(Removed(plan));
        Assert.Equal("last_subtitles", Why(plan, 2));
    }

    [Fact]
    public void AnAssumedLanguageKeepsATrackButNeverRemovesIt()
    {
        var untagged = Audio(1, "eng") with { Assumed = true };
        Assert.Equal([2], Removed(Plan(English, "en", [untagged, Audio(2, "fra")])));
        var german = TrackPlanner.Plan(new TrackRules(["de"], []), ["de"], ["de"], [untagged, Audio(2, "deu")]);
        Assert.Empty(Removed(german));
        Assert.Equal("unknown_language", Why(german, 1));
    }

    [Theory]
    [InlineData(null)]
    [InlineData("")]
    [InlineData("null")]
    [InlineData("{}")]
    [InlineData("{\"Audio\":[\"eng\"")]
    [InlineData("{\"Audio\":[\"eng\"]}")]
    public void LostOrDamagedRulesAreNoRules(string? kept) => Assert.Null(UnwantedTracks.ReadRules(kept));

    [Theory]
    [InlineData("English (Hearing Impaired)", true)]
    [InlineData("english sdh", true)]
    [InlineData("English_SDH", true)]
    [InlineData("English [CC]", true)]
    [InlineData("Closed Captions", true)]
    [InlineData("Deutsch für Hörgeschädigte", true)]
    [InlineData("Français (malentendants)", true)]
    [InlineData("Hi", false)]
    [InlineData("English", false)]
    [InlineData("Access", false)]
    public void HearingImpairedSubtitlesAreKnownByName(string name, bool sdh) => Assert.Equal(sdh, TrackPlanner.Named(Subs(1, "eng", name)).Sdh);

    private static Nitrate.Companion.Tracks.SubtitleFacts Read(int index, int lines, double sounds = 0, bool picture = false, double spread = 1) => new(index, lines, lines * 2_000L, spread, sounds, picture);

    private static IReadOnlyList<FileTrack> WithContents(FileTrack[] tracks, params Nitrate.Companion.Tracks.SubtitleFacts[] read) => TrackPlanner.WithContents(tracks, new(string.Empty, 6_000_000, read, DateTimeOffset.UnixEpoch));

    [Fact]
    public void UntaggedHearingImpairedSubtitlesAreKnownByWhatTheySay()
    {
        var tracks = WithContents([Audio(1, "eng"), Subs(2, "eng"), Subs(3, "eng")], Read(2, 1000, 0.01), Read(3, 1200, 0.2));
        Assert.Equal([3], Removed(Plan(English with { KeepSdh = false }, "en", [.. tracks])));
        Assert.Empty(Removed(Plan(English, "en", [.. tracks])));
    }

    [Fact]
    public void AnUntaggedSignsTrackOrOneNotReadIsNothingToUseInstead()
    {
        var rules = English with { KeepSdh = false };
        FileTrack[] file = [Audio(1, "eng"), Subs(2, "eng"), Subs(3, "eng", sdh: true)];
        Assert.Empty(Removed(Plan(rules, "en", [.. WithContents(file, Read(2, 40), Read(3, 1200, 0.2))])));
        Assert.Empty(Removed(Plan(rules, "en", file)));
        Assert.Equal("plain_unread", Why(Plan(rules, "en", file), 3));
    }

    [Fact]
    public void EnglishLeftOutOfAFileThatWritesTheOthersIsEnglish()
    {
        MkvTrack Track(int ordinal, int type, string? language) => new(ordinal, type, language, true, false);
        Assert.True(UnwantedTracks.EnglishLeftOut([Track(0, 1, "und"), Track(1, 2, null), Track(2, 17, "ita"), Track(3, 17, null)]));
        // English written on some: leaving it out of others means nothing. None written: neither does that.
        Assert.False(UnwantedTracks.EnglishLeftOut([Track(0, 1, "und"), Track(1, 2, "en"), Track(2, 17, "ita"), Track(3, 17, null)]));
        Assert.False(UnwantedTracks.EnglishLeftOut([Track(0, 1, null), Track(1, 2, null), Track(2, 17, null)]));

        var rules = English with { KeepSdh = false };
        FileTrack[] file = [Audio(1, "ita"), Subs(2, "eng") with { Full = true, Assumed = true }, Subs(3, "eng", "SDH") with { Assumed = true }];
        Assert.Equal("plain_untagged", Why(Plan(rules, "it", file), 3));
        Assert.Equal([3], Removed(Plan(rules, "it", [.. file.Select(t => t with { Implied = t.Assumed })])));
        // One of a few lines only is still nothing to use instead.
        Assert.Equal("only_subtitles", Why(Plan(rules, "it", [.. file.Select(t => t with { Implied = t.Assumed, Full = false })]), 3));
    }

    [Fact]
    public void PictureSubtitlesWithMoreLinesAreOnlyLikelyHearingImpairedAndStay()
    {
        var tracks = WithContents([Audio(1, "eng"), Subs(2, "eng"), Subs(3, "eng"), Subs(4, "fra"), Subs(5, "eng", "Commentary")], Read(2, 1000, picture: true), Read(3, 1300, picture: true), Read(4, 1290, picture: true), Read(5, 2000, picture: true));
        Assert.Equal([3], tracks.Where(t => t.SdhLikely).Select(t => t.Index));
        var plan = Plan(English with { KeepSdh = false }, "en", [.. tracks]);
        Assert.Equal([4], Removed(plan));
        Assert.Equal("sdh_likely", Why(plan, 3));
        // Tagged, with plain ones read: picture subtitles go like any other.
        Assert.Equal([3], Removed(Plan(English with { KeepSdh = false }, "en", [.. WithContents([Audio(1, "eng"), Subs(2, "eng"), Subs(3, "eng", sdh: true)], Read(2, 1000, picture: true), Read(3, 1300, picture: true))])));
    }

    [Fact]
    public void CommentaryGoesWhenAsked() =>
        Assert.Equal([2, 4], Removed(Plan(English with { KeepCommentary = false }, "en", [Audio(1, "eng"), Audio(2, "eng", "Commentary with the cast"), Subs(3, "eng"), Subs(4, "eng", "Commentary")])));

    [Fact]
    public void HearingImpairedSubtitlesGoOnlyWithPlainOnesToUseInstead()
    {
        var rules = English with { KeepSdh = false };
        Assert.Equal([3], Removed(Plan(rules, "en", [Audio(1, "eng"), Subs(2, "eng") with { Full = true }, Subs(3, "eng", "English SDH")])));
        var alone = Plan(rules, "en", [Audio(1, "eng"), Subs(2, "eng", forced: true), Subs(3, "eng", sdh: true)]);
        Assert.Empty(Removed(alone));
        Assert.Equal("only_subtitles", Why(alone, 3));
    }

    [Fact]
    public void SubtitlesInNoKnownLanguageStay() =>
        Assert.Empty(Removed(Plan(English, "en", [Audio(1, "eng"), Subs(2, null), Subs(3, "und")])));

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
        var plan = Plan(English, "en", [Audio(1, "eng"), Audio(2, "fra") with { Bytes = 500 }, Subs(3, "fra"), Subs(4, "eng")]);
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
