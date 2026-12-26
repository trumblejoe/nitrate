using System.Buffers.Binary;
using System.Security.Cryptography;
using Nitrate.Companion.TrackFixes;

namespace Nitrate.Companion.Unwanted;

/// <summary>
/// Copies a Matroska file without some of its tracks. Nothing is converted, demuxed or timed anew:
/// every block of the tracks that stay, their entries in the track list, the chapters, the fonts and
/// the file's own details are copied byte for byte. Only what says where things are (the index and
/// the list of parts) is written again, and tags and index entries of the removed tracks are left
/// out. Anything met that isn't plainly understood stops it, so a file is never half guessed at.
/// </summary>
public static class MkvStrip
{
    private const uint EbmlHeader = 0x1A45DFA3;
    private const uint Segment = 0x18538067;
    private const uint SeekHead = 0x114D9B74;
    private const uint Seek = 0x4DBB;
    private const uint SeekId = 0x53AB;
    private const uint SeekPosition = 0x53AC;
    private const uint Info = 0x1549A966;
    private const uint Tracks = 0x1654AE6B;
    private const uint TrackEntry = 0xAE;
    private const uint TrackNumber = 0xD7;
    private const uint TrackUid = 0x73C5;
    private const uint TrackOperation = 0xE2;
    private const uint Chapters = 0x1043A770;
    private const uint Attachments = 0x1941A469;
    private const uint Tags = 0x1254C367;
    private const uint Tag = 0x7373;
    private const uint Targets = 0x63C0;
    private const uint TagTrackUid = 0x63C5;
    private const uint Cues = 0x1C53BB6B;
    private const uint CuePoint = 0xBB;
    private const uint CueTrackPositions = 0xB7;
    private const uint CueTrack = 0xF7;
    private const uint CueClusterPosition = 0xF1;
    private const uint CueRelativePosition = 0xF0;
    private const uint CueBlockNumber = 0x5378;
    private const uint CueCodecState = 0xEA;
    private const uint CueReference = 0xDB;
    private const uint Cluster = 0x1F43B675;
    private const uint ClusterTimestamp = 0xE7;
    private const uint ClusterPosition = 0xA7;
    private const uint ClusterPrevSize = 0xAB;
    private const uint SilentTracks = 0x5854;
    private const uint SimpleBlock = 0xA3;
    private const uint BlockGroup = 0xA0;
    private const uint Block = 0xA1;
    private const uint Void = 0xEC;
    private const uint Crc32 = 0xBF;

    /// <summary>The most one part other than attachments may hold, read into memory whole.</summary>
    private const long LargestPart = 512L * 1024 * 1024;

    /// <summary>An element inside bytes already read: where it starts, where its data does and where it ends.</summary>
    private readonly record struct Piece(uint Id, int Start, int Data, int End);

    /// <summary>An element of the file.</summary>
    private readonly record struct Part(uint Id, long Start, long Data, long End);

    /// <summary>What is known of a file before copying it.</summary>
    private sealed record Layout(long SegmentData, IReadOnlyList<Part> Head, IReadOnlyList<Part> Parts, HashSet<ulong> GoneNumbers, HashSet<ulong> KeptNumbers, HashSet<ulong> GoneUids);

