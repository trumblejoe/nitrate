using System.Diagnostics;
using Nitrate.Companion.TrackFixes;
using Nitrate.Companion.Unwanted;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Copying an MKV without some of its tracks, on files made here element by element, and on real ones where ffmpeg (and mkvmerge) are installed.</summary>
public class MkvStripTests
{
    private static byte[] E(uint id, params byte[][] parts) => MkvTags.Element(id, parts.SelectMany(p => p).ToArray());

    private static byte[] T(uint id, string s) => E(id, System.Text.Encoding.UTF8.GetBytes(s));

    private static byte[] Track(byte number, byte type, string? language = null) => E(0xAE, E(0xD7, [number]), E(0x73C5, [(byte)(number + 100)]), E(0x83, [type]), language == null ? [] : T(0x22B59C, language));

    private static byte[] Block(byte track, byte filler, int size = 20) => E(0xA3, [(byte)(0x80 | track), 0, 0, 0x80], Enumerable.Repeat(filler, size).ToArray());

    private static byte[] Group(byte track, byte filler) => E(0xA0, E(0xA1, [(byte)(0x80 | track), 0, 5, 0], [filler, filler]), E(0x9B, [9]));

    private static byte[] Cue(byte track, int cluster, int relative) => E(0xBB, E(0xB3, [1]), E(0xB7, E(0xF7, [track]), E(0xF1, [(byte)(cluster >> 8), (byte)cluster]), E(0xF0, [(byte)relative]), E(0x5378, [2])));

    /// <summary>A film with picture, two audio tracks and a subtitle, its index and tags after.</summary>
    private static byte[] Film(params byte[][] extra)
    {
        var info = E(0x1549A966, E(0x2AD7B1, [0x0F, 0x42, 0x40]));
        var tracks = E(0x1654AE6B, Track(1, 1), Track(2, 2, "fra"), Track(3, 2, "eng"), Track(4, 17));
        byte[] first = [.. E(0xE7, [0]), .. Block(2, 0xF2), .. Block(1, 0xF1), .. Group(4, 0xF4), .. Block(3, 0xF3)];
        var cluster = E(0x1F43B675, first);
        byte[] second = [.. E(0xE7, [9]), .. E(0xAB, [7]), .. Block(2, 0xE2, 300), .. Block(1, 0xE1)];
        var other = E(0x1F43B675, second);
        var at = info.Length + tracks.Length;
        var tags = E(0x1254C367, E(0x7373, E(0x63C0, E(0x63C5, [102])), T(0x67C8, "gone")), E(0x7373, E(0x63C0, E(0x63C5, [103])), T(0x67C8, "stays")));
        var blockIn = E(0xE7, [0]).Length + Block(2, 0).Length;
        var cues = E(0x1C53BB6B, Cue(1, at, blockIn), Cue(2, at, 3), Cue(1, at + cluster.Length, 3 + 3 + Block(2, 0, 300).Length), Cue(1, at, 1));
        return [.. E(0x1A45DFA3, E(0x4286, [1])), .. E(0x18538067, [info, tracks, cluster, other, cues, tags, .. extra])];
    }

    private static (byte[] Made, string Kept) Strip(byte[] file, params int[] remove)
    {
        using var output = new MemoryStream();
        var kept = MkvStrip.Write(new MemoryStream(file), output, remove, CancellationToken.None);
        return (output.ToArray(), kept);
    }

    private static bool Has(byte[] file, params byte[] what) => file.AsSpan().IndexOf(what) >= 0;

    [Fact]
    public void OnlyTheTrackAskedForGoes()
    {
        var film = Film();
        var (made, kept) = Strip(film, 1);
        Assert.Equal([(0, 1, null), (1, 2, "eng"), (2, 17, null)], MkvTags.Read(new MemoryStream(made)).Select(t => (t.Ordinal, t.Type, t.Language)));
        Assert.False(Has(made, 0xF2, 0xF2) || Has(made, 0xE2, 0xE2));
        foreach (var block in new[] { Block(1, 0xF1), Group(4, 0xF4), Block(3, 0xF3), Block(1, 0xE1) })
        {
            Assert.True(Has(made, block));
        }

        Assert.False(Has(made, "gone"u8.ToArray()));
        Assert.True(Has(made, "stays"u8.ToArray()));
        Assert.Equal(kept, MkvStrip.Digest(new MemoryStream(made), CancellationToken.None));
        Assert.NotEqual(kept, MkvStrip.Digest(new MemoryStream(film), CancellationToken.None));
    }

    [Fact]
    public void TheCopyAndWhatWasLeftOutMakeTheOriginalAgain()
    {
        var film = Film();
        using var copy = new MemoryStream();
        var runs = new List<CopiedRun>();
        MkvStrip.Write(new MemoryStream(film), copy, [1], CancellationToken.None, null, runs);
        using var left = new MemoryStream();
        RemovedTracks.Write(new MemoryStream(film), copy.Length, runs, left, CancellationToken.None);
        using var again = new MemoryStream();
        Assert.True(RemovedTracks.Rebuild(copy, left, again, CancellationToken.None));
        Assert.Equal(film, again.ToArray());

        var harmed = copy.ToArray();
        harmed[(int)runs.MaxBy(r => r.Length).Now + 5] ^= 1;
        Assert.False(RemovedTracks.Rebuild(new MemoryStream(harmed), left, null, CancellationToken.None));
        Assert.False(RemovedTracks.Rebuild(copy, new MemoryStream(left.ToArray()[..^9]), null, CancellationToken.None));
        Assert.False(RemovedTracks.Rebuild(new MemoryStream([.. harmed, 0]), left, null, CancellationToken.None));
    }

