namespace Nitrate.Companion.TrackFixes;

/// <summary>
/// Blu-ray picture subtitles (PGS, a <c>.sup</c> stream) whose forced subtitles are marked inside
/// the full track: each composition object carries a "forced" flag for the lines meant to show
/// with subtitles off (signs, and lines in another language). <see cref="ForcedOnly"/> keeps just
/// those, as a track of their own, without reading the pictures' words.
/// </summary>
public static class PgsForced
{
    /// <summary>Presentation composition (what is on screen from this moment).</summary>
    public const byte Pcs = 0x16;

    /// <summary>Window definition.</summary>
    public const byte Wds = 0x17;

    /// <summary>Palette definition.</summary>
    public const byte Pds = 0x14;

    /// <summary>Object (picture) definition, possibly in several pieces.</summary>
    public const byte Ods = 0x15;

    /// <summary>End of a display set.</summary>
    public const byte End = 0x80;

    /// <summary>A composition object's "forced" flag.</summary>
    public const byte ForcedFlag = 0x40;

    private const byte CroppedFlag = 0x80;
    private const byte EpochStart = 0x80;

    /// <summary>One segment: its type, timestamps (90 kHz) and payload.</summary>
    public sealed record Segment(byte Type, uint Pts, uint Dts, byte[] Payload);

    /// <summary>One object placed on screen by a composition.</summary>
    public sealed record Placed(ushort ObjectId, byte WindowId, byte Flags, byte[] Rest)
    {
        /// <summary>Whether this object is marked forced.</summary>
        public bool Forced => (Flags & ForcedFlag) != 0;
    }

    /// <summary>The segments of a <c>.sup</c> stream, in order; stops at the first damaged one.</summary>
    public static List<Segment> Read(byte[] sup)
    {
        var segments = new List<Segment>();
        var at = 0;
        while (at + 13 <= sup.Length && sup[at] == (byte)'P' && sup[at + 1] == (byte)'G')
        {
            var pts = Be32(sup, at + 2);
            var dts = Be32(sup, at + 6);
            var type = sup[at + 10];
            var size = (sup[at + 11] << 8) | sup[at + 12];
            if (at + 13 + size > sup.Length)
            {
                break;
            }

            segments.Add(new Segment(type, pts, dts, sup.AsSpan(at + 13, size).ToArray()));
            at += 13 + size;
        }

        return segments;
    }

    /// <summary>The objects a composition puts on screen.</summary>
    public static List<Placed> Objects(byte[] pcs)
    {
        var list = new List<Placed>();
        if (pcs.Length < 11)
        {
            return list;
        }

        var count = pcs[10];
        var at = 11;
        for (var i = 0; i < count && at + 8 <= pcs.Length; i++)
        {
            var flags = pcs[at + 3];
            var length = (flags & CroppedFlag) != 0 ? 16 : 8;
            if (at + length > pcs.Length)
            {
                break;
            }

            list.Add(new Placed((ushort)((pcs[at] << 8) | pcs[at + 1]), pcs[at + 2], flags, pcs.AsSpan(at + 4, length - 4).ToArray()));
            at += length;
        }

        return list;
    }