    /// <summary>
    /// Writes [source] to [output] without the tracks at places [remove] in its track list, and gives
    /// a digest of everything that stayed, which <see cref="Digest"/> of the copy must equal. What was
    /// taken over unchanged is added to [copied], in order.
    /// </summary>
    public static string Write(Stream source, Stream output, IReadOnlyCollection<int> remove, CancellationToken cancellationToken, Action<double>? progress = null, List<CopiedRun>? copied = null)
    {
        if (remove.Count == 0)
        {
            throw Odd();
        }

        var layout = Read(source, remove);
        using var kept = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
        void Took(long was, long now, long length)
        {
            if (copied != null)
            {
                RemovedTracks.Add(copied, new CopiedRun(was, now, length));
            }
        }

        void Whole(Part part, IncrementalHash? into)
        {
            Took(part.Start, output.Position, part.End - part.Start);
            Copy(source, output, part, into, cancellationToken);
        }

        foreach (var part in layout.Head)
        {
            Whole(part, kept);
        }

        output.Write([0x18, 0x53, 0x80, 0x67, 0x01, 0, 0, 0, 0, 0, 0, 0]);
        var segmentData = output.Position;

        // Where each part went, by where it was (both from the segment's start); blocks the index points at likewise.
        var moved = new Dictionary<long, long>();
        var pointed = new Dictionary<long, HashSet<long>>();
        var points = new Dictionary<long, List<IndexPoint>>();
        foreach (var part in layout.Parts.Where(p => p.Id == Cues))
        {
            var read = ReadCues(Load(source, part), layout);
            points[part.Start] = read;
            foreach (var entry in read.SelectMany(p => p.Entries))
            {
                (pointed.TryGetValue(entry.Cluster, out var set) ? set : pointed[entry.Cluster] = []).Add(entry.Relative ?? -1);
            }
        }

        var blocks = new Dictionary<(long Cluster, long Relative), long>();
        var later = new List<Action>();
        foreach (var part in layout.Parts)
        {
            cancellationToken.ThrowIfCancellationRequested();
            var was = part.Start - layout.SegmentData;
            var now = output.Position - segmentData;
            switch (part.Id)
            {
                case Crc32:
                    // Of the whole segment as it was.
                    break;
                case SeekHead:
                {
                    moved[was] = now;
                    var seeks = ReadSeeks(Load(source, part));
                    var at = output.Position;
                    var made = SeekBytes(seeks, _ => 0);
                    output.Write(made);
                    later.Add(() =>
                    {
                        output.Position = at;
                        var real = SeekBytes(seeks, p => moved.TryGetValue(p, out var to) ? to : throw Odd());
                        output.Write(real.Length == made.Length ? real : throw Odd());
                    });
                    break;
                }

                case Tracks:
                {
                    moved[was] = now;
                    var data = Load(source, part);
                    var entries = Pieces(data, 0, data.Length).Where(p => p.Id != Crc32).ToList();
                    var place = -1;
                    using var body = new MemoryStream();
                    foreach (var entry in entries)
                    {
                        if (entry.Id == TrackEntry && remove.Contains(++place))
                        {
                            continue;
                        }

                        var raw = data.AsSpan(entry.Start, entry.End - entry.Start);
                        body.Write(raw);
                        if (entry.Id == TrackEntry)
                        {
                            kept.AppendData(raw);
                        }
                    }

                    output.Write(MkvTags.Element(Tracks, body.ToArray()));
                    break;
                }

                case Tags:
                {
                    var data = Load(source, part);
                    using var body = new MemoryStream();
                    foreach (var tag in Pieces(data, 0, data.Length).Where(p => p.Id != Crc32))
                    {
                        if (tag.Id != Tag || !OnlyOfGone(data, tag, layout.GoneUids))
                        {
                            body.Write(data, tag.Start, tag.End - tag.Start);
                        }
                    }

                    moved[was] = now;
                    output.Write(MkvTags.Element(Tags, body.ToArray()));
                    break;
                }

                case Cues:
                {
                    moved[was] = now;
                    var entries = points[part.Start];
                    var at = output.Position;
                    var made = CueBytes(entries, _ => 0, (_, _) => 0);
                    output.Write(made);
                    later.Add(() =>
                    {
                        output.Position = at;
                        var real = CueBytes(entries, c => moved.TryGetValue(c, out var to) ? to : throw Odd(), (c, r) => blocks.TryGetValue((c, r), out var to) ? to : null);
                        output.Write(real.Length == made.Length ? real : throw Odd());
                    });
                    break;
                }

                case Cluster:
                {
                    var data = Load(source, part);
                    var wanted = pointed.GetValueOrDefault(was);
                    using var body = new MemoryStream(data.Length);
                    foreach (var piece in Pieces(data, 0, data.Length))
                    {
                        if (piece.Id is Void or Crc32 or ClusterPosition or ClusterPrevSize or SilentTracks)
                        {
                            continue;
                        }

                        if (piece.Id is SimpleBlock or BlockGroup)
                        {
                            if (IsGone(data, piece, layout))
                            {
                                continue;
                            }

                            if (wanted?.Contains(piece.Start) == true)
                            {
                                blocks[(was, piece.Start)] = body.Position;
                            }
                        }
                        else if (piece.Id != ClusterTimestamp)
                        {
                            throw Odd();
                        }

                        var raw = data.AsSpan(piece.Start, piece.End - piece.Start);
                        Took(part.Data + piece.Start, output.Position + ElementHead + body.Position, raw.Length);
                        body.Write(raw);
                        kept.AppendData(raw);
                    }

                    moved[was] = now;
                    WriteElement(output, Cluster, body);
                    break;
                }

                default:
                    moved[was] = now;
                    Whole(part, part.Id == Void ? null : kept);
                    break;
            }

            progress?.Invoke((double)part.End / source.Length);
        }

        var end = output.Position;
        foreach (var fill in later)
        {
            fill();
        }

        var size = new byte[8];
        BinaryPrimitives.WriteInt64BigEndian(size, end - segmentData);
        size[0] = 0x01;
        output.Position = segmentData - 8;
        output.Write(size);
        output.Position = end;
        return Convert.ToHexString(kept.GetHashAndReset());
    }

