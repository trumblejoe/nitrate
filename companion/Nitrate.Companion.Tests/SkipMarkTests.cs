using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Credits;
using Nitrate.Companion.Intros;
using Nitrate.Companion.Scanning;
using Nitrate.Companion.Skips;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Why a read failed, in plain words, and each title's skip marks for the admins' overview.</summary>
public class SkipMarkTests
{
    [Fact]
    public void AShowsFindsAreAcknowledgedWithoutCounting()
    {
        var show = Guid.NewGuid();
        var at = DateTimeOffset.FromUnixTimeMilliseconds(1_000);
        var intros = new IntroResult?[]
        {
            null,
            new("v", null, at),
            new("v", new Intro(60_000, 150_000), at, Recap: new Intro(0, 40_000), RecapRejected: true),
        };
        var credits = new CreditResult?[] { new("v", Array.Empty<CreditSkip>(), at, OutroStartMs: 2_400_000), null };

        var finds = Nitrate.Companion.Api.SkipFinds.Of(show, intros, credits);

        Assert.Equal(new Nitrate.Companion.Api.SkipFinds(show, Intro: true, Recap: false, Credits: true, Scenes: false), finds);
        Assert.True(finds.Any);

        // A film whose only find was reported wrong has nothing found.
        var wrong = new CreditResult?[] { new("v", Array.Empty<CreditSkip>(), at, OutroStartMs: 5_000_000, OutroRejected: true) };
        Assert.False(Nitrate.Companion.Api.SkipFinds.Of(show, Array.Empty<IntroResult?>(), wrong).Any);
    }

    [Fact]
    public void FfmpegsRealReasonIsGivenNotItsLastLine()
    {
        // ffmpeg 7+ on a file with no sound: the last line alone said nothing about the file.
        var noSound = new[]
        {
            "[out#0/s16le @ 0x55d0c0a8f2c0] Output file does not contain any stream",
            "Error opening output file -.",
            "Error opening output files: Invalid argument",
        };
        Assert.Equal("no audio track ffmpeg can read (ffmpeg: Output file does not contain any stream)", FfmpegErrors.Reason(noSound, 234, "audio"));
        Assert.Equal(("read_no_track_audio", 0), (FfmpegErrors.Said(noSound, 234, "audio").Code, FfmpegErrors.Said(noSound, 234, "audio").Args.Count));

        var gone = new[] { "[in#0 @ 0x5600] Error opening input: No such file or directory", "Error opening input file /tv/X/x.mkv.", "Error opening input files: No such file or directory" };
        Assert.Equal("the file is not on disk (ffmpeg: Error opening input: No such file or directory)", FfmpegErrors.Reason(gone, 254, "sound"));

        Assert.Equal("the file is damaged or incomplete (ffmpeg: /m/x.mkv: Invalid data found when processing input)", FfmpegErrors.Reason(new[] { "/m/x.mkv: Invalid data found when processing input" }, 1, "picture"));
        Assert.Equal("ffmpeg: something odd happened", FfmpegErrors.Reason(new[] { "something odd happened" }, 1, "sound"));
        Assert.Equal("ffmpeg stopped (exit code 137)", FfmpegErrors.Reason(Array.Empty<string>(), 137, "sound"));
    }

    [Fact]
    public void AMissingFileIsNotAFailedRead()
    {
        var time = new FakeTimeProvider(DateTimeOffset.FromUnixTimeMilliseconds(1_000));
        var failures = new ReadFailures(null, "intros", time);
        var item = Guid.NewGuid();
        failures.Missing(item, "v1");
        // Looked for again at once (it costs nothing), and says why meanwhile.
        Assert.True(failures.MayRead(item, "v1"));
        Assert.Equal("the file is not on disk", failures.Get(item)!.Why);
        Assert.Equal("read_not_on_disk", failures.Get(item)!.Said!.Code);
        // A real failure keeps its reason and waits.
        failures.Failed(item, "v1", why: Said.It("read_no_audio_track", "no sound track"));
        Assert.False(failures.MayRead(item, "v1"));
        Assert.Equal(1, failures.Get(item)!.Count);
        Assert.Equal("no sound track", failures.Get(item)!.Why);
        failures.Forget(item);
        Assert.Null(failures.Get(item));
    }