    /// <summary>
    /// Only the forced subtitles of [sup], as a <c>.sup</c> stream of their own, with when each is
    /// on screen (ms). Each forced appearance is written whole (its window, palette and pictures,
    /// borrowed from earlier in the track where the track only updated them) as a fresh start, and
    /// cleared at the next moment the full track changes. Empty when nothing is marked forced.
    /// </summary>
    public static (byte[] Sup, IReadOnlyList<(long StartMs, long EndMs)> Shown) ForcedOnly(byte[] sup)
    {
        var segments = Read(sup);
        var windows = (Segment?)null;
        var palettes = new Dictionary<byte, Segment>();
        var objects = new Dictionary<ushort, List<Segment>>();
        var output = new List<Segment>();
        var shown = new List<(long, long)>();
        long? showingSince = null;

        // Display sets: from a composition to its end.
        var set = new List<Segment>();
        foreach (var segment in segments)
        {
            set.Add(segment);
            if (segment.Type != End)
            {
                continue;
            }

            var pcs = set.FirstOrDefault(s => s.Type == Pcs);
            if (pcs != null)
            {
                // What this set defines updates what is known, before it is used.
                foreach (var s in set)
                {
                    switch (s.Type)
                    {
                        case Wds:
                            windows = s;
                            break;
                        case Pds when s.Payload.Length > 0:
                            palettes[s.Payload[0]] = s;
                            break;
                        case Ods when s.Payload.Length >= 4:
                            var id = (ushort)((s.Payload[0] << 8) | s.Payload[1]);
                            // The first piece of an object (0x80 in its sequence flag) starts it afresh.
                            if ((s.Payload[3] & 0x80) != 0 || !objects.ContainsKey(id))
                            {
                                objects[id] = new List<Segment>();
                            }

                            objects[id].Add(s);
                            break;
                    }
                }

                var forced = Objects(pcs.Payload).Where(o => o.Forced).ToList();
                var ms = pcs.Pts / 90L;
                if (forced.Count > 0 && forced.All(o => objects.ContainsKey(o.ObjectId)))
                {
                    if (showingSince is { } since)
                    {
                        shown.Add((since, ms));
                    }

                    output.Add(pcs with { Payload = Composition(pcs.Payload, forced, EpochStart) });
                    if (windows != null)
                    {
                        output.Add(windows with { Pts = pcs.Pts, Dts = pcs.Dts });
                    }

                    if (palettes.TryGetValue(pcs.Payload.Length > 9 ? pcs.Payload[9] : (byte)0, out var palette))
                    {
                        output.Add(palette with { Pts = pcs.Pts, Dts = pcs.Dts });
                    }

                    foreach (var o in forced.Select(o => o.ObjectId).Distinct())
                    {
                        output.AddRange(objects[o].Select(s => s with { Pts = pcs.Pts, Dts = pcs.Dts }));
                    }

                    output.Add(new Segment(End, pcs.Pts, pcs.Dts, []));
                    showingSince = ms;
                }
                else if (showingSince is { } since)
                {
                    // The forced subtitle ends where the full track next changes.
                    shown.Add((since, ms));
                    output.Add(pcs with { Payload = Composition(pcs.Payload, [], 0) });
                    if (windows != null)
                    {
                        output.Add(windows with { Pts = pcs.Pts, Dts = pcs.Dts });
                    }

                    output.Add(new Segment(End, pcs.Pts, pcs.Dts, []));
                    showingSince = null;
                }
            }

            set.Clear();
        }

        return (Write(output), shown);
    }

    /// <summary>A composition with only [keep] on screen and its state set to [state].</summary>
    private static byte[] Composition(byte[] pcs, IReadOnlyList<Placed> keep, byte state)
    {
        var head = pcs.AsSpan(0, Math.Min(10, pcs.Length)).ToArray();
        if (head.Length > 8)
        {
            head[7] = state;
            // Written whole, never as a palette-only update.
            head[8] = 0;
        }

        var body = new List<byte>(head) { (byte)keep.Count };
        foreach (var o in keep)
        {
            body.Add((byte)(o.ObjectId >> 8));
            body.Add((byte)o.ObjectId);
            body.Add(o.WindowId);
            body.Add(o.Flags);
            body.AddRange(o.Rest);
        }

        return body.ToArray();
    }

    /// <summary>Segments as a <c>.sup</c> stream.</summary>
    public static byte[] Write(IEnumerable<Segment> segments)
    {
        using var stream = new MemoryStream();
        foreach (var s in segments)
        {
            stream.WriteByte((byte)'P');
            stream.WriteByte((byte)'G');
            WriteBe32(stream, s.Pts);
            WriteBe32(stream, s.Dts);
            stream.WriteByte(s.Type);
            stream.WriteByte((byte)(s.Payload.Length >> 8));
            stream.WriteByte((byte)s.Payload.Length);
            stream.Write(s.Payload);
        }

        return stream.ToArray();
    }

    private static uint Be32(byte[] b, int at) => (uint)((b[at] << 24) | (b[at + 1] << 16) | (b[at + 2] << 8) | b[at + 3]);

    private static void WriteBe32(Stream s, uint v)
    {
        s.WriteByte((byte)(v >> 24));
        s.WriteByte((byte)(v >> 16));
        s.WriteByte((byte)(v >> 8));
        s.WriteByte((byte)v);
    }
}
