using System.Buffers.Binary;
using System.Text;
using Nitrate.Companion.Scanning;

namespace Nitrate.Companion.Subtitles;

/// <summary>One picture subtitle: when it shows, for how long (null: until the next), and its bytes as a decoder reads them.</summary>
public record PicturePacket(long StartMs, long? DurationMs, byte[] Data);

/// <summary>
/// A picture subtitle track (DVD's VobSub, DVB's) as the apps' players draw it with Media3's own
/// decoders: its codec, the decoder's set-up data (Matroska's CodecPrivate: a VobSub's .idx header
/// with its palette and size, a DVB stream's page ids) and each subtitle's bytes and times.
/// </summary>
/// <param name="Codec">"dvdsub" or "dvbsub".</param>
/// <param name="Init">The decoder's set-up data.</param>
/// <param name="Packets">The subtitles in time order.</param>
public record PicturePack(string Codec, byte[] Init, IReadOnlyList<PicturePacket> Packets)
{
    private static readonly byte[] Magic = "NSUB"u8.ToArray();

    /// <summary>
    /// The pack as the apps read it: "NSUB", version 1, the codec (length-prefixed UTF-8), the set-up
    /// data (int32 length, bytes), the count, then per subtitle its start (int64 ms), duration (int64
    /// ms, -1 when unknown), length (int32) and bytes; big-endian.
    /// </summary>
    public byte[] ToBytes()
    {
        using var out_ = new MemoryStream();
        var codec = Encoding.UTF8.GetBytes(Codec);
        out_.Write(Magic);
        out_.WriteByte(1);
        out_.WriteByte((byte)codec.Length);
        out_.Write(codec);
        WriteInt(out_, Init.Length);
        out_.Write(Init);
        WriteInt(out_, Packets.Count);
        Span<byte> eight = stackalloc byte[8];
        foreach (var p in Packets)
        {
            BinaryPrimitives.WriteInt64BigEndian(eight, p.StartMs);
            out_.Write(eight);
            BinaryPrimitives.WriteInt64BigEndian(eight, p.DurationMs ?? -1);
            out_.Write(eight);
            WriteInt(out_, p.Data.Length);
            out_.Write(p.Data);
        }

        return out_.ToArray();
    }

    private static void WriteInt(Stream s, int value)
    {
        Span<byte> four = stackalloc byte[4];
        BinaryPrimitives.WriteInt32BigEndian(four, value);
        s.Write(four);
    }