    [Fact]
    public void AnIntrosStateSaysWhyThereIsNone()
    {
        var hour = 60 * 60_000L;
        Assert.Equal(new SkipMark(SkipMark.Found, 90_000, 180_000), SkipMarks.Intro(new IntroResult("v1", new Intro(90_000, 180_000), DateTimeOffset.UnixEpoch), "v1", null, 10, hour));
        var none = SkipMarks.Intro(new IntroResult("v1", null, DateTimeOffset.UnixEpoch), "v1", null, 10, hour);
        Assert.Equal(SkipMark.None, none.State);
        Assert.Contains("first 10 min", none.Why!.English);
        Assert.Equal(("skip_no_shared_audio", "10"), (none.Why.Code, none.Why.Args[0]));
        Assert.Equal(SkipMark.Rejected, SkipMarks.Intro(new IntroResult("v1", new Intro(1, 20_000), DateTimeOffset.UnixEpoch, IntroRejected: true), "v1", null, 10, hour).State);
        // A changed file is read again: not yet, unless it failed or is gone.
        Assert.Equal(SkipMark.NotYet, SkipMarks.Intro(new IntroResult("v0", null, DateTimeOffset.UnixEpoch), "v1", null, 10, hour).State);
        var unreadable = SkipMarks.Intro(null, "v1", new ReadFailure("v1", 1, DateTimeOffset.UnixEpoch, "no sound track", Said: Said.It("read_no_audio_track", "no sound track")), 10, hour);
        Assert.Equal((SkipMark.Unreadable, "no sound track"), (unreadable.State, unreadable.Why!.English));
        // A failure kept before it had a Said still says it could not be read.
        Assert.Equal("read_failed_unsaid", SkipMarks.Intro(null, "v1", new ReadFailure("v1", 1, DateTimeOffset.UnixEpoch, "old"), 10, hour).Why!.Code);
        Assert.Equal(SkipMark.Missing, SkipMarks.Intro(null, "v1", new ReadFailure("v1", 0, DateTimeOffset.UnixEpoch, "x", Missing: true), 10, hour).State);
        // One episode alone in its season has nothing to be compared with.
        Assert.Equal(SkipMark.Alone, SkipMarks.Intro(null, "v1", null, 1, hour).State);
    }

    [Fact]
    public void CreditsStatesForFilmsAndEpisodes()
    {
        var hour = 60 * 60_000L;
        Assert.Equal(SkipMark.Short, SkipMarks.Credits(null, "v1", null, 5 * 60_000, episode: true).State);
        Assert.Equal(new SkipMark(SkipMark.Found, 3_400_000, hour), SkipMarks.Credits(new CreditResult("v1", Array.Empty<CreditSkip>(), DateTimeOffset.UnixEpoch, 3_400_000, hour, 3), "v1", null, hour, true));
        Assert.Equal(SkipMark.None, SkipMarks.Credits(new CreditResult("v1", Array.Empty<CreditSkip>(), DateTimeOffset.UnixEpoch, Format: 3), "v1", null, hour, true).State);
        var waiting = SkipMarks.Credits(null, "v1", null, hour, episode: true);
        Assert.Equal(SkipMark.NotYet, waiting.State);
        Assert.Contains("newest first", waiting.Why!.English);
        var counts = SkipCounts.Of(new[] { waiting, waiting, new SkipMark(SkipMark.Found), new SkipMark(SkipMark.Missing) });
        Assert.Equal(new SkipCounts(Found: 1, NotYet: 2, Missing: 1), counts);
    }

    [Fact]
    public void EpisodesCreditsAreReadAfterFilmsNewestFirst()
    {
        var film = new Movie { Id = Guid.NewGuid(), Name = "A Film" };
        var tagged = new Episode { Id = Guid.NewGuid(), Name = "Tagged", Tags = new[] { "after credits stinger" }, DateCreated = DateTime.UnixEpoch };
        var old = new Episode { Id = Guid.NewGuid(), Name = "Old", DateCreated = new DateTime(2020, 1, 1, 0, 0, 0, DateTimeKind.Utc) };
        var fresh = new Episode { Id = Guid.NewGuid(), Name = "New", DateCreated = new DateTime(2026, 11, 30, 0, 0, 0, DateTimeKind.Utc) };
        var order = CreditScanJob.InReadingOrder(new MediaBrowser.Controller.Entities.BaseItem[] { old, fresh, film, tagged });
        Assert.Equal(new[] { "A Film", "Tagged", "New", "Old" }, order.Select(i => i.Name));
    }

    [Fact]
    public void MissingFilesAreNamedOncePerShow()
    {
        var missing = Enumerable.Range(0, 3).Select(_ => new Episode { SeriesName = "Warrior Show" })
            .Append(new Episode { SeriesName = "Noir Show" })
            .ToList();
        Assert.Equal("Warrior Show 3, Noir Show 1", IntroScanJob.MissingSummary(missing));
        Assert.Equal("Warrior Show S02E05 \"The Debt\"", IntroScanJob.Label(new Episode { SeriesName = "Warrior Show", ParentIndexNumber = 2, IndexNumber = 5, Name = "The Debt" }));
    }

    [Fact]
    public void TheClosestSharedSoundIsFoundEvenWhenTooShortForAnIntro()
    {
        var random = new Random(7);
        uint[] Noise(int n) => Enumerable.Range(0, n).Select(_ => (uint)random.Next()).ToArray();
        // 8 s shared (125 frames of 64 ms), too short for an intro.
        var shared = Noise(125);
        var a = Noise(300).Concat(shared).Concat(Noise(300)).ToArray();
        var b = Noise(500).Concat(shared).Concat(Noise(100)).ToArray();
        var found = IntroFinder.Closest(a, new[] { b });
        Assert.NotNull(found);
        Assert.InRange(found!.Value.StartMs, 18_500, 19_800);
        Assert.InRange(found.Value.LengthMs, 7_000, 8_500);
        Assert.Null(IntroFinder.Find(new[] { a, b })[0]);
        Assert.Null(IntroFinder.Closest(a, new[] { Noise(700) }));
    }
}
