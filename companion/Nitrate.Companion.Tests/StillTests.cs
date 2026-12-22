using System.Diagnostics;
using Nitrate.Companion.Lines;
using Nitrate.Companion.Stills;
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
}