    /// <summary>A digest of everything in [file] a copy must hold unchanged: track entries, blocks with their clusters' times, chapters, fonts and details.</summary>
    public static string Digest(Stream file, CancellationToken cancellationToken, Action<double>? progress = null)
    {
        var layout = Read(file, []);
        using var kept = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
        foreach (var part in layout.Head)
        {
            Copy(file, null, part, kept, cancellationToken);
        }

        foreach (var part in layout.Parts)
        {
            cancellationToken.ThrowIfCancellationRequested();
            switch (part.Id)
            {
                case Crc32 or SeekHead or Tags or Cues or Void:
                    break;
                case Tracks or Cluster:
                {
                    var data = Load(file, part);
                    foreach (var piece in Pieces(data, 0, data.Length).Where(p => p.Id is TrackEntry or ClusterTimestamp or SimpleBlock or BlockGroup))
                    {
                        kept.AppendData(data.AsSpan(piece.Start, piece.End - piece.Start));
                    }

                    break;
                }

                default:
                    Copy(file, null, part, kept, cancellationToken);
                    break;
            }

            progress?.Invoke((double)part.End / file.Length);
        }

        // The index and the list of parts must lead somewhere.
        var starts = layout.Parts.ToDictionary(p => p.Start - layout.SegmentData, p => p.Id);
        foreach (var part in layout.Parts)
        {
            var sound = part.Id switch
            {
                SeekHead => ReadSeeks(Load(file, part)).All(s => starts.TryGetValue(s.Position, out var id) && id == IdOf(s.Id)),
                Cues => ReadCues(Load(file, part), layout).SelectMany(p => p.Entries).All(e => starts.TryGetValue(e.Cluster, out var id) && id == Cluster),
                _ => true,
            };
            if (!sound)
            {
                throw Odd();
            }
        }

        return Convert.ToHexString(kept.GetHashAndReset());
    }

    private static MkvTagException Odd() =>
        new(Said.It("mkv_unusual_layout", "The file is laid out in an unusual way, or is damaged, so it is left alone."));

    private static uint IdOf(byte[] id) => id.Aggregate(0u, (all, b) => (all << 8) | b);

    /// <summary>The file's parts, each checked to follow the last to the very end, and its tracks' numbers.</summary>
    private static Layout Read(Stream file, IReadOnlyCollection<int> remove)
    {
        var head = new List<Part>();
        long at = 0;
        Part segment;
        while (true)
        {
            var part = Next(file, at, file.Length, out var open);
            if (part.Id == Segment)
            {
                segment = open ? part with { End = file.Length } : part;
                break;
            }

            if (part.Id is not (EbmlHeader or Void) || open)
            {
                throw Odd();
            }

            head.Add(part);
            at = part.End;
        }

        if (segment.End != file.Length || head.Count == 0)
        {
            throw Odd();
        }

        var parts = new List<Part>();
        for (at = segment.Data; at < segment.End;)
        {
            var part = Next(file, at, segment.End, out var open);
            if (open || part.Id is not (SeekHead or Info or Tracks or Chapters or Attachments or Tags or Cues or Cluster or Void or Crc32))
            {
                throw Odd();
            }

            parts.Add(part);
            at = part.End;
        }

        if (parts.Count(p => p.Id == Tracks) != 1 || parts.Count(p => p.Id == Info) != 1 || parts.All(p => p.Id != Cluster))
        {
            throw Odd();
        }

        var data = Load(file, parts.Single(p => p.Id == Tracks));
        var entries = Pieces(data, 0, data.Length).Where(p => p.Id == TrackEntry).ToList();
        HashSet<ulong> gone = [], stay = [], uids = [];
        for (var i = 0; i < entries.Count; i++)
        {
            var children = Pieces(data, entries[i].Data, entries[i].End).ToList();
            var number = Number(data, children.Single(c => c.Id == TrackNumber));
            if (!(remove.Contains(i) ? gone : stay).Add(number) || children.Any(c => c.Id == TrackOperation))
            {
                throw Odd();
            }

            if (remove.Contains(i) && children.Where(c => c.Id == TrackUid).ToList() is [var uid])
            {
                uids.Add(Number(data, uid));
            }
        }

        if (gone.Overlaps(stay) || gone.Count != remove.Count || stay.Count == 0)
        {
            throw Odd();
        }

        return new Layout(segment.Data, head, parts, gone, stay, uids);
    }

