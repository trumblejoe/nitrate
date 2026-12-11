using Nitrate.Companion.Bars;
using Xunit;

namespace Nitrate.Companion.Tests;

public class BarTests
{
    private const int Rows = 180;

    /// <summary>A frame's rows: black bars of [top] and [bottom] rows around a picture of [brightness].</summary>
    private static int[] Frame(int top, int bottom, int brightness = 180) =>
        Enumerable.Range(0, Rows).Select(r => r < top || r >= Rows - bottom ? 16 : brightness).ToArray();

    [Fact]
    public void AScopeFilmInA16by9FrameHasEvenBars()
    {
        var finder = new BarFinder(Rows);
        for (var i = 0; i < 6; i++)
        {
            finder.Add(Frame(22, 23));
        }

        var bars = Assert.IsType<BarShares>(finder.Bars);
        Assert.Equal(22.0 / Rows, bars.Top, 3);
        Assert.Equal(23.0 / Rows, bars.Bottom, 3);
    }

    [Fact]
    public void DarkFramesTellNothing()
    {
        var finder = new BarFinder(Rows);
        for (var i = 0; i < 10; i++)
        {
            finder.Add(Enumerable.Repeat(20, Rows).ToArray());
        }

        Assert.False(finder.Sure);
        Assert.Null(finder.Bars);
    }

    [Fact]
    public void AFullFrameIsSureOfNoBars()
    {
        var finder = new BarFinder(Rows);
        for (var i = 0; i < 4; i++)
        {
            finder.Add(Frame(0, 0));
        }

        Assert.Equal(new BarShares(0, 0), finder.Bars);
    }

    [Fact]
    public void ASceneReachingIntoABarShrinksIt()
    {
        var finder = new BarFinder(Rows);
        for (var i = 0; i < 4; i++)
        {
            finder.Add(Frame(30, 30));
        }

        finder.Add(Frame(22, 22));
        var bars = Assert.IsType<BarShares>(finder.Bars);
        Assert.Equal(22.0 / Rows, bars.Top, 3);
    }

    [Fact]
    public void UnevenBarsAreNoLetterbox()
    {
        var finder = new BarFinder(Rows);
        for (var i = 0; i < 4; i++)
        {
            finder.Add(Frame(10, 40));
        }

        Assert.Equal(new BarShares(0, 0), finder.Bars);
    }

    [Fact]
    public void BrightestTakesEachRowsBrightestPixel()
    {
        var grey = new byte[] { 16, 16, 200, 16, 30, 40 };
        Assert.Equal(new[] { 200, 40 }, BarFinder.Brightest(grey, 3, 2));
    }

    [Fact]
    public void PointsSpreadFromATenthTo85Percent()
    {
        var points = BarFinder.Points(1_000_000, 12);
        Assert.Equal(12, points.Count);
        Assert.Equal(100_000, points[0]);
        Assert.Equal(850_000, points[^1]);
    }

    [Fact]
    public void OneKeyframeIsDecodedSmallAndGrey()
    {
        var args = BarReader.Arguments("/films/a.mkv", 61_500);
        Assert.Equal("nokey", args[args.ToList().IndexOf("-skip_frame") + 1]);
        Assert.Contains("-noaccurate_seek", args);
        Assert.Equal("61.5", args[args.ToList().IndexOf("-ss") + 1]);
        Assert.Equal("1", args[args.ToList().IndexOf("-frames:v") + 1]);
        Assert.Contains("scale=64:180:flags=area,format=gray", args);
        Assert.True(args.ToList().IndexOf("-ss") < args.ToList().IndexOf("-i"));
    }

    [Fact]
    public void ResultsAreMeasuredAgainForANewFile()
    {
        var store = new BarStore(null);
        var id = Guid.NewGuid();
        Assert.True(store.Needs(id, "a|1"));
        store.Put(id, new BarResult("a|1", 0.12, 0.12, true, DateTimeOffset.UtcNow));
        Assert.False(store.Needs(id, "a|1"));
        Assert.True(store.Needs(id, "a|2"));
    }
}
