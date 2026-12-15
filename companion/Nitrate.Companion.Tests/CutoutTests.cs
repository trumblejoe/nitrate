using Nitrate.Companion.Cutouts;
using Xunit;

namespace Nitrate.Companion.Tests;

public class CutoutTests
{
    private const int Size = 100;

    /// <summary>A mask with a sure figure filling [left, right) × [top, bottom), and [fringe] unsure pixels around it.</summary>
    private static byte[] Mask(int left, int top, int right, int bottom, int fringe = 0)
    {
        var mask = new byte[Size * Size];
        for (var y = 0; y < Size; y++)
        {
            for (var x = 0; x < Size; x++)
            {
                var inside = x >= left && x < right && y >= top && y < bottom;
                var near = x >= left - fringe && x < right + fringe && y >= top - fringe && y < bottom + fringe;
                mask[(y * Size) + x] = inside ? (byte)255 : near ? (byte)120 : (byte)0;
            }
        }

        return mask;
    }

    [Fact]
    public void AStandingFigureMakesACutout()
    {
        var reading = CutoutShape.Read(Mask(40, 20, 60, 100), Size, Size);
        Assert.True(reading.Keep);
        Assert.Equal(new MaskBox(40, 20, 60, 100), reading.Box);
        Assert.Equal(0.16, reading.Coverage, 3);
        Assert.True(reading.Score > 0.8);
    }

    [Fact]
    public void SpecksBackgroundsShortThingsAndBlursMakeNone()
    {
        Assert.Equal("too small", CutoutShape.Read(Mask(45, 45, 50, 50), Size, Size).Why);
        Assert.Equal("most of the picture", CutoutShape.Read(Mask(0, 0, 100, 80), Size, Size).Why);
        Assert.Equal("too short", CutoutShape.Read(Mask(10, 80, 90, 100), Size, Size).Why);
        Assert.Equal("unsure", CutoutShape.Read(Mask(45, 30, 55, 90, fringe: 10), Size, Size).Why);
        Assert.Equal("too small", CutoutShape.Read(new byte[Size * Size], Size, Size).Why);
    }

    [Fact]
    public void TheCutoutTakesThePictureInsideTheBoxWithTheMaskAsItsTransparency()
    {
        // A 200 × 100 picture, read by the model squashed to a 100 square: the figure's box doubles across.
        var rgb = new byte[200 * 100 * 3];
        for (var i = 0; i < 200 * 100; i++)
        {
            rgb[i * 3] = 10;
            rgb[(i * 3) + 1] = 20;
            rgb[(i * 3) + 2] = 30;
        }

        var mask = Mask(40, 20, 60, 100);
        var (rgba, w, h) = CutoutShape.Cut(rgb, 200, 100, mask, Size, new MaskBox(40, 20, 60, 100), margin: 0);
        Assert.Equal(40, w);
        Assert.Equal(80, h);
        Assert.Equal(w * h * 4, rgba.Length);
        // The middle is the picture, fully there.
        var middle = (((h / 2) * w) + (w / 2)) * 4;
        Assert.Equal(new byte[] { 10, 20, 30, 255 }, rgba[middle..(middle + 4)]);
        // Sizes are even, for the encoders.
        Assert.Equal(0, w % 2);
        Assert.Equal(0, h % 2);
    }

    [Fact]
    public void AMarginWidensTheCutoutButNeverPastThePicture()
    {
        var rgb = new byte[100 * 100 * 3];
        var (_, w, h) = CutoutShape.Cut(rgb, 100, 100, Mask(0, 0, 50, 100), Size, new MaskBox(0, 0, 50, 100), margin: 0.1);
        Assert.Equal(60, w);
        Assert.Equal(100, h);
    }

    [Fact]
    public void FramesComeFromEpisodesSpreadThroughTheShow()
    {
        Assert.Equal(new[] { 0, 2, 4, 5, 7, 9 }, CutoutShape.Spread(10, 6));
        Assert.Equal(new[] { 0, 1, 2 }, CutoutShape.Spread(3, 6));
        Assert.Equal(new[] { 5 }, CutoutShape.Spread(10, 1));
        Assert.Empty(CutoutShape.Spread(0, 6));
    }

    [Fact]
    public void TheSizeWrittenIsReadFromFfmpegsOutputStream()
    {
        const string Log = "Input #0, image2, from 'backdrop.jpg':\n  Stream #0:0: Video: mjpeg (Baseline), yuvj420p(pc), 3840x2160, 25 fps\n"
            + "Output #0, rawvideo, to 'pipe:':\n  Stream #0:0: Video: rawvideo (RGB[24] / 0x18424752), rgb24(pc, gbr/unknown/unknown, progressive), 1600x900, q=2-31, 864000 kb/s\n";
        Assert.Equal((1600, 900), CutoutMaker.OutputSize(Log));
        Assert.Null(CutoutMaker.OutputSize("Input #0 only: Video: h264, 1920x1080"));
    }
}
