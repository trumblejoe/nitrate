using System.Diagnostics;
using Nitrate.Companion.Lines;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Stills;
using Nitrate.Companion.Storage;
using Xunit;

namespace Nitrate.Companion.Tests;

public class StillTests
{
    [Fact]
    public void AStillIsOneKeyframeNeverEnlarged()
    {
        var args = StillReader.Arguments("/films/a film.mkv", 61_500, 1280, toneMap: false).ToList();
        Assert.Equal("61.5", args[args.IndexOf("-ss") + 1]);
        Assert.True(args.IndexOf("-ss") < args.IndexOf("-i"));
        Assert.Equal("nokey", args[args.IndexOf("-skip_frame") + 1]);
        Assert.Contains("min(1280,", args[args.IndexOf("-vf") + 1]);
        Assert.DoesNotContain("tonemapx", args[args.IndexOf("-vf") + 1]);
        Assert.Contains("tonemapx", StillReader.Arguments("a", 0, 1280, toneMap: true).Single(a => a.StartsWith("scale", StringComparison.Ordinal)));
    }

    [Fact]
    public async Task AStillComesOutOfARealVideo()
    {
        var ffmpeg = new[] { "/usr/bin/ffmpeg", "/usr/lib/jellyfin-ffmpeg/ffmpeg" }.FirstOrDefault(File.Exists);
        if (ffmpeg == null)
        {
            return;
        }

        var video = Path.Combine(Path.GetTempPath(), $"still-{Guid.NewGuid():N}.mkv");
        try
        {
            var info = new ProcessStartInfo(ffmpeg) { RedirectStandardError = true, UseShellExecute = false };
            foreach (var a in new[] { "-v", "error", "-f", "lavfi", "-i", "testsrc=size=640x360:rate=10:duration=4", "-c:v", "mpeg4", "-g", "10", video })
            {
                info.ArgumentList.Add(a);
            }

            using (var made = Process.Start(info)!)
            {
                await made.WaitForExitAsync();
                Assert.Equal(0, made.ExitCode);
            }

            var picture = await StillReader.ReadAsync(ffmpeg, video, 2_300, 320, false, CancellationToken.None);
            Assert.NotNull(picture);
            // A JPEG, 320 wide.
            Assert.Equal(new byte[] { 0xFF, 0xD8 }, picture!.Take(2));
            var frame = Enumerable.Range(0, picture.Length - 9).First(i => picture[i] == 0xFF && picture[i + 1] == 0xC0);
            Assert.Equal(320, (picture[frame + 7] << 8) + picture[frame + 8]);
            // Kept ones: both sizes from one read of the video each.
            var kept = await StillKeeper.ReadAllAsync(ffmpeg, video, new long[] { 500, 2_300 }, false, CancellationToken.None);
            Assert.Equal(new long[] { 500, 2_300 }, kept.Select(k => k.AtMs));
            Assert.All(kept, k => Assert.True(k.Small.Length > 100 && k.Small.Length < k.Large.Length));
            Assert.Empty(await StillKeeper.ReadAllAsync(ffmpeg, video + ".gone", new long[] { 1, 2, 3, 4 }, false, CancellationToken.None));
            Assert.Null(await StillReader.ReadAsync(ffmpeg, video + ".gone", 0, 320, false, CancellationToken.None));
        }
        finally
        {
            File.Delete(video);
        }
    }

    [Fact]
    public void ATitlesLinesComeInTheLanguageAskedForWithoutSongs()
    {
        using var index = new LineIndex(":memory:");
        var id = Guid.NewGuid();
        index.Replace(id, "v1", new List<(string?, IReadOnlyList<LineCue>)>
        {
            ("eng", new List<LineCue> { new(1_000, 2_000, "Hello there."), new(3_000, 4_000, "La la la", CueMarks.Sung), new(5_000, 6_000, "Goodbye."), new(7_000, 8_000, "Wait!") }),
            ("ger", new List<LineCue> { new(1_000, 2_000, "Hallo."), new(5_000, 6_000, "Tschüss.") }),
            ("jpn", new List<LineCue> { new(9_000, 9_500, "Sign") }),
        });
        Assert.Equal(new[] { "Hello there.", "Goodbye.", "Wait!" }, index.Said(id, "eng").Select(c => c.Text));
        Assert.Equal(new[] { "Hallo.", "Tschüss." }, index.Said(id, "ger").Select(c => c.Text));
        // Too few to be the dialogue, or not there: the fullest language.
        Assert.Equal(3, index.Said(id, "jpn").Count);
        Assert.Equal(3, index.Said(id, null).Count);
        Assert.Empty(index.Said(Guid.NewGuid(), "eng"));
    }

