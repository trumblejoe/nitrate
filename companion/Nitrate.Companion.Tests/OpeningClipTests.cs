using Nitrate.Companion.Openings;
using Nitrate.Companion.Overnight;
using Xunit;

namespace Nitrate.Companion.Tests;

public class OpeningClipTests
{
    [Fact]
    public void WorkRunsOnlyInTheAdminsHoursAcrossMidnightToo()
    {
        Assert.True(new OvernightSettings(2, 6).Allows(2));
        Assert.True(new OvernightSettings(2, 6).Allows(5));
        Assert.False(new OvernightSettings(2, 6).Allows(6));
        Assert.False(new OvernightSettings(2, 6).Allows(14));
        Assert.True(new OvernightSettings(22, 3).Allows(23));
        Assert.True(new OvernightSettings(22, 3).Allows(1));
        Assert.False(new OvernightSettings(22, 3).Allows(12));
        // The same hour twice: any time.
        Assert.True(new OvernightSettings(4, 4).Allows(12));
    }

    private sealed class Job(bool hasWork) : IOvernightJob
    {
        public int Steps { get; private set; }

        public Task<bool> StepAsync(OvernightNight night, CancellationToken cancellationToken)
        {
            Steps++;
            return Task.FromResult(hasWork);
        }
    }

    [Fact]
    public void OneRunnerDoesOnePieceAtATimeTheFirstJobWithWorkFirstAndOnlyInItsHours()
    {
        var idle = new Job(false);
        var busy = new Job(true);
        var last = new Job(true);
        var work = new OvernightWork(null, null, null, new IOvernightJob[] { idle, busy, last }, null);
        Assert.Equal(new OvernightSettings(), work.Settings);
        Assert.True(work.StepAsync(new DateTime(2026, 12, 17, 3, 0, 0), CancellationToken.None).Result);
        Assert.Equal((1, 1, 0), (idle.Steps, busy.Steps, last.Steps));
        Assert.False(work.StepAsync(new DateTime(2026, 12, 17, 14, 0, 0), CancellationToken.None).Result);
        Assert.Equal((1, 1, 0), (idle.Steps, busy.Steps, last.Steps));

        work.Save(new OvernightSettings(25, -1));
        Assert.Equal(new OvernightSettings(1, 23), work.Settings);
    }

    [Fact]
    public void TheFirstSeasonsFirstEpisodesAreTriedInOrderSpecialsOnlyWhenThereIsNothingElse()
    {
        var episodes = new[] { (S: 2, E: 1), (S: 1, E: 3), (S: 0, E: 1), (S: 1, E: 1), (S: 1, E: 4), (S: 1, E: 2) };
        var tried = OpeningRules.EpisodesToTry(episodes, e => e.S, e => e.E);
        Assert.Equal(new[] { (1, 1), (1, 2), (1, 3) }, tried.Select(e => (e.S, e.E)));

        var specialsOnly = OpeningRules.EpisodesToTry(new[] { (S: 0, E: 2), (S: 0, E: 1) }, e => e.S, e => e.E);
        Assert.Equal(new[] { (0, 1), (0, 2) }, specialsOnly.Select(e => (e.S, e.E)));
        Assert.Empty(OpeningRules.EpisodesToTry(Array.Empty<(int S, int E)>(), e => e.S, e => e.E));
    }

    [Fact]
    public void AnOpeningIsAnIntroOfAnOpeningsLength()
    {
        Assert.Null(OpeningRules.Opening(new[] { (0L, 8_000L) }));
        Assert.Null(OpeningRules.Opening(new[] { (0L, 300_000L) }));
        Assert.Equal((60_000L, 150_000L), OpeningRules.Opening(new[] { (0L, 5_000L), (60_000L, 150_000L) }));
    }