    [Fact]
    public void ADamagedCopyIsNoticed()
    {
        var (made, kept) = Strip(Film(), 1);
        var at = made.AsSpan().IndexOf<byte>([0xF3, 0xF3, 0xF3]);
        made[at + 1] ^= 1;
        Assert.NotEqual(kept, MkvStrip.Digest(new MemoryStream(made), CancellationToken.None));
    }

    [Fact]
    public void WhateverIsNotUnderstoodIsLeftAlone()
    {
        void Refused(byte[] file, params int[] remove) => Assert.Throws<MkvTagException>(() => Strip(file, remove));
        Refused(Film(E(0x1234567F, [1])), 1);                       // a part nobody knows
        Refused(Film()[..^5], 1);                                   // cut short
        Refused([.. Film(), 1, 2, 3], 1);                           // more after its end
        Refused(Film(E(0x1F43B675, E(0xE7, [1]), Block(9, 1))), 1); // a block of no track
        Refused(Film(E(0x1F43B675, E(0xE7, [1]), E(0xAF, [1]))), 1); // an unknown thing among the blocks
        Refused(Film(), 7);
        Refused(Film());
        Refused(Film(), 0, 1, 2, 3);
    }

    private static string? Tool(string name) => (Environment.GetEnvironmentVariable("PATH") ?? string.Empty).Split(Path.PathSeparator).Select(d => Path.Combine(d, name)).FirstOrDefault(File.Exists);

    private static string Run(string tool, params string[] args)
    {
        using var p = Process.Start(new ProcessStartInfo(tool, args) { RedirectStandardOutput = true, RedirectStandardError = true })!;
        var errors = p.StandardError.ReadToEndAsync();
        var said = p.StandardOutput.ReadToEnd();
        p.WaitForExit();
        Assert.True(p.ExitCode == 0, said + errors.Result);
        return said + errors.Result;
    }

    /// <summary>Real files, as ffmpeg writes them (index at the end and at the front) and as mkvmerge does (its compressed headers, checks, chapters and fonts), read again by ffmpeg.</summary>
    [Theory]
    [InlineData("ffmpeg")]
    [InlineData("front")]
    [InlineData("mkvmerge")]
    public void ARealFilesOtherTracksAreExactlyAsBefore(string writer)
    {
        if (Tool("ffmpeg") is not { } ffmpeg || (writer == "mkvmerge" && Tool("mkvmerge") == null))
        {
            return;
        }

        var folder = Directory.CreateTempSubdirectory().FullName;
        try
        {
            var film = Path.Combine(folder, "film.mkv");
            var srt = Path.Combine(folder, "s.srt");
            File.WriteAllText(srt, string.Concat(Enumerable.Range(0, 20).Select(i => $"{i + 1}\n00:00:{i * 2:00},000 --> 00:00:{(i * 2) + 1:00},500\nLine {i}\n\n")));
            string[] front = writer == "front" ? ["-cues_to_front", "1"] : [];
            Run(ffmpeg, ["-v", "error", "-f", "lavfi", "-i", "testsrc=s=160x90:r=10:d=40", "-f", "lavfi", "-i", "sine=440:d=40", "-f", "lavfi", "-i", "sine=880:d=40", "-i", srt, "-i", srt,
                "-map", "0", "-map", "1", "-map", "2", "-map", "3", "-map", "4", "-c:v", "mpeg4", "-g", "20", "-c:a", "ac3", "-c:s", "srt", "-metadata:s:a:0", "language=fre", "-metadata:s:a:1", "language=eng", "-metadata:s:s:0", "language=ger", .. front, film]);
            if (writer == "mkvmerge")
            {
                var made = Path.Combine(folder, "merged.mkv");
                Run(Tool("mkvmerge")!, "-o", made, "--compression", "-1:zlib", "--generate-chapters", "interval:10s", "--attachment-mime-type", "text/plain", "--attach-file", srt, film);
                film = made;
            }

            var copy = Path.Combine(folder, "copy.mkv");
            string kept;
            var runs = new List<CopiedRun>();
            using (var source = File.OpenRead(film))
            using (var output = File.Create(copy))
            {
                kept = MkvStrip.Write(source, output, [1, 3], CancellationToken.None, null, runs);
                using var left = new MemoryStream();
                RemovedTracks.Write(source, output.Length, runs, left, CancellationToken.None);
                using var again = new MemoryStream();
                Assert.True(RemovedTracks.Rebuild(output, left, again, CancellationToken.None));
                Assert.Equal(File.ReadAllBytes(film), again.ToArray());
                // Small: about what the copy saved, never the whole file.
                Assert.True(left.Length < (source.Length - output.Length) + (source.Length / 10), $"{left.Length} kept, {source.Length - output.Length} saved");
            }

            using (var again = File.OpenRead(copy))
            {
                Assert.Equal(kept, MkvStrip.Digest(again, CancellationToken.None));
            }

            foreach (var at in new[] { "0", "21", "36" })
            {
                string[] Packets(string file, params string[] streams) => Run(ffmpeg, ["-v", "error", "-ss", at, "-copyts", "-i", file, .. streams.SelectMany(s => new[] { "-map", "0:" + s }), "-c", "copy", "-f", "framehash", "-"]).Split('\n');
                var was = Packets(film, "0", "2", "4");
                Assert.True(was.Length > 40);
                Assert.Equal(was, Packets(copy, "0", "1", "2"));
            }

            Assert.True(new FileInfo(copy).Length < new FileInfo(film).Length);
            if (Tool("mkvmerge") is { } merge)
            {
                // Its own reader finds nothing to complain of.
                Assert.DoesNotContain("Warning", Run(merge, "-o", Path.Combine(folder, "read.mkv"), copy));
            }
        }
        finally
        {
            Directory.Delete(folder, recursive: true);
        }
    }
}
