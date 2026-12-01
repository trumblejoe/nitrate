using System.Buffers.Binary;
using System.Text;
using Nitrate.Companion.Subtitles;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>DVD/DVB picture subtitles read out of ffmpeg's Matroska copy and packed for the apps.</summary>
public class PicturePackTests
{
    private static byte[] Element(uint id, byte[] content)
    {
        var idBytes = id > 0xFFFFFF ? new[] { (byte)(id >> 24), (byte)(id >> 16), (byte)(id >> 8), (byte)id }
            : id > 0xFFFF ? new[] { (byte)(id >> 16), (byte)(id >> 8), (byte)id }
            : id > 0xFF ? new[] { (byte)(id >> 8), (byte)id }
            : new[] { (byte)id };
        var size = new byte[] { 0x01 }.Concat(Enumerable.Range(0, 7).Select(i => (byte)((long)content.Length >> (48 - (8 * i))))).ToArray();
        return idBytes.Concat(size).Concat(content).ToArray();
    }

    private static byte[] Uint(uint id, long value) =>
        Element(id, Enumerable.Range(0, 8).Select(i => (byte)(value >> (56 - (8 * i)))).ToArray());

    private static byte[] Block(short relative, params byte[] data) =>
        new byte[] { 0x81, (byte)(relative >> 8), (byte)relative, 0x00 }.Concat(data).ToArray();

    private static byte[] File(string codec, byte[] init, params byte[][] clusters)
    {
        var header = Element(0x1A45DFA3, Element(0x4282, "matroska"u8.ToArray()));
        var info = Element(0x1549A966, Uint(0x2AD7B1, 1_000_000));
        var track = Element(0x1654AE6B, Element(0xAE, Uint(0xD7, 1).Concat(Element(0x86, Encoding.ASCII.GetBytes(codec))).Concat(Element(0x63A2, init)).ToArray()));
        var segment = Element(0x18538067, info.Concat(track).Concat(clusters.SelectMany(c => c)).ToArray());
        return header.Concat(segment).ToArray();
    }

    [Fact]
    public void VobSubBlocksAreReadWithTheirTimesAndDurations()
    {
        var idx = "size: 720x480\npalette: 000000, ffffff\n"u8.ToArray();
        var cluster1 = Element(0x1F43B675, Uint(0xE7, 10_000)
            .Concat(Element(0xA0, Element(0xA1, Block(500, 1, 2, 3)).Concat(Uint(0x9B, 2_000)).ToArray()))
            .Concat(Element(0xA3, Block(-200, 4, 5)))
            .ToArray());
        var cluster2 = Element(0x1F43B675, Uint(0xE7, 60_000).Concat(Element(0xA3, Block(0, 6))).ToArray());
        var pack = PicturePack.FromMatroska(new MemoryStream(File("S_VOBSUB", idx, cluster1, cluster2)));

        Assert.Equal("dvdsub", pack.Codec);
        Assert.Equal(idx, pack.Init);
        Assert.Equal(new long[] { 9_800, 10_500, 60_000 }, pack.Packets.Select(p => p.StartMs));
        Assert.Equal(new long?[] { null, 2_000, null }, pack.Packets.Select(p => p.DurationMs));
        Assert.Equal(new byte[] { 1, 2, 3 }, pack.Packets[1].Data);
    }

    [Fact]
    public void DvbIsNamedAndOtherTracksAreRefused()
    {
        var cluster = Element(0x1F43B675, Uint(0xE7, 0).Concat(Element(0xA3, Block(0, 9))).ToArray());
        Assert.Equal("dvbsub", PicturePack.FromMatroska(new MemoryStream(File("S_DVBSUB", new byte[] { 0, 1, 0, 1, 0 }, cluster))).Codec);
        Assert.Throws<InvalidDataException>(() => PicturePack.FromMatroska(new MemoryStream(File("S_TEXT/UTF8", Array.Empty<byte>(), cluster))));
    }

    [Fact]
    public void ThePackIsWrittenAsTheAppsReadIt()
    {
        var bytes = new PicturePack("dvdsub", new byte[] { 7, 7 }, new[] { new PicturePacket(1_500, null, new byte[] { 1 }), new PicturePacket(4_000, 900, new byte[] { 2, 3 }) }).ToBytes();
        var s = bytes.AsSpan();
        Assert.Equal("NSUB", Encoding.ASCII.GetString(s[..4]));
        Assert.Equal(1, s[4]);
        Assert.Equal(6, s[5]);
        Assert.Equal("dvdsub", Encoding.ASCII.GetString(s.Slice(6, 6)));
        Assert.Equal(2, BinaryPrimitives.ReadInt32BigEndian(s.Slice(12, 4)));
        Assert.Equal(2, BinaryPrimitives.ReadInt32BigEndian(s.Slice(18, 4)));
        Assert.Equal(1_500, BinaryPrimitives.ReadInt64BigEndian(s.Slice(22, 8)));
        Assert.Equal(-1, BinaryPrimitives.ReadInt64BigEndian(s.Slice(30, 8)));
        Assert.Equal(bytes.Length, 22 + (8 + 8 + 4 + 1) + (8 + 8 + 4 + 2));
    }
}
