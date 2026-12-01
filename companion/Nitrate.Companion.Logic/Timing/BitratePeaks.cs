using System.Buffers.Binary;
using static Nitrate.Companion.Scanning.Ebml;

namespace Nitrate.Companion.Timing;

/// <summary>
/// How fast a file's data comes: its average, and the most it takes over each window of
/// <see cref="BitrateReader.Windows"/> seconds (bits per second). Jellyfin knows only the
/// average; a remux that averages 60 Mbps can run at 110 for a minute, which is what makes a box
/// on a 100 Mbps network stall although the average fits. The apps compare these with the
/// device's network and read-ahead before playing.
/// </summary>
/// <param name="AverageBps">The whole file's average.</param>
/// <param name="PeakBps">Window (seconds) → the highest rate over any stretch that long.</param>
/// <param name="Source">"clusters" (Matroska, read from its cluster sizes) or "packets" (ffprobe).</param>
public record BitratePeaks(long AverageBps, IReadOnlyDictionary<int, long> PeakBps, string Source);

/// <summary>Measures <see cref="BitratePeaks"/>: from Matroska's cluster sizes (seeking past each, so only a few bytes per cluster are read), or from packets.</summary>
public static class BitrateReader
{
    /// <summary>The windows peaks are kept for, in seconds.</summary>
    public static readonly int[] Windows = { 10, 30, 60, 120 };

    private const uint EbmlHeader = 0x1A45DFA3;
    private const uint Segment = 0x18538067;
    private const uint Info = 0x1549A966;
    private const uint TimestampScale = 0x2AD7B1;
    private const uint Duration = 0x4489;
    private const uint Cluster = 0x1F43B675;
    private const uint ClusterTimestamp = 0xE7;

    private static readonly HashSet<uint> TopLevel = new()
    {
        Cluster, 0x1C53BB6B /* Cues */, 0x1254C367 /* Tags */, 0x1043A770 /* Chapters */, 0x1941A469 /* Attachments */,
        0x114D9B74 /* SeekHead */, Info, 0x1654AE6B /* Tracks */,
    };

    /// <summary>
    /// The peaks of the Matroska file in [stream] (seekable), from each cluster's size and time;
    /// null when it isn't Matroska or its layout can't be followed.
    /// </summary>
    public static BitratePeaks? FromMatroska(Stream stream)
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

            var segmentSize = ReadSize(stream);
            var end = segmentSize is { } s ? Math.Min(stream.Length, stream.Position + s) : stream.Length;
            long scaleNs = 1_000_000;
            double? durationUnits = null;
            var clusters = new List<(long Units, long Bytes)>();
            while (stream.Position < end)
            {
                var start = stream.Position;
                var id = ReadId(stream);
                var size = ReadSize(stream);
                var dataStart = stream.Position;
                if (id == Info && size is { } infoSize)
                {
                    var infoEnd = dataStart + infoSize;
                    while (stream.Position < infoEnd)
                    {
                        var child = ReadId(stream);
                        var childSize = ReadSize(stream) ?? throw new InvalidDataException();
                        if (child == TimestampScale)
                        {
                            scaleNs = (long)ReadUnsigned(stream, (int)childSize);
                        }
                        else if (child == Duration)
                        {
                            var bytes = ReadBytes(stream, childSize);
                            durationUnits = childSize == 4 ? BinaryPrimitives.ReadSingleBigEndian(bytes) : childSize == 8 ? BinaryPrimitives.ReadDoubleBigEndian(bytes) : null;
                        }
                        else
                        {
                            stream.Seek(childSize, SeekOrigin.Current);
                        }
                    }
                }
                else if (id == Cluster)
                {
                    long? units = null;
                    if (size is { } clusterSize)
                    {
                        var clusterEnd = dataStart + clusterSize;
                        // Its Timestamp comes first; the blocks after it are skipped, never read.
                        for (var i = 0; i < 8 && stream.Position < clusterEnd && units == null; i++)
                        {
                            var child = ReadId(stream);
                            var childSize = ReadSize(stream) ?? throw new InvalidDataException();
                            if (child == ClusterTimestamp)
                            {
                                units = (long)ReadUnsigned(stream, (int)childSize);
                            }
                            else
                            {
                                stream.Seek(childSize, SeekOrigin.Current);
                            }
                        }

                        stream.Seek(clusterEnd, SeekOrigin.Begin);
                    }
                    else
                    {
                        // A cluster of unknown size (written as it streamed): its children up to the next top-level element.
                        while (stream.Position < end)
                        {
                            var childStart = stream.Position;
                            var child = ReadId(stream);
                            if (TopLevel.Contains(child))
                            {
                                stream.Seek(childStart, SeekOrigin.Begin);
                                break;
                            }

                            var childSize = ReadSize(stream) ?? throw new InvalidDataException();
                            if (child == ClusterTimestamp && units == null)
                            {
                                units = (long)ReadUnsigned(stream, (int)childSize);
                            }
                            else
                            {
                                stream.Seek(childSize, SeekOrigin.Current);
                            }
                        }
                    }

                    if (units is { } u)
                    {
                        clusters.Add((u, stream.Position - start));
                    }

                    continue;
                }
                else if (size is { } other)
                {
                    stream.Seek(other, SeekOrigin.Current);
                }
                else
                {
                    return null;
                }

                stream.Seek(dataStart + (size ?? 0), SeekOrigin.Begin);
            }

