using Nitrate.Companion.Timing;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Files players can't skip through (no index where they look), and mixed frame rates.</summary>
public class MatroskaIndexTests
{
    private static byte[] Element(uint id, byte[] content, bool unknownSize = false)
    {
        var idBytes = id > 0xFFFFFF ? new[] { (byte)(id >> 24), (byte)(id >> 16), (byte)(id >> 8), (byte)id }
            : id > 0xFFFF ? new[] { (byte)(id >> 16), (byte)(id >> 8), (byte)id }
            : id > 0xFF ? new[] { (byte)(id >> 8), (byte)id }
            : new[] { (byte)id };
        // Sizes as 8-byte VINTs (0x01 then 7 bytes), or unknown (all ones).
        var size = unknownSize
            ? new byte[] { 0x01, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF }
            : new byte[] { 0x01 }.Concat(Enumerable.Range(0, 7).Select(i => (byte)((long)content.Length >> (48 - (8 * i))))).ToArray();
        return idBytes.Concat(size).Concat(content).ToArray();
    }

    private static byte[] Uint(uint id, long value) =>
        Element(id, Enumerable.Range(0, 8).Select(i => (byte)(value >> (56 - (8 * i)))).ToArray());

    private static readonly byte[] Header = Element(0x1A45DFA3, Element(0x4282, "matroska"u8.ToArray()));
    private static readonly byte[] Info = Element(0x1549A966, new byte[16]);
    private static readonly byte[] ClusterBlock = Element(0x1F43B675, new byte[64]);
    private static readonly byte[] CuesBlock = Element(0x1C53BB6B, new byte[8]);

    private static bool? Check(byte[] file) => MatroskaIndex.Seekable(new MemoryStream(file));

    private static byte[] Segment(params byte[][] children) => Element(0x18538067, children.SelectMany(c => c).ToArray(), unknownSize: true);

    private static byte[] SeekHeadTo(long cuesPosition) =>
        Element(0x114D9B74, Element(0x4DBB, Element(0x53AB, new byte[] { 0x1C, 0x53, 0xBB, 0x6B }).Concat(Uint(0x53AC, cuesPosition)).ToArray()));

    [Fact]
    public void CuesNamedInTheSeekHeadAtTheEndAreFound()
    {
        // SeekHead, Info, Cluster, then Cues: the SeekHead says where.
        var seekHeadLength = SeekHeadTo(0).Length;
        var cuesAt = seekHeadLength + Info.Length + ClusterBlock.Length;
        Assert.True(Check(Header.Concat(Segment(SeekHeadTo(cuesAt), Info, ClusterBlock, CuesBlock)).ToArray()));
    }

    [Fact]
    public void CuesBeforeTheFirstClusterAreFound()
    {
        Assert.True(Check(Header.Concat(Segment(Info, CuesBlock, ClusterBlock)).ToArray()));
    }

    [Fact]
    public void CuesAfterTheClustersAndNotNamedCantBeFound()
    {
        // Players stop looking at the first cluster: Cues at the end with no SeekHead entry are never read.
        Assert.False(Check(Header.Concat(Segment(Info, ClusterBlock, CuesBlock)).ToArray()));
        Assert.False(Check(Header.Concat(Segment(Info, ClusterBlock)).ToArray()));
        // A SeekHead pointing at something that isn't Cues counts as none.
        Assert.False(Check(Header.Concat(Segment(SeekHeadTo(0), Info, ClusterBlock)).ToArray()));
    }

    [Fact]
    public void OtherFilesAreNotJudged()
    {
        Assert.Null(Check(new byte[] { 0, 0, 0, 0x20, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6F, 0x6D }));
        Assert.Null(Check(new byte[] { 0x1A, 0x45 }));
        Assert.Null(MatroskaIndex.Seekable("/films/a.mp4"));
    }

    private static IReadOnlyList<long> Frames(params (double Fps, int Count)[] parts)
    {
        var times = new List<long>();
        var t = 0.0;
        foreach (var (fps, count) in parts)
        {
            for (var i = 0; i < count; i++)
            {
                // Whole milliseconds, as Matroska keeps them.
                times.Add((long)Math.Round(t));
                t += 1000.0 / fps;
            }
        }

        return times;
    }

    [Fact]
    public void MixedRatesAreNamedFromTheFrames()
    {
        var frames = Frames((23.976, 4_000), (29.97, 1_200), (23.976, 2_000));
        Assert.Equal(new[] { 23.976, 29.97 }, TimingFinder.Rates(frames));
        var video = new ProbedStream(0, "video", 0, 24.6, 29.97);
        var issue = Assert.Single(TimingFinder.Find(new[] { video }, frames.Select(t => new ProbedPacket(0, t, t, 42)).ToList()));
        Assert.Equal("variable-frame-rate", issue.Kind);
        Assert.Contains("switches between 23.976 and 29.97 fps", issue.Text, StringComparison.Ordinal);
    }

    [Fact]
    public void ASteadyRateIsOneRateEvenInWholeMilliseconds()
    {
        Assert.Equal(new[] { 23.976 }, TimingFinder.Rates(Frames((23.976, 5_000))));
        Assert.Equal(new[] { 25.0 }, TimingFinder.Rates(Frames((25, 3_000))));
        // A short stretch at another rate (under 5% of the frames) isn't named.
        Assert.Equal(new[] { 23.976 }, TimingFinder.Rates(Frames((23.976, 7_000), (29.97, 100))));
    }
}
