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
        var section = page.Sections.Single(s => s.Title == "Clips and cutouts");
        Assert.Equal(
            new[] { "Overnight.StartHour", "Overnight.EndHour", "Cutouts.On", "Openings.On", "Openings.MaxMegabytes", "Moments.On", "Moments.MaxMegabytes" },
            section.Fields.Select(f => f.Key));
        Assert.Equal(1, section.Fields[0].Value.GetInt32());
        Assert.False(section.Fields[3].Value.GetBoolean());
        Assert.Equal(1024, section.Fields[6].Value.GetInt32());
        Assert.True(section.Fields[2].Value.GetBoolean());
    }

    [Fact]
    public void MomentsKeepTheirOwnRecordsAndSettings()
    {
        var folder = Path.Combine(Path.GetTempPath(), "nitrate-moments-" + Guid.NewGuid().ToString("N"));
        var moments = new Nitrate.Companion.Moments.MomentStore(null, folder).Clips;
        Assert.Equal(new OpeningSettings(true, 1024), moments.Settings);
        Assert.Equal(Path.GetFullPath(folder), Path.GetFullPath(moments.Folder));
    }

    [Fact]
    public void RemoveTakesTheClipAndNothingIsMadeInItsPlace()
    {
        var folder = Path.Combine(Path.GetTempPath(), "nitrate-moments-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(folder);
        try
        {
            var store = new OpeningStore(null, folder, "moments");
            var title = Guid.NewGuid();
            var id = new string('a', 32);
            File.WriteAllBytes(store.PathOf(id), new byte[10]);
            store.Put(title, new OpeningClip(OpeningStatus.Ready, id, 10, Guid.NewGuid(), "v", DateTimeOffset.UtcNow, StartMs: 600_000));
            Assert.False(store.RemoveClip(title, new string('b', 32), DateTimeOffset.UtcNow));
            Assert.True(store.RemoveClip(title, id, DateTimeOffset.UtcNow));
            Assert.False(File.Exists(store.PathOf(id)));
            var after = store.Get(title)!;
            Assert.Equal(OpeningStatus.Removed, after.Status);
            Assert.Null(after.Id);
            Assert.Null(store.FileOf(id));
        }
        finally
        {
            Directory.Delete(folder, true);
        }
    }

    [Fact]
    public void AMomentComesFromEarlyOn()
    {
        const long Hour = 3_600_000;
        Assert.Equal((288_000L, 1_260_000L), Nitrate.Companion.Moments.MomentRules.Window(Hour, film: true));
        Assert.Equal((360_000L, 1_440_000L), Nitrate.Companion.Moments.MomentRules.Window(Hour, film: false));
        var times = Nitrate.Companion.Moments.MomentRules.Times(Hour, true);
        Assert.Equal(Nitrate.Companion.Moments.MomentRules.Candidates, times.Count);
        Assert.All(times, t => Assert.InRange(t, 288_000L, 1_260_000L));
        Assert.Equal((96_000L, 116_000L), Nitrate.Companion.Moments.MomentRules.ClipAround(100_000));
        // Too short for a moment.
        Assert.Empty(Nitrate.Companion.Moments.MomentRules.Times(60_000, true));
        // A film's extra moments: each from its own quarter of the window, none starting within a minute of another, each kept under its own stable key.
        var parts = Enumerable.Range(0, Nitrate.Companion.Moments.MomentRules.FilmExtras).Select(p => Nitrate.Companion.Moments.MomentRules.Times(Hour, true, p)).ToList();
        Assert.All(parts, p => Assert.Equal(Nitrate.Companion.Moments.MomentRules.Candidates, p.Count));
        Assert.All(parts[0], t => Assert.InRange(t, 288_000L, 531_000L));
        Assert.All(parts[3], t => Assert.InRange(t, 1_017_000L, 1_260_000L));
        Assert.True(Nitrate.Companion.Moments.MomentRules.TooClose(600_000, new[] { 640_000L }));
        Assert.False(Nitrate.Companion.Moments.MomentRules.TooClose(600_000, new[] { 700_000L }));
        var film = Guid.NewGuid();
        var keys = Enumerable.Range(0, Nitrate.Companion.Moments.MomentRules.FilmExtras).Select(p => Nitrate.Companion.Moments.MomentRules.ExtraKey(film, p)).ToList();
        Assert.Equal(keys.Count, keys.Distinct().Count());
        Assert.Equal(keys[2], Nitrate.Companion.Moments.MomentRules.ExtraKey(film, 2));
        Assert.DoesNotContain(film, keys);
        // A film is its own source; a show's are its first season's first episodes.
        Assert.Equal(new[] { "film" }, Nitrate.Companion.Moments.MomentRules.SourcesOf(true, "film", Array.Empty<string>(), _ => null, _ => null));
    }

    [Fact]
    public void LaterMomentsComeFromEpisodesSpreadThroughTheShowPastTheFirst()
    {
        // 26 episodes in two seasons; the first moment is made from S1E1 to S1E3.
        var episodes = Enumerable.Range(1, 13).Select(n => (Season: 1, Number: n))
            .Concat(Enumerable.Range(1, 13).Select(n => (Season: 2, Number: n)))
            .Append((Season: 0, Number: 1))
            .ToList();
        var first = episodes.Where(e => e.Season == 1 && e.Number <= 3).ToList();
        var later = Nitrate.Companion.Moments.MomentRules.LaterSources(episodes, first, e => e.Season, e => e.Number);
        // Every other one past the first three, specials left out.
        Assert.Equal(11, later.Count);
        Assert.Equal((1, 5), later[0]);
        Assert.Contains((1, 13), later);
        Assert.DoesNotContain(later, e => e.Season == 0 || first.Contains(e));

        // A long show: at most twelve, spread evenly.
        var long_ = Enumerable.Range(1, 200).Select(n => (Season: 1 + ((n - 1) / 20), Number: 1 + ((n - 1) % 20))).ToList();
        var spread = Nitrate.Companion.Moments.MomentRules.LaterSources(long_, long_.Take(3).ToList(), e => e.Season, e => e.Number);
        Assert.Equal(Nitrate.Companion.Moments.MomentRules.LaterPerShow, spread.Count);
        Assert.True(spread[^1].Season >= 9);
    }

    [Fact]
    public void OneRuleForWhatSomeoneHasReachedAndWhatPlays()
    {
        const long At = 620_000;
        Assert.True(Nitrate.Companion.Clips.TitleClipRules.Reached(true, 0, At));
        Assert.False(Nitrate.Companion.Clips.TitleClipRules.Reached(false, At - 1, At));
        Assert.True(Nitrate.Companion.Clips.TitleClipRules.Reached(false, At, At));
        // Where it was taken isn't known (an older cutout): only once the episode is watched.
        Assert.False(Nitrate.Companion.Clips.TitleClipRules.Reached(false, 3_000_000, 0));

        // A show: the latest later moment reached, else the opening, else the first moment.
        var reached = new[] { ("S1E7", 1, 7), ("S1E13", 1, 13), ("S1E5", 1, 5) };
        Assert.Equal("S1E13", Nitrate.Companion.Clips.TitleClipRules.Pick("opening", "first", reached));
        Assert.Equal("opening", Nitrate.Companion.Clips.TitleClipRules.Pick("opening", "first", Array.Empty<(string, int, int)>()));
        Assert.Equal("first", Nitrate.Companion.Clips.TitleClipRules.Pick(null, "first", Array.Empty<(string, int, int)>()));
        // A film: its moment.
        Assert.Equal("first", Nitrate.Companion.Clips.TitleClipRules.Pick<string>(null, "first", Array.Empty<(string, int, int)>()));
        Assert.Null(Nitrate.Companion.Clips.TitleClipRules.Pick<string>(null, null, Array.Empty<(string, int, int)>()));
    }

    [Fact]
    public void HiddenClipsAreEachPersonsOwn()
    {
        var hidden = new Nitrate.Companion.Clips.HiddenClips(null);
        var me = Guid.NewGuid();
        var you = Guid.NewGuid();
        hidden.Hide(me, "a", _ => true);
        hidden.Hide(me, "b", _ => true);
        Assert.True(hidden.IsHidden(me, "a"));
        Assert.False(hidden.IsHidden(you, "a"));
        // Ones that no longer exist are forgotten as others are hidden.
        hidden.Hide(me, "c", id => id != "a");
        Assert.False(hidden.IsHidden(me, "a"));
        Assert.Equal(1, hidden.Unhide(me, new[] { "b", "x" }));
        Assert.False(hidden.IsHidden(me, "b"));
        Assert.True(hidden.IsHidden(me, "c"));
    }

    [Fact]
    public void LaterMomentsAreKeptApartAndRemovedByTheirShow()
    {
        var folder = Path.Combine(Path.GetTempPath(), "nitrate-moments-" + Guid.NewGuid().ToString("N"));
        try
        {
            var moments = new Nitrate.Companion.Moments.MomentStore(null, folder);
            Directory.CreateDirectory(moments.Later.Folder);
            Assert.NotEqual(Path.GetFullPath(moments.Clips.Folder), Path.GetFullPath(moments.Later.Folder));
            var show = Guid.NewGuid();
            var other = Guid.NewGuid();
            var episode = Guid.NewGuid();
            var id = new string('d', 32);
            File.WriteAllBytes(moments.Later.PathOf(id), new byte[40]);
            moments.Later.Put(episode, new OpeningClip(OpeningStatus.Ready, id, 40, episode, "v", DateTimeOffset.UtcNow, StartMs: 700_000, Owner: show));
            Assert.Equal(40, moments.Bytes);
            Assert.NotNull(moments.FileOf(id));
            Assert.Equal(episode, Assert.Single(moments.LaterOf(show)).Key);
            Assert.Empty(moments.LaterOf(other));

            // Only its own show can remove it.
            Assert.False(moments.RemoveClip(other, id, DateTimeOffset.UtcNow));
            Assert.True(moments.RemoveClip(show, id, DateTimeOffset.UtcNow));
            Assert.Null(moments.FileOf(id));
            Assert.Equal(OpeningStatus.Removed, moments.Later.Get(episode)!.Status);
            Assert.Equal(show, moments.Later.Get(episode)!.Owner);

            moments.Restore(show);
            Assert.Equal(OpeningStatus.Waiting, moments.Later.Get(episode)!.Status);

            moments.DropLater(show);
            Assert.Null(moments.Later.Get(episode));
        }
        finally
        {
            if (Directory.Exists(folder))
            {
                Directory.Delete(folder, true);
            }
        }
    }

    private sealed class NowJob(params bool[] answers) : IOvernightJob
    {
        private int _asked;

        public List<Guid> Made { get; } = new();

        public Task<bool> StepAsync(OvernightNight night, CancellationToken cancellationToken) => Task.FromResult(false);

        public Task<bool> MakeNowAsync(Guid title, OvernightNight night, CancellationToken cancellationToken)
        {
            var done = _asked < answers.Length ? answers[_asked] : true;
            _asked++;
            if (done)
            {
                Made.Add(title);
            }

            return Task.FromResult(done);
        }
    }

    [Fact]
    public void MakeNowRunsEveryJobOutsideTheHoursAndCarriesOnWhereAPlayStoppedIt()
    {
        var cutouts = new NowJob();
        var openings = new NowJob(false, true);
        var moments = new NowJob();
        var work = new OvernightWork(null, null, null, new IOvernightJob[] { cutouts, openings, moments }, null);
        var title = Guid.NewGuid();
        var afternoon = new DateTime(2026, 12, 17, 14, 0, 0);
        Assert.False(work.StepAsync(afternoon, CancellationToken.None).Result);

        work.MakeNow(title);
        work.MakeNow(title);
        Assert.True(work.MakingNow(title));
        // Stopped at the openings by a play: still waiting, the cutouts not made twice.
        Assert.False(work.StepAsync(afternoon, CancellationToken.None).Result);
        Assert.True(work.MakingNow(title));
        Assert.True(work.StepAsync(afternoon, CancellationToken.None).Result);
        Assert.Equal(new[] { title }, cutouts.Made);
        Assert.Equal(new[] { title }, openings.Made);
        Assert.Equal(new[] { title }, moments.Made);
        Assert.False(work.MakingNow(title));
        Assert.False(work.StepAsync(afternoon, CancellationToken.None).Result);
    }

    [Fact]
    public void ATitleTurnedOffStaysOffAcrossARestart()
    {
        var path = Path.Combine(Path.GetTempPath(), "nitrate-switches-" + Guid.NewGuid().ToString("N") + ".db");
        try
        {
            var title = Guid.NewGuid();
            using (var db = new Nitrate.Companion.Storage.CompanionDb(path))
            {
                var switches = new Nitrate.Companion.Clips.TitleSwitches(db);
                Assert.False(switches.IsOff(title));
                switches.Set(title, true);
                Assert.True(switches.IsOff(title));
            }

            using (var db = new Nitrate.Companion.Storage.CompanionDb(path))
            {
                var switches = new Nitrate.Companion.Clips.TitleSwitches(db);
                Assert.True(switches.IsOff(title));
                Assert.Contains(title, switches.Off);
                switches.Set(title, false);
                Assert.False(new Nitrate.Companion.Clips.TitleSwitches(db).IsOff(title));
            }
        }
        finally
        {
            Microsoft.Data.Sqlite.SqliteConnection.ClearAllPools();
            File.Delete(path);
        }
    }

    [Fact]
    public void RestoreBringsBackWhatWasRemoved()
    {
        var folder = Path.Combine(Path.GetTempPath(), "nitrate-openings-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(folder);
        try
        {
            var store = new OpeningStore(null, folder);
            var show = Guid.NewGuid();
            Assert.False(store.Restore(show));
            var id = new string('a', 32);
            File.WriteAllBytes(store.PathOf(id), new byte[10]);
            store.Put(show, new OpeningClip(OpeningStatus.Ready, id, 10, Guid.NewGuid(), "v", DateTimeOffset.UtcNow, StartMs: 30_000));
            store.RemoveClip(show, id, DateTimeOffset.UtcNow);
            Assert.True(store.Restore(show));
            var after = store.Get(show)!;
            // Made again overnight: waiting, its version forgotten.
            Assert.Equal(OpeningStatus.Waiting, after.Status);
            Assert.Equal(string.Empty, after.Version);
            Assert.False(store.Restore(show));
        }
        finally
        {
            Directory.Delete(folder, true);
        }
    }

    [Fact]
    public void TheOverviewSaysWhyTheFilterLeftSomethingOut()
    {
        var verdict = new Nitrate.Companion.Clips.FrameVerdict(true, 0.9, new Dictionary<string, double> { ["blood"] = 0.62, ["weapon"] = 0.2 }, 0);
        Assert.Equal("blood 0.62 at 12:04", Nitrate.Companion.Clips.FrameLooker.WhyOf(verdict, 724_000));
        Assert.Equal("blood 0.62 at 1:00:05", Nitrate.Companion.Clips.FrameLooker.WhyOf(verdict, 3_605_000));
        var together = new Nitrate.Companion.Clips.FrameVerdict(true, 0.7, new Dictionary<string, double> { ["blood"] = 0.3, ["fight"] = 0.3 }, 0);
        Assert.Equal("all together 0.70 at 0:02", Nitrate.Companion.Clips.FrameLooker.WhyOf(together, 2_000));
        Assert.Equal("[MAN IS SHOT]", Nitrate.Companion.Clips.SdhCues.FirstCue("1\n00:00:01,000 --> 00:00:02,000\n[GUNSHOTS]\n[MAN IS SHOT]\n"));
        Assert.Null(Nitrate.Companion.Clips.SdhCues.FirstCue("[birds singing]"));
        Assert.Equal("3 made; too small (2), kept out by the filter: blood", Nitrate.Companion.Cutouts.CutoutMaker.SaidOf(3, new[] { "too small", "kept out by the filter: blood", "too small" }));
        Assert.Equal("0 made", Nitrate.Companion.Cutouts.CutoutMaker.SaidOf(0, Array.Empty<string>()));
    }

    [Fact]
    public void CutoutsCanBeTurnedOffAndATitlesDroppedAlone()
    {
        var folder = Path.Combine(Path.GetTempPath(), "nitrate-cutouts-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(folder);
        try
        {
            var store = new Nitrate.Companion.Cutouts.CutoutStore(null, folder);
            Assert.True(store.On);
            store.On = false;
            Assert.False(store.On);
            var (a, b) = (Guid.NewGuid(), Guid.NewGuid());
            File.WriteAllBytes(Path.Combine(folder, "a.webp"), new byte[4]);
            File.WriteAllBytes(Path.Combine(folder, "b.webp"), new byte[4]);
            store.Replace(a, new Nitrate.Companion.Cutouts.CutoutSet("v", new[] { new Nitrate.Companion.Cutouts.Cutout("a", "backdrop", a, 1, 1, "a.webp", 1) }, DateTimeOffset.UtcNow));
            store.Replace(b, new Nitrate.Companion.Cutouts.CutoutSet("v", new[] { new Nitrate.Companion.Cutouts.Cutout("b", "backdrop", b, 1, 1, "b.webp", 1) }, DateTimeOffset.UtcNow));
            store.Drop(a);
            Assert.Null(store.Get(a));
            Assert.False(File.Exists(Path.Combine(folder, "a.webp")));
            Assert.NotNull(store.Get(b));
            Assert.True(File.Exists(Path.Combine(folder, "b.webp")));
        }
        finally
        {
            Directory.Delete(folder, true);
        }
    }
}
