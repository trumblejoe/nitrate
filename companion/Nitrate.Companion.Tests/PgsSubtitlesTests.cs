using Nitrate.Companion.Subtitles;
using Xunit;

namespace Nitrate.Companion.Tests;

public class PgsSubtitlesTests
{
    private static byte[] Segment(byte type, params byte[] data) =>
        new byte[] { (byte)'P', (byte)'G', 0, 0, 0, 1, 0, 0, 0, 0, type, 0, (byte)data.Length }.Concat(data).ToArray();

    [Fact]
    public void OnlyWholeSegmentsArePassedOn()
    {
        var first = Segment(0x16, 1, 2, 3);
        var second = Segment(0x80);
        var both = first.Concat(second).ToArray();
        // Cut anywhere, what comes out is always whole segments and nothing is lost.
        for (var cut = 0; cut <= both.Length; cut++)
        {
            var segments = new PgsSegments();
            var a = segments.Add(both.AsSpan(0, cut));
            var b = segments.Add(both.AsSpan(cut));
            Assert.Contains(a.Length, new[] { 0, first.Length, both.Length });
            Assert.Equal(both, a.Concat(b));
        }
    }

    [Fact]
    public void SomethingElseIsRefused() => Assert.Throws<InvalidDataException>(() => new PgsSegments().Add(new byte[20]));

    [Fact]
    public void TheHeartbeatIsASegmentOfItsOwn() => Assert.Equal(PgsSegments.Heartbeat.ToArray(), new PgsSegments().Add(PgsSegments.Heartbeat.Span));

    [Fact]
    public void ReadingStartsALittleBeforeThePosition()
    {
        string Start(long ms)
        {
            var a = PgsSubtitles.StreamArguments("/film.mkv", 4, ms);
            return a[a.ToList().IndexOf("-ss") + 1];
        }

        Assert.Equal("570.5", Start(600_500));
        Assert.Equal("0", Start(10_000));
    }

    [Fact]
    public void OnlyLanguagesPeopleReadAreCopied()
    {
        var tracks = new (int, string?)[] { (2, "eng"), (3, "fre"), (4, "ger"), (5, null), (6, "und") };
        Assert.Equal(new[] { 2, 5, 6 }, PgsSubtitles.Wanted(tracks, new HashSet<string> { "eng" }));
    }

    /// <summary>With a real ffmpeg (skipped without one): an hour's film asked for from the middle answers at once, from there.</summary>
    [Fact]
    public async Task SubtitlesInTheMiddleOfAFilmComeAtOnce()
    {
        var ffmpeg = (Environment.GetEnvironmentVariable("PATH") ?? string.Empty).Split(Path.PathSeparator).Select(d => Path.Combine(d, "ffmpeg")).FirstOrDefault(File.Exists);
        if (ffmpeg == null)
        {
            return;
        }

        var folder = Directory.CreateTempSubdirectory("nitrate-pgs").FullName;
        try
        {
            // A subtitle every 10 seconds for an hour, in a Matroska file of its own.
            var sup = new MemoryStream();
            for (var ms = 0; ms < 3_600_000; ms += 10_000)
            {
                foreach (var segment in new[] { Segment(0x16, 7, 0x80, 4, 0x38, 0x10, 0, 1, 0x80, 0, 0, 0), Segment(0x80) })
                {
                    System.Buffers.Binary.BinaryPrimitives.WriteUInt32BigEndian(segment.AsSpan(2), (uint)ms * 90);
                    sup.Write(segment);
                }
            }

            var source = Path.Combine(folder, "a.sup");
            var film = Path.Combine(folder, "a.mkv");
            await File.WriteAllBytesAsync(source, sup.ToArray());
            using (var made = System.Diagnostics.Process.Start(ffmpeg, new[] { "-v", "error", "-nostdin", "-i", source, "-map", "0", "-c", "copy", film }))
            {
                await made.WaitForExitAsync();
                Assert.Equal(0, made.ExitCode);
            }

            using var stop = new CancellationTokenSource(TimeSpan.FromSeconds(3));
            var output = new MemoryStream();
            await Assert.ThrowsAnyAsync<OperationCanceledException>(() => PgsSubtitles.StreamAsync(ffmpeg, film, 0, 1_800_000, output, stop.Token));
            var bytes = output.ToArray();
            var times = new List<long>();
            for (var i = 0; i < bytes.Length; i += 13 + ((bytes[i + 11] << 8) | bytes[i + 12]))
            {
                if (bytes[i + 10] == 0x16)
                {
                    times.Add(System.Buffers.Binary.BinaryPrimitives.ReadUInt32BigEndian(bytes.AsSpan(i + 2)) / 90);
                }
            }

            Assert.InRange(times[0], 1_750_000, 1_780_000);
            Assert.Contains(1_800_000, times);
            // Read gently: well ahead of the film, not the whole of it.
            Assert.True(times[^1] < 2_000_000, $"read up to {times[^1]}");
        }
        finally
        {
            Directory.Delete(folder, true);
        }
    }
}