    private static Part Next(Stream file, long at, long limit, out bool open)
    {
        Span<byte> bytes = stackalloc byte[12];
        file.Position = at;
        var got = file.ReadAtLeast(bytes, bytes.Length, throwOnEndOfStream: false);
        var used = 0;
        var id = ReadId(bytes[..got], ref used);
        var size = ReadSize(bytes[..got], ref used);
        open = size == null;
        var part = new Part(id, at, at + used, at + used + (size ?? 0));
        return part.End <= limit ? part : throw Odd();
    }

    /// <summary>The elements in [data] from [from] to [to], which must fill it exactly.</summary>
    private static List<Piece> Pieces(byte[] data, int from, int to)
    {
        var all = new List<Piece>();
        while (from < to)
        {
            var at = from;
            var id = ReadId(data.AsSpan(0, to), ref at);
            var size = ReadSize(data.AsSpan(0, to), ref at) ?? throw Odd();
            if (size > to - at)
            {
                throw Odd();
            }

            all.Add(new Piece(id, from, at, at + (int)size));
            from = at + (int)size;
        }

        return all;
    }

    private static uint ReadId(ReadOnlySpan<byte> data, ref int at)
    {
        var length = at < data.Length ? System.Numerics.BitOperations.LeadingZeroCount((uint)data[at] << 24) + 1 : 9;
        if (length > 4 || at + length > data.Length)
        {
            throw Odd();
        }

        uint id = 0;
        for (var i = 0; i < length; i++)
        {
            id = (id << 8) | data[at++];
        }

        return id;
    }

    /// <summary>A size or track number; null when all ones (an unknown size).</summary>
    private static long? ReadSize(ReadOnlySpan<byte> data, ref int at)
    {
        var length = at < data.Length ? System.Numerics.BitOperations.LeadingZeroCount((uint)data[at] << 24) + 1 : 9;
        if (length > 8 || at + length > data.Length)
        {
            throw Odd();
        }

        long value = data[at++] & (0xFF >> length);
        for (var i = 1; i < length; i++)
        {
            value = (value << 8) | data[at++];
        }

        return value == (1L << (7 * length)) - 1 ? null : value;
    }

    private static ulong Number(byte[] data, Piece piece)
    {
        if (piece.End - piece.Data > 8)
        {
            throw Odd();
        }

        ulong value = 0;
        for (var i = piece.Data; i < piece.End; i++)
        {
            value = (value << 8) | data[i];
        }

        return value;
    }

    private static byte[] Load(Stream file, Part part)
    {
        if (part.End - part.Data > LargestPart)
        {
            throw Odd();
        }

        var data = new byte[part.End - part.Data];
        file.Position = part.Data;
        file.ReadExactly(data);
        return data;
    }

    private static void Copy(Stream file, Stream? output, Part part, IncrementalHash? kept, CancellationToken cancellationToken)
    {
        file.Position = part.Start;
        var buffer = new byte[1024 * 1024];
        for (var left = part.End - part.Start; left > 0;)
        {
            cancellationToken.ThrowIfCancellationRequested();
            var bytes = buffer.AsSpan(0, (int)Math.Min(left, buffer.Length));
            file.ReadExactly(bytes);
            output?.Write(bytes);
            kept?.AppendData(bytes);
            left -= bytes.Length;
        }
    }

    /// <summary>Whether a block is one of a track that goes; one of no track the file lists is refused.</summary>
    private static bool IsGone(byte[] data, Piece piece, Layout layout)
    {
        var at = piece.Data;
        if (piece.Id == BlockGroup)
        {
            at = Pieces(data, piece.Data, piece.End).Where(p => p.Id == Block).ToList() is [var block] ? block.Data : throw Odd();
        }

        var number = (ulong)(ReadSize(data.AsSpan(0, piece.End), ref at) ?? throw Odd());
        return layout.GoneNumbers.Contains(number) || (layout.KeptNumbers.Contains(number) ? false : throw Odd());
    }

    /// <summary>Whether a tag is only about tracks that go.</summary>
    private static bool OnlyOfGone(byte[] data, Piece tag, HashSet<ulong> gone)
    {
        var uids = Pieces(data, tag.Data, tag.End).Where(p => p.Id == Targets).SelectMany(t => Pieces(data, t.Data, t.End)).Where(p => p.Id == TagTrackUid).Select(p => Number(data, p)).ToList();
        return uids.Count > 0 && uids.All(gone.Contains);
    }

