using Raven.Companion.Intros;
using Xunit;

namespace Raven.Companion.Tests;

public class IntroTests
{
    private const int Rate = AudioPrint.SampleRate;

    /// <summary>Sound that changes every 0.2 s: a few tones chosen by [seed], like music or speech.</summary>
    private static short[] Sound(int seed, double seconds)
    {
        var random = new Random(seed);
        var samples = new short[(int)(seconds * Rate)];
        var block = Rate / 5;
        var tones = new double[3];
        for (var i = 0; i < samples.Length; i++)
        {
            if (i % block == 0)
            {
                for (var t = 0; t < tones.Length; t++)
                {
                    tones[t] = 300 + (random.NextDouble() * 1700);
                }
            }

            double v = 0;
            foreach (var hz in tones)
            {
                v += Math.Sin(2 * Math.PI * hz * i / Rate);
            }

            samples[i] = (short)(v * 3000);
        }

        return samples;
    }

    /// <summary>[parts] one after another, with a little noise and a gain of its own (another encode).</summary>
    private static short[] Episode(int noiseSeed, double gain, params short[][] parts)
    {
        var random = new Random(noiseSeed);
        return parts.SelectMany(p => p).Select(s => (short)Math.Clamp((s * gain) + (random.NextDouble() * 600) - 300, short.MinValue, short.MaxValue)).ToArray();
    }

    private static readonly short[] Theme = Sound(1000, 30);

    [Fact]
    public void FindsTheSharedIntroAfterColdOpensOfAnyLength()
    {
        var opens = new[] { 0.0, 42.0, 17.5, 63.0 };
        var episodes = opens.Select((open, i) => Episode(i, 0.8 + (i * 0.1), Sound(i + 1, open), Theme, Sound(i + 50, 120))).ToList();
        var found = IntroFinder.Find(episodes.Select(e => AudioPrint.Of(e)).ToList());
        for (var i = 0; i < opens.Length; i++)
        {
            var intro = found[i];
            Assert.NotNull(intro);
            Assert.InRange(intro!.StartMs, (long)(opens[i] * 1000) - 600, (long)(opens[i] * 1000) + 600);
            Assert.InRange(intro.EndMs - intro.StartMs, 29_000, 31_500);
        }
    }

    [Fact]
    public void AnEpisodeWithoutTheIntroGetsNone()
    {
        var episodes = new[]
        {
            Episode(1, 1, Sound(1, 20), Theme, Sound(2, 90)),
            Episode(2, 1, Sound(3, 90), Sound(4, 60)),
            Episode(3, 1, Sound(5, 35), Theme, Sound(6, 90)),
        };
        var found = IntroFinder.Find(episodes.Select(e => AudioPrint.Of(e)).ToList());
        Assert.NotNull(found[0]);
        Assert.Null(found[1]);
        // Its neighbour has nothing, so it looks one further along.
        Assert.NotNull(found[2]);
    }

    [Fact]
    public void ShortStingsAreNotIntros()
    {
        var sting = Sound(77, 6);
        var episodes = new[] { Episode(1, 1, Sound(1, 10), sting, Sound(2, 90)), Episode(2, 1, Sound(3, 25), sting, Sound(4, 90)) };
        var found = IntroFinder.Find(episodes.Select(e => AudioPrint.Of(e)).ToList());
        Assert.All(found, Assert.Null);
    }

    private static readonly short[] Logo = Sound(900, 4);

    private static readonly double[] Opens = { 20, 47, 33, 71, 15 };

    private static short[] Silence(double seconds) => new short[(int)(seconds * Rate)];

    /// <summary>As <see cref="Episode"/>, silence left silent as an encoder leaves it.</summary>
    private static uint[] Quiet(int seed, params short[][] parts)
    {
        var random = new Random(seed);
        return AudioPrint.Of(parts.SelectMany(p => p).Select(s => s == 0 ? (short)0 : (short)Math.Clamp(s + (random.NextDouble() * 600) - 300, short.MinValue, short.MaxValue)).ToArray());
    }

    private static List<uint[]> Logos() => LogoFinder.Shared(Quiet(1, Logo, Sound(2, 16)), Quiet(3, Logo, Silence(1), Sound(4, 15)));

    private static IReadOnlyList<Intro?> Season(Func<int, short[][]> episode, IReadOnlyList<uint[]>? logos = null) =>
        IntroFinder.Find(Enumerable.Range(0, Opens.Length).Select(i => Quiet(i, episode(i).Append(Sound(50 + i, 20)).ToArray())).ToList(), logos);

