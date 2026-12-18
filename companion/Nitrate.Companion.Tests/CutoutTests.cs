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
        var (rgba, w, h, left, top) = CutoutShape.Cut(rgb, 200, 100, mask, Size, new MaskBox(40, 20, 60, 100), margin: 0);
        Assert.Equal(40, w);
        Assert.Equal(80, h);
        // Where it was cut from, for its scene.
        Assert.Equal(80, left);
        Assert.Equal(20, top);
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
        var (_, w, h, _, _) = CutoutShape.Cut(rgb, 100, 100, Mask(0, 0, 50, 100), Size, new MaskBox(0, 0, 50, 100), margin: 0.1);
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

    [Fact]
    public void PastTheCapTheTitlesAskedForLongestAgoGoFirst()
    {
        var folder = Path.Combine(Path.GetTempPath(), "cutouts-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(folder);
        try
        {
            var store = new CutoutStore(null, folder, maxBytes: 250);
            Cutout Picture(string id)
            {
                File.WriteAllBytes(Path.Combine(folder, id + ".webp"), new byte[100]);
                return new Cutout(id, "backdrop", Guid.Empty, 10, 10, id + ".webp", 1);
            }

            var (oldest, older, newest) = (Guid.NewGuid(), Guid.NewGuid(), Guid.NewGuid());
            var then = DateTimeOffset.UtcNow.AddDays(-3);
            Assert.Equal(0, store.Replace(oldest, new CutoutSet("v", new[] { Picture(new string('a', 32)) }, then, Asked: then)));
            Assert.Equal(0, store.Replace(older, new CutoutSet("v", new[] { Picture(new string('b', 32)) }, then, Asked: then.AddDays(1))));
            Assert.Equal(200, store.Bytes);

            // A third title goes past 250 bytes: the one asked for longest ago is forgotten, files and all.
            Assert.Equal(1, store.Replace(newest, new CutoutSet("v", new[] { Picture(new string('c', 32)) }, DateTimeOffset.UtcNow)));
            Assert.Null(store.Get(oldest));
            Assert.NotNull(store.Get(older));
            Assert.NotNull(store.Get(newest));
            Assert.False(File.Exists(Path.Combine(folder, new string('a', 32) + ".webp")));
            Assert.Null(store.FileOf(new string('a', 32)));
            Assert.Equal(200, store.Bytes);

            // Asking again moves a title to the back of the line.
            store.Asked(older);
            var another = Guid.NewGuid();
            Assert.Equal(1, store.Replace(another, new CutoutSet("v", new[] { Picture(new string('d', 32)) }, DateTimeOffset.UtcNow, Asked: DateTimeOffset.UtcNow.AddMinutes(30))));
            Assert.NotNull(store.Get(older));
            Assert.Null(store.Get(newest));

            // A title larger than the cap alone is still kept.
            var big = Guid.NewGuid();
            var huge = new Cutout(new string('e', 32), "backdrop", Guid.Empty, 10, 10, new string('e', 32) + ".webp", 1);
            File.WriteAllBytes(Path.Combine(folder, huge.File), new byte[400]);
            store.Replace(big, new CutoutSet("v", new[] { huge }, DateTimeOffset.UtcNow));
            Assert.NotNull(store.Get(big));
        }
        finally
        {
            Directory.Delete(folder, true);
        }
    }

    [Fact]
    public void AFramesSceneIsKeptCountedAndRemovedWithIt()
    {
        var folder = Path.Combine(Path.GetTempPath(), "cutouts-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(folder);
        try
        {
            var store = new CutoutStore(null, folder);
            var id = new string('f', 32);
            File.WriteAllBytes(Path.Combine(folder, id + ".webp"), new byte[100]);
            File.WriteAllBytes(Path.Combine(folder, id + ".scene.jpg"), new byte[50]);
            var frame = new Cutout(id, "frame", Guid.Empty, 10, 10, id + ".webp", 1, id + ".scene.jpg", new ScenePlace(0.1, 0.2, 0.3, 0.4));
            var owner = Guid.NewGuid();
            store.Replace(owner, new CutoutSet("v", new[] { frame }, DateTimeOffset.UtcNow));
            Assert.Equal(150, store.Bytes);
            Assert.EndsWith(".scene.jpg", store.SceneOf(id));
            Assert.Null(store.SceneOf("../" + id));

            store.Replace(owner, new CutoutSet("w", Array.Empty<Cutout>(), DateTimeOffset.UtcNow));
            Assert.Null(store.SceneOf(id));
            Assert.False(File.Exists(Path.Combine(folder, id + ".scene.jpg")));
        }
        finally
        {
            Directory.Delete(folder, true);
        }
    }

    [Fact]
    public void OneCutoutIsRemovedWithItsPicturesAndTheRestKept()
    {
        var folder = Path.Combine(Path.GetTempPath(), "cutouts-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(folder);
        try
        {
            var store = new CutoutStore(null, folder);
            var a = new string('a', 32);
            var b = new string('b', 32);
            File.WriteAllBytes(Path.Combine(folder, a + ".webp"), new byte[100]);
            File.WriteAllBytes(Path.Combine(folder, a + ".scene.jpg"), new byte[50]);
            File.WriteAllBytes(Path.Combine(folder, b + ".webp"), new byte[30]);
            var owner = Guid.NewGuid();
            store.Replace(owner, new CutoutSet("v", new[]
            {
                new Cutout(a, "frame", Guid.Empty, 10, 10, a + ".webp", 1, a + ".scene.jpg"),
                new Cutout(b, "backdrop", owner, 10, 10, b + ".webp", 0.5),
            }, DateTimeOffset.UtcNow));

            Assert.False(store.Remove(Guid.NewGuid(), a, CutoutMaker.SourceOf));
            Assert.False(store.Remove(owner, new string('c', 32), CutoutMaker.SourceOf));
            Assert.True(store.Remove(owner, a, CutoutMaker.SourceOf));
            Assert.Equal(new[] { b }, store.Get(owner)!.Cutouts.Select(c => c.Id));
            Assert.Null(store.FileOf(a));
            Assert.False(File.Exists(Path.Combine(folder, a + ".webp")));
            Assert.False(File.Exists(Path.Combine(folder, a + ".scene.jpg")));
            Assert.Equal(30, store.Bytes);
            Assert.Equal("v", store.Get(owner)!.Version);
            // The frame's episode isn't cut from again until Restore, which has the title made again.
            Assert.Equal(new[] { "frame:" + Guid.Empty.ToString("N") }, store.Get(owner)!.Removed);
            Assert.Equal(1, store.RemovedCount(owner));
            Assert.True(store.Restore(owner));
            Assert.Equal(0, store.RemovedCount(owner));
            Assert.Equal(string.Empty, store.Get(owner)!.Version);
            Assert.False(store.Restore(owner));

            // Turned off for the title: its cutouts go, but what was removed is remembered.
            store.Remove(owner, b, CutoutMaker.SourceOf);
            store.Drop(owner);
            Assert.Empty(store.Get(owner)!.Cutouts);
            Assert.Equal(1, store.RemovedCount(owner));
        }
        finally
        {
            Directory.Delete(folder, true);
        }
    }

    [Fact]
    public void ASceneIsSmallBlurredAndDarker()
    {
        var args = CutoutStore.SceneArguments(1600, 900, "out.jpg");
        var filter = args[args.ToList().IndexOf("-vf") + 1];
        Assert.Contains("scale=w=960:h=960:force_original_aspect_ratio=decrease", filter);
        Assert.Contains("gblur=", filter);
        Assert.Contains("brightness=-", filter);
        Assert.Contains("1600x900", args);
        Assert.Equal("out.jpg", args[^1]);
    }
}