    [Fact]
    public void KeptMomentsStopBeforeTheCreditsAndWhereItWasLeft()
    {
        const long minute = 60_000;
        var marks = new[] { new StillSegment("Intro", 0, 2 * minute), new StillSegment("Outro", 42 * minute, 45 * minute) };
        Assert.Equal(42 * minute, StillMoments.End(45 * minute, null, marks));
        Assert.Equal(44 * minute, StillMoments.End(45 * minute, null, Array.Empty<StillSegment>()));
        Assert.Equal(10 * minute, StillMoments.End(45 * minute, 10 * minute, marks));

        var cues = new List<LineCue> { new(5 * minute, 5 * minute, "[door slams]"), new((5 * minute) + 9_000, 6 * minute, "We should never have come back here."), new(41 * minute, 42 * minute, "Goodbye, then."), new(43 * minute, 44 * minute, "Past the end of it.") };
        var picked = StillMoments.Pick(42 * minute, marks, cues);
        Assert.Contains((5 * minute) + 9_000, picked);
        Assert.Equal(41 * minute, picked[^1]);
        Assert.All(picked, p => Assert.InRange(p, 2 * minute, 42 * minute));
        // The opening's one stretch has none.
        Assert.Equal(StillMoments.Count - 1, picked.Count);
        Assert.Null(StillMoments.Line("- Hello there. - Hello to you."));
        Assert.Null(StillMoments.Line("CENTRAL STATION"));
        Assert.Equal("Where are we?", StillMoments.Line("ANNA: Where are we?"));
    }

    [Fact]
    public void AnEveningOfEpisodesWaitsForTheLastOne()
    {
        var time = new FakeTimeProvider(DateTimeOffset.UnixEpoch);
        var queue = new StillQueue(time, TimeSpan.FromMinutes(1));
        var (user, show, first, second) = (Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid());
        queue.Add(user, show, first, null);
        Assert.Empty(queue.Due((_, _) => false));
        time.Advance(TimeSpan.FromMinutes(2));
        Assert.Empty(queue.Due((u, o) => u == user && o == show));
        queue.Add(user, show, second, 400_000);
        time.Advance(TimeSpan.FromMinutes(1));
        Assert.Equal((second, 400_000L), Assert.Single(queue.Due((_, _) => false)) is var d ? (d.Item, d.UntilMs!.Value) : default);
        Assert.Empty(queue.Due((_, _) => false));
    }

    [Fact]
    public void KeptPicturesFollowWhatEachPersonLastWatched()
    {
        var folder = Path.Combine(Path.GetTempPath(), $"stills-{Guid.NewGuid():N}");
        try
        {
            using var db = new CompanionDb(":memory:");
            var time = new FakeTimeProvider(DateTimeOffset.Parse("2026-01-01T00:00:00Z", System.Globalization.CultureInfo.InvariantCulture));
            var store = new StillStore(db, folder, time, maxBytes: 100);
            var (ann, bob, show, one, two, film) = (Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid());
            var pictures = new List<(long, byte[], byte[])> { (1_000, new byte[30], new byte[10]) };
            bool Kept(Guid item, Guid user) => store.Moments(item, "v", user).Count > 0;

            Assert.False(store.Watched(one, show, "v", 600_000, ann));
            store.Add(one, show, "v", 600_000, ann, pictures);
            // Only those it's kept for are told; both sizes are there, at that moment alone, of that file alone.
            Assert.True(Kept(one, ann) && !Kept(one, bob));
            Assert.Equal(30, store.Picture(one, "v", 1_000, 1280)!.Length);
            Assert.Equal(10, store.Picture(one, "v", 1_000, 320)!.Length);
            Assert.Null(store.Picture(one, "v", 2_000, 320));
            Assert.Null(store.Picture(one, "replaced", 1_000, 320));
            // Watched further: taken again. As far: shared.
            Assert.False(store.Watched(one, show, "v", 900_000, bob));
            Assert.True(store.Watched(one, show, "v", 600_000, bob));

            // Ann goes on; Bob is still at the first, until he goes on too.
            store.Add(two, show, "v", 600_000, ann, pictures);
            Assert.True(Kept(two, ann) && !Kept(one, ann) && Kept(one, bob));
            time.Advance(TimeSpan.FromDays(1));
            Assert.True(store.Watched(two, show, "v", 600_000, bob));
            Assert.Single(Directory.GetDirectories(folder));

            // Kept over a restart; beyond the space, the one watched longest ago goes.
            store = new StillStore(db, folder, time, maxBytes: 100);
            Assert.True(Kept(two, bob));
            time.Advance(TimeSpan.FromDays(1));
            store.Add(film, film, "v", 600_000, ann, pictures);
            Assert.True(Kept(two, bob) && Kept(film, ann));
            time.Advance(TimeSpan.FromDays(1));
            store.Add(one, Guid.NewGuid(), "v", 600_000, ann, pictures);
            Assert.True(!Kept(two, bob) && Kept(film, ann) && Kept(one, ann));

            // A title gone, then a year and a month.
            Assert.Equal(1, store.Tidy(id => id != one, _ => true));
            time.Advance(TimeSpan.FromDays(390));
            Assert.Equal(0, store.Tidy(_ => true, _ => true));
            time.Advance(TimeSpan.FromDays(10));
            Assert.Equal(1, store.Tidy(_ => true, _ => true));
            Assert.Empty(Directory.GetDirectories(folder));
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