    [Fact]
    public void ASoundDifferentShowsShareIsALogo()
    {
        Assert.InRange(Assert.Single(Logos()).Length * AudioPrint.FrameMs, 3_000, 4_500);
        // Nothing alike; silence alike; and more than a logo's length, or running on past what was compared: a theme they share.
        Assert.Empty(LogoFinder.Shared(Quiet(1, Sound(2, 20)), Quiet(3, Sound(4, 20))));
        Assert.Empty(LogoFinder.Shared(Quiet(1, Silence(8), Sound(2, 12)), Quiet(3, Silence(8), Sound(4, 12))));
        Assert.Empty(LogoFinder.Shared(Quiet(1, Theme)[..312], Quiet(3, Theme)[..312]));
        Assert.Empty(LogoFinder.Shared(Quiet(1, Sound(2, 10), Theme)[..312], Quiet(3, Theme)[..312]));
        Assert.True(LogoFinder.SameFamily("The List", "The List: Dark Days"));
        Assert.True(LogoFinder.SameFamily("Dragon", "dragon Z"));
        Assert.False(LogoFinder.SameFamily("Dragon", "Dragonfly"));
        Assert.False(LogoFinder.SameFamily("One Show", "Another"));
    }

    [Fact]
    public void ALogoBeforeTheIntroIsSkippedWithItAndItsLengthKnown()
    {
        foreach (var gap in new[] { 0.0, 5.0 })
        {
            Assert.All(Season(_ => new[] { Logo, Silence(gap), Theme }, Logos()), i =>
            {
                Assert.InRange(i!.StartMs, 0, 300);
                Assert.InRange(i.LogoMs, 3_300, 4_600 + (gap * 1000));
                Assert.InRange(i.EndMs, 33_000 + (gap * 1000), 34_600 + (gap * 1000));
            });
        }

        // Its own scene between them: the intro alone.
        var found = Season(i => new[] { Logo, Sound(10 + i, Opens[i]), Theme }, Logos());
        for (var i = 0; i < found.Count; i++)
        {
            Assert.InRange(found[i]!.StartMs, ((4 + Opens[i]) * 1000) - 600, ((4 + Opens[i]) * 1000) + 600);
            Assert.Equal(0, found[i]!.LogoMs);
        }
    }

    [Fact]
    public void ALogoAndSilenceAreNoIntro() =>
        Assert.All(Season(i => new[] { Logo, Silence(12), Sound(10 + i, Opens[i]) }), Assert.Null);

    [Fact]
    public void AShortIntroMostOfTheSeasonSharesCounts()
    {
        var title = Sound(1001, 11);
        var found = Season(i => new[] { Sound(10 + i, Opens[i]), title });
        for (var i = 0; i < found.Count; i++)
        {
            Assert.InRange(found[i]!.StartMs, (Opens[i] * 1000) - 600, (Opens[i] * 1000) + 600);
            Assert.InRange(found[i]!.EndMs - found[i]!.StartMs, 10_000, 12_000);
        }

        // Shared by two of five, or heard as each episode starts (a logo's place).
        Assert.All(Season(i => new[] { Sound(10 + i, Opens[i]), i < 2 ? title : Sound(2000 + i, 11) }), Assert.Null);
        Assert.All(Season(i => new[] { title, Sound(10 + i, Opens[i]) }), Assert.Null);
    }

    [Fact]
    public void FootageTooLongForAnIntroDoesNotHideOne()
    {
        var footage = Sound(77, 160);
        Assert.All(Season(i => new[] { footage, Sound(10 + i, Opens[i]), Theme }), i => Assert.InRange(i!.EndMs - i.StartMs, 29_000, 31_500));
    }

    [Fact]
    public void ARecapStopsWhereAnIntroFoundLaterStarts()
    {
        Assert.Equal(new Intro(0, 40_000), RecapFinder.Beside(new Intro(0, 50_000), new Intro(40_000, 51_000)));
        Assert.Null(RecapFinder.Beside(new Intro(0, 20_000), new Intro(10_000, 21_000)));
        Assert.Equal(new Intro(0, 20_000), RecapFinder.Beside(new Intro(0, 20_000), new Intro(30_000, 41_000)));
    }

