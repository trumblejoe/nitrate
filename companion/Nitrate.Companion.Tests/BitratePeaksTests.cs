using Nitrate.Companion.Timing;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>How fast files send their data: Matroska from its cluster sizes, others from packets.</summary>
public class BitratePeaksTests
{
    private static byte[] Element(uint id, byte[] content, bool unknownSize = false)
    {
        var idBytes = id > 0xFFFFFF ? new[] { (byte)(id >> 24), (byte)(id >> 16), (byte)(id >> 8), (byte)id }
            : id > 0xFFFF ? new[] { (byte)(id >> 16), (byte)(id >> 8), (byte)id }
            : id > 0xFF ? new[] { (byte)(id >> 8), (byte)id }
            : new[] { (byte)id };
        var size = unknownSize
            ? new byte[] { 0x01, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF }
            : new byte[] { 0x01 }.Concat(Enumerable.Range(0, 7).Select(i => (byte)((long)content.Length >> (48 - (8 * i))))).ToArray();
        return idBytes.Concat(size).Concat(content).ToArray();
    }

    private static byte[] Uint(uint id, long value) =>
        Element(id, Enumerable.Range(0, 8).Select(i => (byte)(value >> (56 - (8 * i)))).ToArray());

    /// <summary>A cluster at [ms] whose blocks hold [bytes] in all.</summary>
    private static byte[] Cluster(long ms, int bytes, bool unknownSize = false) =>
        Element(0x1F43B675, Uint(0xE7, ms).Concat(Element(0xA3, new byte[bytes])).ToArray(), unknownSize);

    private static BitratePeaks? Read(params byte[][] clusters)
    {
        var header = Element(0x1A45DFA3, Element(0x4282, "matroska"u8.ToArray()));
        var info = Element(0x1549A966, Uint(0x2AD7B1, 1_000_000));
        var file = header.Concat(Element(0x18538067, info.Concat(clusters.SelectMany(c => c)).ToArray(), unknownSize: true)).ToArray();
        return BitrateReader.FromMatroska(new MemoryStream(file));
    }

    [Fact]
    public void ABurstAboveTheAverageIsFoundFromClusterSizes()
    {
        // Two minutes at about 1 MB/s (8 Mbps) with 20 seconds at 3 MB/s in the middle.
        var clusters = Enumerable.Range(0, 120).Select(s => Cluster(s * 1000L, s is >= 50 and < 70 ? 3_000_000 : 1_000_000)).ToArray();
        var peaks = Read(clusters)!;
        Assert.Equal("clusters", peaks.Source);
        Assert.InRange(peaks.PeakBps[10], 23_900_000, 24_200_000);
        // 30 s holding the 20 s burst: (20 × 3 + 10 × 1) MB over 30 s.
        Assert.InRange(peaks.PeakBps[30], 18_600_000, 18_800_000);
        Assert.InRange(peaks.AverageBps, 10_600_000, 10_800_000);
        Assert.True(peaks.PeakBps.ContainsKey(120));
    }

    [Fact]
    public void ClustersOfUnknownSizeAreFollowedToo()
    {
        var clusters = Enumerable.Range(0, 30).Select(s => Cluster(s * 1000L, 500_000, unknownSize: true)).ToArray();
        var peaks = Read(clusters)!;
        Assert.InRange(peaks.PeakBps[10], 3_990_000, 4_100_000);
        // Shorter than a minute: no 60 s or 120 s peak.
        Assert.False(peaks.PeakBps.ContainsKey(60));
    }

    [Fact]
    public void OtherFilesAreReadFromPackets()
    {
        Assert.Null(BitrateReader.FromMatroska(new MemoryStream(new byte[] { 0, 0, 0, 0x20, 0x66, 0x74, 0x79, 0x70 })));
        Assert.Equal((12.5, 4000L), BitrateReader.ParsePacket("12.480000,12.500000,4000"));
        Assert.Equal((3.0, 10L), BitrateReader.ParsePacket("3.000000,N/A,10"));
        Assert.Null(BitrateReader.ParsePacket("N/A,N/A,10"));
        var packets = Enumerable.Range(0, 24 * 40).Select(i => (i / 24.0, i / 24 is >= 10 and < 20 ? 100_000L : 20_000L));
        var peaks = BitrateReader.FromPackets(packets)!;
        Assert.Equal("packets", peaks.Source);
        Assert.Equal(24 * 100_000L * 8, peaks.PeakBps[10]);
    }

    [Fact]
    public void PeaksAreKeptWithTheTimingResult()
    {
        var path = Path.Combine(Path.GetTempPath(), "nitrate-peaks-" + Guid.NewGuid().ToString("N") + ".db");
        try
        {
            var id = Guid.NewGuid();
            using (var db = new Nitrate.Companion.Storage.CompanionDb(path))
            {
                new TimingStore(db).Put(id, new TimingResult("a|1", Array.Empty<TimingIssue>(), DateTimeOffset.UtcNow, TimingResult.CurrentFormat, new BitratePeaks(60_000_000, new Dictionary<int, long> { [10] = 110_000_000, [60] = 80_000_000 }, "clusters")));
            }

            using var again = new Nitrate.Companion.Storage.CompanionDb(path);
            var peaks = new TimingStore(again).Get(id)!.Peaks!;
            Assert.Equal(110_000_000, peaks.PeakBps[10]);
            Assert.Equal(60_000_000, peaks.AverageBps);
        }
        finally
        {
            File.Delete(path);
        }
    }
}
