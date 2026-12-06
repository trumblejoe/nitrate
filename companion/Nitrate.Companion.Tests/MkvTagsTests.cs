using Nitrate.Companion.TrackFixes;
using Xunit;

namespace Nitrate.Companion.Tests;

public class MkvTagsTests
{
    private static byte[] E(uint id, params byte[][] parts) => MkvTags.Element(id, parts.SelectMany(p => p).ToArray());

    private static byte[] U(uint id, byte v) => MkvTags.Element(id, new[] { v });

    private static byte[] Text(uint id, string s) => MkvTags.Element(id, System.Text.Encoding.ASCII.GetBytes(s));

    /// <summary>Video, English audio, an English full subtitle tagged forced, an English signs track with no forced tag.</summary>
    private static byte[] Track(byte number, byte type, string? language, byte? isDefault, byte? forced, bool crc = false)
    {
        var parts = new List<byte[]> { U(0xD7, number), U(0x83, type) };
        if (language != null)
        {
            parts.Add(Text(0x22B59C, language));
        }

        if (isDefault is { } d)
        {
            parts.Add(U(0x88, d));
        }

        if (forced is { } f)
        {
            parts.Add(MkvTags.Element(0x55AA, new[] { f }));
        }

        if (crc)
        {
            parts.Add(MkvTags.Element(0xBF, new byte[4]));
        }

        return E(0xAE, parts.ToArray());
    }

    private static byte[] File(long voidAfterTracks, bool crc = false)
    {
        var tracks = E(
            0x1654AE6B,
            Track(1, 1, "und", 1, null),
            Track(2, 2, "eng", 1, null),
            Track(3, 0x11, "eng", 0, 1, crc),
            Track(4, 0x11, "eng", 0, null));
        var body = new List<byte[]> { E(0x1549A966, U(0x2AD7B1, 1)), tracks };
        if (voidAfterTracks > 0)
        {
            body.Add(MkvTags.VoidOf(voidAfterTracks));
        }

        body.Add(E(0x1F43B675, U(0xE7, 0), new byte[64]));
        return E(0x1A45DFA3, U(0x4286, 1)).Concat(E(0x18538067, body.ToArray())).ToArray();
    }

    private static int ClusterAt(byte[] bytes)
    {
        for (var i = 0; i < bytes.Length - 3; i++)
        {
            if (bytes[i] == 0x1F && bytes[i + 1] == 0x43 && bytes[i + 2] == 0xB6 && bytes[i + 3] == 0x75)
            {
                return i;
            }
        }

        return -1;
    }

    [Fact]
    public void TracksAndTheirTagsAreRead()
    {
        var tracks = MkvTags.Read(new MemoryStream(File(0)));
        Assert.Equal(4, tracks.Count);
        Assert.Equal(new MkvTrack(2, 17, "eng", false, true), tracks[2]);
        // Absent tags read as Matroska's defaults.
        Assert.False(tracks[3].Forced);
        Assert.True(tracks[0].Default);
    }

    [Fact]
    public void ATagAlreadyWrittenIsChangedWhereItStands()
    {
        var original = File(0);
        var stream = new MemoryStream(original.ToArray());
        var before = MkvTags.Apply(stream, new[] { new MkvTagChange(2, null, false) });
        Assert.True(before[2].Forced);
        var after = stream.ToArray();
        Assert.Equal(original.Length, after.Length);
        Assert.False(MkvTags.Read(new MemoryStream(after))[2].Forced);
        // Exactly one byte differs.
        Assert.Equal(1, original.Zip(after).Count(p => p.First != p.Second));
    }

    [Fact]
    public void ANewTagTakesTheRoomOfThePaddingAndNothingAfterItMoves()
    {
        var original = File(voidAfterTracks: 32);
        var stream = new MemoryStream(original.ToArray());
        MkvTags.Apply(stream, new[] { new MkvTagChange(3, null, true), new MkvTagChange(1, false, null) });
        var after = stream.ToArray();
        Assert.Equal(original.Length, after.Length);
        Assert.Equal(ClusterAt(original), ClusterAt(after));
        Assert.Equal(original[ClusterAt(original)..], after[ClusterAt(after)..]);
        var tracks = MkvTags.Read(new MemoryStream(after));
        Assert.True(tracks[3].Forced);
        Assert.False(tracks[1].Default);
        Assert.True(tracks[2].Forced);
    }

    [Fact]
    public void WithoutRoomOrWithAChecksumTheFileIsLeftAsItIs()
    {
        var noRoom = File(0);
        var stream = new MemoryStream(noRoom.ToArray());
        var e = Assert.Throws<MkvTagException>(() => MkvTags.Apply(stream, new[] { new MkvTagChange(3, null, true) }));
        Assert.Contains("no spare room", e.Message, StringComparison.Ordinal);
        Assert.Equal(noRoom, stream.ToArray());

        var withCrc = File(32, crc: true);
        var crcStream = new MemoryStream(withCrc.ToArray());
        Assert.Throws<MkvTagException>(() => MkvTags.Apply(crcStream, new[] { new MkvTagChange(2, null, false) }));
        Assert.Equal(withCrc, crcStream.ToArray());
    }

    [Fact]
    public void AFileThatIsNotMatroskaIsRefused()
    {
        Assert.Throws<MkvTagException>(() => MkvTags.Read(new MemoryStream(new byte[] { 0, 0, 0, 0x18, 0x66, 0x74, 0x79, 0x70 })));
    }

    [Fact]
    public void VoidsAreTheSizeAsked()
    {
        foreach (var n in new[] { 2, 3, 100, 127, 128, 129, 20000 })
        {
            Assert.Equal(n, MkvTags.VoidOf(n).Length);
        }
    }
}
