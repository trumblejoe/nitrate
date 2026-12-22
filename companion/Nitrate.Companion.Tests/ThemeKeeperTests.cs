using MediaBrowser.Controller.Entities.TV;
using Nitrate.Companion.Intros;
using Nitrate.Companion.Themes;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Theme songs kept for details pages: whose opening stands for a show, what fits, and how one is made.</summary>
public class ThemeKeeperTests
{
    private static Guid Id(int n) => new(n, 0, 0, new byte[8]);

    [Fact]
    public void AShowsOpeningIsTheMiddlingOneOfItsFirstSeason()
    {
        var picked = ThemeKeeper.PickOpening(new (Guid, int, int, Intro?)[]
        {
            (Id(1), 0, 1, new Intro(0, 60_000)),
            (Id(2), 2, 1, new Intro(0, 60_000)),
            (Id(3), 1, 1, new Intro(0, 16_000)),
            (Id(4), 1, 2, new Intro(5_000, 65_000)),
            (Id(5), 1, 3, new Intro(0, 140_000)),
            (Id(6), 1, 4, null),
        });
        Assert.Equal((Id(4), new Intro(5_000, 65_000)), picked);
        Assert.Null(ThemeKeeper.PickOpening(new (Guid, int, int, Intro?)[] { (Id(1), 1, 1, null) }));
    }

    [Fact]
    public void WhenSpaceRunsOutWhatPeopleOpenIsKept()
    {
        var fitting = ThemeKeeper.Fitting(
            new[]
            {
                new ThemeWanted(Id(1), 0, false, false, 10),
                new ThemeWanted(Id(2), 0, false, true, 10),
                new ThemeWanted(Id(3), 0, true, false, 10),
                new ThemeWanted(Id(4), 500, false, false, 10),
            },
            30);
        Assert.Equal(new HashSet<Guid> { Id(4), Id(3), Id(2) }, fitting);
    }

    [Fact]
    public void ASongIsAtMostNinetySecondsFromWhereItStarts()
    {
        var args = ThemeKeeper.Arguments(new ThemeSource("/tv/1.mkv", "v", 5_500, 140_000), "/data/x.tmp").ToList();
        Assert.Equal("5.5", args[args.IndexOf("-ss") + 1]);
        Assert.Equal("90", args[args.IndexOf("-t") + 1]);
        Assert.Contains("afade=t=out:st=88:d=2", args[args.IndexOf("-af") + 1], StringComparison.Ordinal);
        // How long it is isn't known: no fade that might cut it short.
        Assert.DoesNotContain("t=out", string.Join(' ', ThemeKeeper.Arguments(new ThemeSource("/m/theme.mp3", "v", 0, null), "/data/x.tmp")), StringComparison.Ordinal);
    }

    [Fact]
    public void AnEpisodePlaysItsShowsSong() =>
        Assert.Equal(Id(9), ThemeKeeper.OwnerOf(new Episode { Id = Id(1), SeriesId = Id(9) }));
}