    [Fact]
    public void PreviouslyOnIsClipsFromEarlierEpisodes()
    {
        // Two earlier episodes, each the theme then its own story.
        var story1 = Sound(201, 240);
        var story2 = Sound(202, 240);
        var earlier = new[]
        {
            new RecapFinder.Earlier(AudioPrint.Of(Episode(1, 1, Theme, story1)), new Intro(0, 30_000)),
            new RecapFinder.Earlier(AudioPrint.Of(Episode(2, 1, Theme, story2)), new Intro(0, 30_000)),
        };
        short[] Clip(short[] from, double atSeconds, double seconds) => from.Skip((int)(atSeconds * Rate)).Take((int)(seconds * Rate)).ToArray();

        // "Previously on…" (a voice), then clips from both, the theme, the new story.
        var recap = new[] { Sound(300, 2.5), Clip(story1, 100, 6), Sound(301, 1.5), Clip(story2, 40, 8), Clip(story2, 180, 7), Sound(302, 1) };
        var parts = recap.Concat(new[] { Theme, Sound(303, 120) }).ToArray();
        var opening = AudioPrint.Of(Episode(3, 0.9, parts));
        var recapMs = (long)(recap.Sum(p => p.Length) * 1000.0 / Rate);
        var found = RecapFinder.Find(opening, new Intro(recapMs, recapMs + 30_000), earlier);
        Assert.NotNull(found);
        Assert.Equal(0, found!.StartMs);
        Assert.InRange(found.EndMs, recapMs - 2_500, recapMs);

        // The theme alone (heard in every earlier episode) is no recap; nor is a new cold open.
        Assert.Null(RecapFinder.Find(AudioPrint.Of(Episode(4, 1, Theme, Sound(304, 120))), null, earlier));
        Assert.Null(RecapFinder.Find(AudioPrint.Of(Episode(5, 1, Sound(305, 40), Theme, Sound(306, 60))), new Intro(40_000, 70_000), earlier));

        // An intro that starts with the episode leaves no room for a recap before it, whatever is heard after.
        var late = AudioPrint.Of(Episode(6, 1, new[] { Sound(307, 9) }.Concat(recap).Append(Sound(308, 120)).ToArray()));
        Assert.NotNull(RecapFinder.Find(late, null, earlier));
        Assert.Null(RecapFinder.Find(late, new Intro(0, 9_000), earlier));
        Assert.Null(RecapFinder.Find(late, new Intro(6_000, 15_000), earlier));
    }

    [Fact]
    public void ARecapKeptEndingBeforeItStartsIsComparedAgainAndDropped()
    {
        var intro = new Intro(0, 9_000);
        var backwards = new Intro(8_800, 0);
        Assert.Null(RecapFinder.Beside(backwards, intro));
        Assert.Null(RecapFinder.Beside(backwards, null));
        Assert.Null(RecapFinder.Beside(new Intro(0, 6_000), new Intro(6_000, 15_000)));

        var store = new IntroStore(null);
        var id = Guid.NewGuid();
        store.Put(id, new IntroResult("v", intro, DateTimeOffset.UtcNow, backwards, Rules: IntroFinder.Rules));
        Assert.True(store.Outdated(id));
        store.Put(id, new IntroResult("v", intro, DateTimeOffset.UtcNow, Rules: IntroFinder.Rules));
        Assert.False(store.Outdated(id));
        store.Put(id, new IntroResult("v", new Intro(20_000, 50_000), DateTimeOffset.UtcNow, new Intro(0, 20_000), Rules: IntroFinder.Rules));
        Assert.False(store.Outdated(id));
    }

    [Fact]
    public void HowMuchOfEachEpisodeIsRead()
    {
        Assert.Equal(3 * 60_000, IntroFinder.SearchMs(8 * 60_000));
        Assert.Equal(396_000, IntroFinder.SearchMs(22 * 60_000));
        Assert.Equal(10 * 60_000, IntroFinder.SearchMs(60 * 60_000));
        Assert.Equal(60_000, IntroFinder.SearchMs(60_000));
    }

    [Fact]
    public void StoreKeepsResultsAndPrintsByVersion()
    {
        var folder = Path.Combine(Path.GetTempPath(), "raven-intros-" + Guid.NewGuid().ToString("N"));
        try
        {
            var id = Guid.NewGuid();
            Directory.CreateDirectory(folder);
            using var db = new Raven.Companion.Storage.CompanionDb(Path.Combine(folder, "companion.db"));
            var store = new IntroStore(db);
            Assert.True(store.Needs(id, "v1"));
            store.Put(id, new IntroResult("v1", new Intro(1_000, 31_000), DateTimeOffset.UtcNow));
            store.SavePrint(id, "v1", new uint[] { 1, 2, 3 });
            var again = new IntroStore(db);
            Assert.False(again.Needs(id, "v1"));
            Assert.Equal(new Intro(1_000, 31_000), again.Get(id)!.Intro);
            Assert.Equal(new uint[] { 1, 2, 3 }, again.Print(id, "v1"));
            Assert.Null(again.Print(id, "v2"));
            again.KeepOnly(new HashSet<Guid>());
            Assert.Null(new IntroStore(db).Get(id));
            Assert.Null(again.Print(id, "v1"));
        }
        finally
        {
            if (Directory.Exists(folder))
            {
                Directory.Delete(folder, true);
            }
        }
    }
}
