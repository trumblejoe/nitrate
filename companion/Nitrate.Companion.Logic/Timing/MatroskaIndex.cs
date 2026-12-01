using static Nitrate.Companion.Scanning.Ebml;

namespace Nitrate.Companion.Timing;

/// <summary>
/// Whether a Matroska (MKV/WebM) file has the index players seek with (its Cues) where players
/// find it: before the first cluster, or named in the file's SeekHead. Without it Android's player
/// (Media3) can't skip through the file at all: skipping restarts it or does nothing. Only the
/// start of the file is read (its header elements, up to the first cluster).
/// </summary>
public static class MatroskaIndex
{
    private const uint EbmlHeader = 0x1A45DFA3;
    private const uint Segment = 0x18538067;
    private const uint SeekHead = 0x114D9B74;
    private const uint Seek = 0x4DBB;
    private const uint SeekId = 0x53AB;
    private const uint SeekPosition = 0x53AC;
    private const uint Cues = 0x1C53BB6B;
    private const uint Cluster = 0x1F43B675;

    /// <summary>At most this much of the start is looked through for the first cluster.</summary>
    private const long MaxHeader = 64L * 1024 * 1024;

    /// <summary>
    /// For a Matroska file in [stream]: true when players can find its index, false when they
    /// can't; null when it isn't Matroska or can't be read far enough to tell.
    /// </summary>
    public static bool? Seekable(Stream stream)
    {
        try
        {
            if (ReadId(stream) != EbmlHeader)
            {
                return null;
            }

            stream.Seek(ReadSize(stream) ?? throw new InvalidDataException(), SeekOrigin.Current);
            if (ReadId(stream) != Segment)
            {
                return null;
            }

            ReadSize(stream);
            var segmentStart = stream.Position;
            long? cuesAt = null;
            while (stream.Position < segmentStart + MaxHeader)
            {
                var id = ReadId(stream);
                var size = ReadSize(stream);
                if (id == Cues)
                {
                    return true;
                }

                if (id == Cluster)
                {
                    break;
                }

                if (size is not { } length)
                {
                    // An element of unknown size before the first cluster: nothing more to read here.
                    break;
                }

                if (id == SeekHead)
                {
                    var end = stream.Position + length;
                    cuesAt ??= CuesPosition(stream, end);
                    stream.Position = end;
                    continue;
                }

                stream.Seek(length, SeekOrigin.Current);
            }

            if (cuesAt is not { } at || segmentStart + at >= stream.Length)
            {
                return false;
            }

            stream.Position = segmentStart + at;
            return ReadId(stream) == Cues;
        }
        catch (Exception e) when (e is IOException or InvalidDataException or EndOfStreamException or ArgumentOutOfRangeException)
        {
            return null;
        }
    }

    /// <summary>The file's [path] (see <see cref="Seekable(Stream)"/>); null for other containers.</summary>
    public static bool? Seekable(string path)
    {
        var ext = Path.GetExtension(path).ToLowerInvariant();
        if (ext is not (".mkv" or ".webm" or ".mk3d"))
        {
            return null;
        }

        using var stream = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite, 4096, FileOptions.RandomAccess);
        return Seekable(stream);
    }

    /// <summary>Where the SeekHead (read up to [end]) says the Cues are, from the segment's start.</summary>
    private static long? CuesPosition(Stream stream, long end)
    {
        while (stream.Position < end)
        {
            var id = ReadId(stream);
            var size = ReadSize(stream) ?? throw new InvalidDataException();
            var next = stream.Position + size;
            if (id == Seek)
            {
                uint? target = null;
                long? position = null;
                while (stream.Position < next)
                {
                    var childId = ReadId(stream);
                    var childSize = ReadSize(stream) ?? throw new InvalidDataException();
                    var value = ReadUnsigned(stream, (int)childSize);
                    if (childId == SeekId)
                    {
                        target = (uint)value;
                    }
                    else if (childId == SeekPosition)
                    {
                        position = (long)value;
                    }
                }

                if (target == Cues && position is { } p)
                {
                    return p;
                }
            }

            stream.Position = next;
        }

        return null;
    }
}