    [Fact]
    public void AClipIsSilent720pH264OfAtMostAMinuteToneMappedFromHdrAndHalfTheRateAbove30()
    {
        var source = new OpeningSource(Guid.NewGuid(), "/media/show/s01e01.mkv", 90_000, 200_000, "v1");
        var sdr = OpeningRules.Arguments(source, new SourcePicture(2160, 23.976, "bt709", null), "/out/x.part");
        Assert.Contains("-an", sdr);
        Assert.Equal("90", sdr[sdr.ToList().IndexOf("-ss") + 1]);
        Assert.Equal("60", sdr[sdr.ToList().IndexOf("-t") + 1]);
        Assert.Equal("libx264", sdr[sdr.ToList().IndexOf("-c:v") + 1]);
        var filter = sdr[sdr.ToList().IndexOf("-vf") + 1];
        Assert.Contains("min(720,ih)", filter);
        Assert.DoesNotContain("tonemap", filter);
        Assert.DoesNotContain("fps=", filter);
        Assert.Equal("/out/x.part", sdr[^1]);

        var hdr = OpeningRules.Arguments(source with { EndMs = 130_000 }, new SourcePicture(2160, 59.94, "smpte2084", 8), "/out/y.part");
        var hdrFilter = hdr[hdr.ToList().IndexOf("-vf") + 1];
        Assert.Contains("tonemap", hdrFilter);
        Assert.Contains("fps=29.97", hdrFilter);
        Assert.Equal("40", hdr[hdr.ToList().IndexOf("-t") + 1]);
        Assert.Contains("bt709", hdr);

        Assert.NotNull(OpeningRules.Unusable(new SourcePicture(2160, 24, "smpte2084", 5)));
        Assert.Null(OpeningRules.Unusable(new SourcePicture(2160, 24, "smpte2084", 8)));
    }

    [Fact]
    public void TheStoreKeepsOneClipPerShowAndRemovesTheFilesItReplaces()
    {
        var folder = Path.Combine(Path.GetTempPath(), "nitrate-openings-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(folder);
        try
        {
            File.WriteAllText(Path.Combine(folder, "stray.mp4"), "x");
            var store = new OpeningStore(null, folder);
            Assert.False(File.Exists(Path.Combine(folder, "stray.mp4")));

            var show = Guid.NewGuid();
            var first = Guid.NewGuid().ToString("N");
            File.WriteAllText(store.PathOf(first), "clip");
            store.Asked(show, DateTimeOffset.UtcNow);
            Assert.Equal(OpeningStatus.Waiting, store.Get(show)!.Status);
            store.Put(show, new OpeningClip(OpeningStatus.Ready, first, 4, Guid.NewGuid(), "v1", DateTimeOffset.UtcNow));
            Assert.Equal(store.PathOf(first), store.FileOf(first));
            Assert.NotNull(store.Get(show)!.Asked);
            Assert.Equal(4, store.Bytes);

            var second = Guid.NewGuid().ToString("N");
            File.WriteAllText(store.PathOf(second), "clip2");
            store.Put(show, new OpeningClip(OpeningStatus.Ready, second, 5, Guid.NewGuid(), "v2", DateTimeOffset.UtcNow));
            Assert.False(File.Exists(store.PathOf(first)));
            Assert.Null(store.FileOf(first));
            Assert.Null(store.FileOf("../../etc/passwd"));

            store.Drop(show);
            Assert.Equal(OpeningStatus.Waiting, store.Get(show)!.Status);
            Assert.False(File.Exists(store.PathOf(second)));

            store.KeepOnly(new HashSet<Guid>());
            Assert.Null(store.Get(show));
        }
        finally
        {
            Directory.Delete(folder, true);
        }
    }

    [Fact]
    public void SettingsAreBroughtIntoRangeAndShowOnTheDashboardPage()
    {
        var store = new OpeningStore(null, Path.Combine(Path.GetTempPath(), "nitrate-openings-" + Guid.NewGuid().ToString("N")));
        Assert.Equal(new OpeningSettings(), store.Settings);
        store.Save(new OpeningSettings(false, -5));
        Assert.Equal(new OpeningSettings(false, 0), store.Settings);

        var page = Nitrate.Companion.Api.SettingsController.Page(new Nitrate.Companion.Insights.ChatKeepingSettings(), [], openings: store.Settings, hours: new OvernightSettings(1, 5));
        var section = page.Sections.Single(s => s.Title == "Overnight work");
        Assert.Equal(
            new[] { "Overnight.StartHour", "Overnight.EndHour", "Openings.On", "Openings.MaxMegabytes" },
            section.Fields.Select(f => f.Key));
        Assert.Equal(1, section.Fields[0].Value.GetInt32());
        Assert.False(section.Fields[2].Value.GetBoolean());
    }
}