    /// <summary>
    /// The one subtitle track in a Matroska stream [mkv] (ffmpeg's <c>-c:s copy -f matroska</c> of
    /// it): its codec, CodecPrivate and every block, timed by the segment's timestamp scale.
    /// </summary>
    public static PicturePack FromMatroska(Stream mkv)
    {
        const uint segment = 0x18538067, info = 0x1549A966, timestampScale = 0x2AD7B1, tracks = 0x1654AE6B, trackEntry = 0xAE;
        const uint codecId = 0x86, codecPrivate = 0x63A2, cluster = 0x1F43B675, clusterTimestamp = 0xE7;
        const uint simpleBlock = 0xA3, blockGroup = 0xA0, block = 0xA1, blockDuration = 0x9B;
        if (Ebml.ReadId(mkv) != 0x1A45DFA3)
        {
            throw new InvalidDataException("not Matroska");
        }

        Skip(mkv, Ebml.ReadSize(mkv));
        if (Ebml.ReadId(mkv) != segment)
        {
            throw new InvalidDataException("no segment");
        }

        Ebml.ReadSize(mkv);
        var scaleNs = 1_000_000L;
        var codec = string.Empty;
        var init = Array.Empty<byte>();
        var packets = new List<PicturePacket>();
        long clusterTime = 0;
        while (true)
        {
            uint id;
            try
            {
                id = Ebml.ReadId(mkv);
            }
            catch (EndOfStreamException)
            {
                break;
            }

            var size = Ebml.ReadSize(mkv);
            switch (id)
            {
                case info:
                    foreach (var (childId, child) in Children(mkv, size))
                    {
                        if (childId == timestampScale)
                        {
                            scaleNs = (long)ToUnsigned(child);
                        }
                    }

                    break;
                case tracks:
                    foreach (var (childId, entry) in Children(mkv, size))
                    {
                        if (childId != trackEntry)
                        {
                            continue;
                        }

                        foreach (var (field, value) in Children(new MemoryStream(entry), entry.Length))
                        {
                            if (field == codecId)
                            {
                                codec = Encoding.ASCII.GetString(value).TrimEnd('\0');
                            }
                            else if (field == codecPrivate)
                            {
                                init = value;
                            }
                        }
                    }

                    break;
                case cluster:
                    // Entered: its children follow (its size may be unknown in a stream).
                    break;
                case clusterTimestamp:
                    clusterTime = (long)Ebml.ReadUnsigned(mkv, (int)(size ?? 0));
                    break;
                case simpleBlock:
                    packets.Add(Block(Ebml.ReadBytes(mkv, size ?? throw new InvalidDataException()), clusterTime, null, scaleNs));
                    break;
                case blockGroup:
                    byte[]? data = null;
                    long? duration = null;
                    foreach (var (childId, child) in Children(mkv, size))
                    {
                        if (childId == block)
                        {
                            data = child;
                        }
                        else if (childId == blockDuration)
                        {
                            duration = (long)ToUnsigned(child);
                        }
                    }

                    if (data != null)
                    {
                        packets.Add(Block(data, clusterTime, duration, scaleNs));
                    }

                    break;
                default:
                    Skip(mkv, size);
                    break;
            }
        }

        var name = codec switch
        {
            "S_VOBSUB" => "dvdsub",
            "S_DVBSUB" => "dvbsub",
            _ => throw new InvalidDataException("not a picture subtitle track (" + codec + ")"),
        };
        return new PicturePack(name, init, packets.Where(p => p.Data.Length > 0).OrderBy(p => p.StartMs).ToList());
    }

    /// <summary>A block's bytes after its track number, relative time and flags (subtitles aren't laced).</summary>
    private static PicturePacket Block(byte[] raw, long clusterTime, long? duration, long scaleNs)
    {
        using var s = new MemoryStream(raw);
        Ebml.ReadVint(s);
        var relative = (short)((s.ReadByte() << 8) | s.ReadByte());
        var flags = s.ReadByte();
        if ((flags & 0x06) != 0)
        {
            // Laced blocks aren't written for subtitles; one would be read wrong, so it's left out.
            return new PicturePacket(0, null, Array.Empty<byte>());
        }

        var data = raw.AsSpan((int)s.Position).ToArray();
        long Ms(long units) => units * scaleNs / 1_000_000;
        return new PicturePacket(Ms(clusterTime + relative), duration is { } d ? Ms(d) : null, data);
    }

    private static IEnumerable<(uint Id, byte[] Data)> Children(Stream stream, long? size)
    {
        var length = size ?? throw new InvalidDataException("unknown size");
        var end = stream.Position + length;
        var list = new List<(uint, byte[])>();
        while (stream.Position < end)
        {
            var id = Ebml.ReadId(stream);
            var childSize = Ebml.ReadSize(stream) ?? throw new InvalidDataException("unknown size");
            list.Add((id, Ebml.ReadBytes(stream, childSize)));
        }

        return list;
    }

    private static ulong ToUnsigned(byte[] bytes) => bytes.Aggregate(0UL, (v, b) => (v << 8) | b);

    private static void Skip(Stream stream, long? size)
    {
        var length = size ?? throw new InvalidDataException("unknown size");
        if (stream.CanSeek)
        {
            stream.Seek(length, SeekOrigin.Current);
        }
        else
        {
            Ebml.ReadBytes(stream, length);
        }
    }
}