    private static List<(byte[] Id, long Position)> ReadSeeks(byte[] data) =>
        Pieces(data, 0, data.Length).Where(p => p.Id == Seek).Select(seek =>
        {
            var children = Pieces(data, seek.Data, seek.End);
            var id = children.Single(c => c.Id == SeekId);
            return (data[id.Data..id.End], (long)Number(data, children.Single(c => c.Id == SeekPosition)));
        }).ToList();

    private static byte[] SeekBytes(IReadOnlyList<(byte[] Id, long Position)> seeks, Func<long, long> to) =>
        MkvTags.Element(SeekHead, seeks.SelectMany(s => MkvTags.Element(Seek, [.. MkvTags.Element(SeekId, s.Id), .. MkvTags.Element(SeekPosition, Eight(to(s.Position)))])).ToArray());

    private static byte[] Eight(long value)
    {
        var bytes = new byte[8];
        BinaryPrimitives.WriteInt64BigEndian(bytes, value);
        return bytes;
    }

    /// <summary>One moment of the index: what else it says, and where each kept track is then.</summary>
    private sealed record IndexPoint(byte[] Rest, IReadOnlyList<IndexEntry> Entries);

    /// <summary>A track's place in the index: its cluster, the block's place in it, and what else it says.</summary>
    private sealed record IndexEntry(long Cluster, long? Relative, byte[] Rest);

    private static List<IndexPoint> ReadCues(byte[] data, Layout layout)
    {
        var all = new List<IndexPoint>();
        foreach (var point in Pieces(data, 0, data.Length).Where(p => p.Id == CuePoint))
        {
            var children = Pieces(data, point.Data, point.End);
            var entries = new List<IndexEntry>();
            foreach (var place in children.Where(c => c.Id == CueTrackPositions))
            {
                var inside = Pieces(data, place.Data, place.End);
                if (layout.GoneNumbers.Contains(Number(data, inside.Single(c => c.Id == CueTrack))))
                {
                    continue;
                }

                if (inside.Any(c => c.Id == CueReference || (c.Id == CueCodecState && Number(data, c) != 0)))
                {
                    throw Odd();
                }

                // A block's number in its cluster is optional, and changes as others go: left out.
                var rest = inside.Where(c => c.Id is not (CueClusterPosition or CueRelativePosition or CueBlockNumber or CueCodecState or Crc32 or Void)).SelectMany(c => data[c.Start..c.End]).ToArray();
                var relative = inside.Where(c => c.Id == CueRelativePosition).Select(c => (long?)(long)Number(data, c)).FirstOrDefault();
                entries.Add(new IndexEntry((long)Number(data, inside.Single(c => c.Id == CueClusterPosition)), relative, rest));
            }

            if (entries.Count > 0)
            {
                all.Add(new IndexPoint(children.Where(c => c.Id is not (CueTrackPositions or Crc32 or Void)).SelectMany(c => data[c.Start..c.End]).ToArray(), entries));
            }
        }

        return all;
    }

    private static byte[] CueBytes(IReadOnlyList<IndexPoint> points, Func<long, long> cluster, Func<long, long, long?> block)
    {
        using var body = new MemoryStream();
        foreach (var point in points)
        {
            using var inside = new MemoryStream();
            inside.Write(point.Rest);
            foreach (var e in point.Entries)
            {
                // A place that led to no block is left out (it is only a shortcut), its room kept.
                byte[] relative = e.Relative is not { } r ? [] : block(e.Cluster, r) is { } to ? MkvTags.Element(CueRelativePosition, Eight(to)) : MkvTags.VoidOf(10);
                inside.Write(MkvTags.Element(CueTrackPositions, [.. e.Rest, .. MkvTags.Element(CueClusterPosition, Eight(cluster(e.Cluster))), .. relative]));
            }

            body.Write(MkvTags.Element(CuePoint, inside.ToArray()));
        }

        return MkvTags.Element(Cues, body.ToArray());
    }

    /// <summary>What <see cref="WriteElement"/> writes before the data: a four-byte id and an eight-byte size.</summary>
    private const int ElementHead = 12;

    private static void WriteElement(Stream output, uint id, MemoryStream body)
    {
        output.Write([(byte)(id >> 24), (byte)(id >> 16), (byte)(id >> 8), (byte)id]);
        var size = Eight(body.Length);
        size[0] = 0x01;
        output.Write(size);
        output.Write(body.GetBuffer(), 0, (int)body.Length);
    }
}