            if (clusters.Count < 2)
            {
                return null;
            }

            double Seconds(double units) => units * scaleNs / 1e9;
            clusters.Sort((a, b) => a.Units.CompareTo(b.Units));
            var bins = new Bins();
            for (var i = 0; i < clusters.Count; i++)
            {
                var from = Seconds(clusters[i].Units);
                var to = i + 1 < clusters.Count ? Seconds(clusters[i + 1].Units)
                    : durationUnits is { } d && Seconds(d) > from ? Seconds(d)
                    : from + (from - Seconds(clusters[i - 1].Units));
                bins.Spread(from, Math.Max(to, from + 0.001), clusters[i].Bytes);
            }

            return bins.Peaks("clusters");
        }
        catch (Exception e) when (e is EndOfStreamException or InvalidDataException or IOException)
        {
            return null;
        }
    }

    /// <summary>The peaks of [packets] (each one's time in seconds and size in bytes, any order); null with too few.</summary>
    public static BitratePeaks? FromPackets(IEnumerable<(double Seconds, long Bytes)> packets)
    {
        var tally = new PacketTally();
        foreach (var (t, bytes) in packets)
        {
            tally.Add(t, bytes);
        }

        return tally.Peaks();
    }

    /// <summary>Packets counted as they come (a film's sound alone can be millions), kept only as bytes per second.</summary>
    public sealed class PacketTally
    {
        private readonly Bins _bins = new();

        /// <summary>One packet at [seconds] of [bytes].</summary>
        public void Add(double seconds, long bytes) => _bins.Add(seconds, bytes);

        /// <summary>What they add up to; null with too few.</summary>
        public BitratePeaks? Peaks() => _bins.Peaks("packets");
    }

    /// <summary>
    /// One packet line from <c>ffprobe -show_entries packet=pts_time,dts_time,size -of csv=p=0</c>:
    /// its time (the decode time, else the presentation time) and size; null for a line without both.
    /// </summary>
    public static (double Seconds, long Bytes)? ParsePacket(string line)
    {
        var parts = line.Split(',');
        if (parts.Length < 3 || !long.TryParse(parts[^1], System.Globalization.NumberStyles.Integer, System.Globalization.CultureInfo.InvariantCulture, out var size))
        {
            return null;
        }

        static double? Time(string s) => double.TryParse(s, System.Globalization.NumberStyles.Float, System.Globalization.CultureInfo.InvariantCulture, out var v) ? v : null;
        return (Time(parts[1]) ?? Time(parts[0])) is { } t && t >= 0 ? (t, size) : null;
    }

    /// <summary>Bytes per second of the file.</summary>
    private sealed class Bins
    {
        private readonly List<double> _bytes = new();
        private double _total;
        private double _last;

        public void Add(double seconds, long bytes)
        {
            var i = (int)Math.Floor(seconds);
            if (i < 0 || i > 12 * 3600)
            {
                return;
            }

            Grow(i);
            _bytes[i] += bytes;
            _total += bytes;
            _last = Math.Max(_last, seconds);
        }

        /// <summary>[bytes] spread evenly over [from]–[to] seconds.</summary>
        public void Spread(double from, double to, long bytes)
        {
            if (from < 0 || to > 12 * 3600)
            {
                return;
            }

            var perSecond = bytes / (to - from);
            for (var s = from; s < to;)
            {
                var i = (int)Math.Floor(s);
                var next = Math.Min(to, i + 1);
                Grow(i);
                _bytes[i] += perSecond * (next - s);
                s = next;
            }

            _total += bytes;
            _last = Math.Max(_last, to);
        }

        private void Grow(int i)
        {
            while (_bytes.Count <= i)
            {
                _bytes.Add(0);
            }
        }

        public BitratePeaks? Peaks(string source)
        {
            if (_last < 1 || _total <= 0)
            {
                return null;
            }

            var peaks = new Dictionary<int, long>();
            foreach (var w in Windows)
            {
                if (_bytes.Count < w)
                {
                    continue;
                }

                double sum = 0, best = 0;
                for (var i = 0; i < _bytes.Count; i++)
                {
                    sum += _bytes[i];
                    if (i >= w)
                    {
                        sum -= _bytes[i - w];
                    }

                    if (i >= w - 1)
                    {
                        best = Math.Max(best, sum);
                    }
                }

                peaks[w] = (long)(best * 8 / w);
            }

            return new BitratePeaks((long)(_total * 8 / _last), peaks, source);
        }
    }
}
