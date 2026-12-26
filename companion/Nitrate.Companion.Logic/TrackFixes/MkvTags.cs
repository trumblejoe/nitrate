namespace Nitrate.Companion.TrackFixes;

/// <summary>One track's tags as a Matroska file holds them (absent tags read as Matroska's defaults: default on, forced off).</summary>
/// <param name="Ordinal">The track's place in the file's track list (0 = first), the server's stream index for embedded tracks.</param>
/// <param name="Type">Matroska's track type: 1 video, 2 audio, 17 subtitles.</param>
/// <param name="Language">The track's language as written (Language or LanguageBCP47), if any.</param>
/// <param name="Default">The default tag.</param>
/// <param name="Forced">The forced tag.</param>
/// <param name="Name">The track's own name, if it has one.</param>
/// <param name="Codec">Matroska's codec id ("A_TRUEHD", "S_HDMV/PGS"), if written.</param>
/// <param name="HearingImpaired">Tagged as for the hearing-impaired.</param>
/// <param name="Described">Tagged as describing the picture for the visually impaired.</param>
/// <param name="Original">Tagged as in the title's original language.</param>
/// <param name="Commentary">Tagged as commentary.</param>
public record MkvTrack(int Ordinal, int Type, string? Language, bool Default, bool Forced, string? Name = null, string? Codec = null, bool HearingImpaired = false, bool Described = false, bool Original = false, bool Commentary = false);

/// <summary>A tag change asked for one track (null: leave as it is).</summary>
/// <param name="Ordinal">The track's place in the track list.</param>
/// <param name="Default">The new default tag, or null.</param>
/// <param name="Forced">The new forced tag, or null.</param>
public record MkvTagChange(int Ordinal, bool? Default, bool? Forced);

/// <summary>Why a Matroska file's tags could not be changed in place.</summary>
public class MkvTagException : SaidException
{
    /// <summary>Initializes a new instance of the <see cref="MkvTagException"/> class.</summary>
    public MkvTagException(Said said)
        : base(said)
    {
    }
}

/// <summary>
/// Reads and changes the default and forced tags of a Matroska (MKV) file's tracks in place: only
/// the track list at the start of the file is rewritten, never the audio or video. A tag already
/// written is changed where it stands; a tag that has to be added takes room from padding (an EBML
/// Void element) inside the track list or right after it, so nothing after the track list moves and
/// the file's index stays valid. Without such room, or with a checksum over the track list, the
/// file is left untouched and the reason given.
/// </summary>
public static class MkvTags
{
    private const uint EbmlHeader = 0x1A45DFA3;
    private const uint Segment = 0x18538067;
    private const uint Tracks = 0x1654AE6B;
    private const uint TrackEntry = 0xAE;
    private const uint TrackType = 0x83;
    private const uint FlagDefault = 0x88;
    private const uint FlagForced = 0x55AA;
    private const uint FlagHearingImpaired = 0x55AB;
    private const uint FlagVisualImpaired = 0x55AC;
    private const uint FlagOriginal = 0x55AE;
    private const uint FlagCommentary = 0x55AF;
    private const uint TrackName = 0x536E;
    private const uint CodecId = 0x86;
    private const uint Language = 0x22B59C;
    private const uint LanguageBcp47 = 0x22B59D;
    private const uint Void = 0xEC;
    private const uint Crc32 = 0xBF;
    private const uint Cluster = 0x1F43B675;

    /// <summary>The track list is looked for within this many bytes of the start.</summary>
    public const long SearchLimit = 64L * 1024 * 1024;

    /// <summary>The tracks of the Matroska file at [path].</summary>
    public static IReadOnlyList<MkvTrack> Read(string path)
    {
        using var file = File.OpenRead(path);
        return Read(file);
    }

    /// <summary>The tracks of a Matroska file.</summary>
    public static IReadOnlyList<MkvTrack> Read(Stream file)
    {
        var tracks = FindTracks(file);
        return Entries(file, tracks).Select((e, i) => ToTrack(file, e, i)).ToList();
    }

    /// <summary>
    /// Applies [changes] to the Matroska file at [path] in place and returns the tracks as they were
    /// before; throws <see cref="MkvTagException"/> (with the file unchanged) when it can't.
    /// </summary>
    public static IReadOnlyList<MkvTrack> Apply(string path, IReadOnlyList<MkvTagChange> changes)
    {
        using var file = new FileStream(path, FileMode.Open, FileAccess.ReadWrite, FileShare.Read);
        return Apply(file, changes);
    }

    /// <summary>Applies [changes] to a Matroska file held in a writable stream; see <see cref="Apply(string, IReadOnlyList{MkvTagChange})"/>.</summary>
    public static IReadOnlyList<MkvTrack> Apply(Stream file, IReadOnlyList<MkvTagChange> changes)
    {
        var tracks = FindTracks(file);
        var entries = Entries(file, tracks);
        var before = entries.Select((e, i) => ToTrack(file, e, i)).ToList();
        if (tracks.Children(file).Any(c => c.Id == Crc32) || entries.Any(e => e.Children(file).Any(c => c.Id == Crc32)))
        {
            throw new MkvTagException(Said.It("mkv_files_track_list_carries_checksum", "The file's track list carries a checksum, so it cannot be changed in place."));
        }

        foreach (var change in changes)
        {
            if (change.Ordinal < 0 || change.Ordinal >= entries.Count)
            {
                throw new MkvTagException(Said.It("mkv_no_track", $"The file has no track {change.Ordinal}.", change.Ordinal));
            }
        }

        // Same-size edits first: every tag already written is changed where it stands.
        var inserts = new Dictionary<int, List<byte[]>>();
        var overwrites = new List<(long At, byte[] Bytes)>();
        foreach (var change in changes)
        {
            var entry = entries[change.Ordinal];
            var children = entry.Children(file);
            void Set(uint id, bool? value, bool matroskaDefault)
            {
                if (value is not { } v)
                {
                    return;
                }

                var existing = children.FirstOrDefault(c => c.Id == id);
                if (existing != null)
                {
                    if (existing.Size < 1 || existing.Size > 8)
                    {
                        throw new MkvTagException(Said.It("mkv_tracks_tag_unexpected_size_file", "A track's tag has an unexpected size, so the file is left as it is."));
                    }

                    var bytes = new byte[existing.Size];
                    bytes[^1] = v ? (byte)1 : (byte)0;
                    overwrites.Add((existing.DataStart, bytes));
                }
                else if (v != matroskaDefault)
                {
                    (inserts.TryGetValue(change.Ordinal, out var l) ? l : inserts[change.Ordinal] = new List<byte[]>())
                        .Add(Element(id, new[] { v ? (byte)1 : (byte)0 }));
                }
            }

            Set(FlagDefault, change.Default, true);
            Set(FlagForced, change.Forced, false);
        }

        byte[]? rewritten = null;
        long rewriteAt = 0;
        if (inserts.Count > 0)
        {
            // Rebuild the track list with the new tags, its padding dropped, inside the room it had.
            var following = Next(file, tracks);
            var room = tracks.End - tracks.Start + (following?.Id == Void ? following.End - following.Start : 0);
            using var body = new MemoryStream();
            foreach (var child in tracks.Children(file))
            {
                if (child.Id == Void)
                {
                    continue;
                }

                if (child.Id != TrackEntry)
                {
                    body.Write(Raw(file, child));
                    continue;
                }

                var index = entries.FindIndex(e => e.Start == child.Start);
                using var entryBody = new MemoryStream();
                foreach (var part in child.Children(file).Where(p => p.Id != Void))
                {
                    var raw = Raw(file, part);
                    var overwrite = overwrites.FirstOrDefault(o => o.At == part.DataStart);
                    if (overwrite.Bytes != null)
                    {
                        Array.Copy(overwrite.Bytes, 0, raw, part.DataStart - part.Start, overwrite.Bytes.Length);
                    }

                    entryBody.Write(raw);
                }

                foreach (var added in inserts.TryGetValue(index, out var l) ? l : new List<byte[]>())
                {
                    entryBody.Write(added);
                }

                body.Write(Element(TrackEntry, entryBody.ToArray()));
            }

            var list = Element(Tracks, body.ToArray());
            var left = room - list.Length;
            if (left < 0)
            {
                throw new MkvTagException(Said.It("mkv_file_no_spare_room_track", "The file has no spare room in its track list for the new tag, so it cannot be changed in place."));
            }

            if (left == 1)
            {
                // A Void needs at least two bytes: write the list's size one byte wider instead.
                list = Element(Tracks, body.ToArray(), extraSizeBytes: 1);
                left = 0;
            }

            using var output = new MemoryStream();
            output.Write(list);
            if (left > 0)
            {
                output.Write(VoidOf(left));
            }

            rewritten = output.ToArray();
            rewriteAt = tracks.Start;
        }

        if (rewritten != null)
        {
            file.Position = rewriteAt;
            file.Write(rewritten);
        }
        else
        {
            foreach (var (at, bytes) in overwrites)
            {
                file.Position = at;
                file.Write(bytes);
            }
        }

        file.Flush();

        // Read back: the tracks now say what was asked.
        file.Position = 0;
        var after = Read(file);
        foreach (var change in changes)
        {
            var t = after[change.Ordinal];
            if ((change.Default is { } d && t.Default != d) || (change.Forced is { } f && t.Forced != f))
            {
                throw new MkvTagException(Said.It("mkv_change_did_not_read_back", "The change did not read back as written."));
            }
        }

        return before;
    }

    private sealed record El(uint Id, long Start, long DataStart, long Size)
    {
        public long End => DataStart + Size;

        public List<El> Children(Stream file)
        {
            var list = new List<El>();
            var at = DataStart;
            while (at < End)
            {
                var child = ReadElement(file, at) ?? throw new MkvTagException(Said.It("mkv_track_list_unreadable", "The file's track list could not be read."));
                if (child.End > End)
                {
                    throw new MkvTagException(Said.It("mkv_track_list_unreadable", "The file's track list could not be read."));
                }

                list.Add(child);
                at = child.End;
            }

            return list;
        }
    }

    private static El FindTracks(Stream file)
    {
        var header = ReadElement(file, 0);
        if (header?.Id != EbmlHeader)
        {
            throw new MkvTagException(Said.It("mkv_not_matroska_mkv_file", "This is not a Matroska (MKV) file."));
        }

        var segment = ReadElement(file, header.End, allowUnknownSize: true);
        if (segment?.Id != Segment)
        {
            throw new MkvTagException(Said.It("mkv_files_segment_could_not_found", "The file's segment could not be found."));
        }

        var at = segment.DataStart;
        var limit = Math.Min(Math.Min(segment.End, file.Length), SearchLimit);
        while (at < limit)
        {
            var el = ReadElement(file, at, allowUnknownSize: true) ?? Unreadable();
            if (el.Id == Tracks)
            {
                return el;
            }

            if (el.Id == Cluster || el.Size < 0)
            {
                break;
            }

            at = el.End;
        }

        throw new MkvTagException(Said.It("mkv_track_list_not_found", "The file's track list could not be found before its first audio and video."));

        static El Unreadable() => throw new MkvTagException(Said.It("mkv_file_could_not_read", "The file could not be read."));
    }

    private static El? Next(Stream file, El el) => el.End < file.Length ? ReadElement(file, el.End) : null;

    private static List<El> Entries(Stream file, El tracks) => tracks.Children(file).Where(c => c.Id == TrackEntry).ToList();

    private static MkvTrack ToTrack(Stream file, El entry, int ordinal)
    {
        int type = 0;
        bool def = true, forced = false;
        bool hearing = false, described = false, original = false, commentary = false;
        string? language = null, bcp47 = null, name = null, codec = null;
        foreach (var c in entry.Children(file))
        {
            switch (c.Id)
            {
                case TrackType: type = (int)ReadUInt(file, c); break;
                case FlagDefault: def = ReadUInt(file, c) != 0; break;
                case FlagForced: forced = ReadUInt(file, c) != 0; break;
                case Language: language = ReadText(file, c); break;
                case LanguageBcp47: bcp47 = ReadText(file, c); break;
                case FlagHearingImpaired: hearing = ReadUInt(file, c) != 0; break;
                case FlagVisualImpaired: described = ReadUInt(file, c) != 0; break;
                case FlagOriginal: original = ReadUInt(file, c) != 0; break;
                case FlagCommentary: commentary = ReadUInt(file, c) != 0; break;
                case TrackName: name = ReadText(file, c); break;
                case CodecId: codec = ReadText(file, c); break;
            }
        }

        return new MkvTrack(ordinal, type, bcp47 ?? language, def, forced, name, codec, hearing, described, original, commentary);
    }

    private static El? ReadElement(Stream file, long at, bool allowUnknownSize = false)
    {
        file.Position = at;
        var first = file.ReadByte();
        if (first < 0)
        {
            return null;
        }

        var idLength = LeadingZeros((byte)first) + 1;
        if (idLength > 4)
        {
            return null;
        }

        uint id = (uint)first;
        for (var i = 1; i < idLength; i++)
        {
            var b = file.ReadByte();
            if (b < 0)
            {
                return null;
            }

            id = (id << 8) | (uint)b;
        }

        var sizeFirst = file.ReadByte();
        if (sizeFirst < 0)
        {
            return null;
        }

        var sizeLength = LeadingZeros((byte)sizeFirst) + 1;
        if (sizeLength > 8)
        {
            return null;
        }

        long size = sizeFirst & (0xFF >> sizeLength);
        var allOnes = size == (0xFF >> sizeLength);
        for (var i = 1; i < sizeLength; i++)
        {
            var b = file.ReadByte();
            if (b < 0)
            {
                return null;
            }

            allOnes &= b == 0xFF;
            size = (size << 8) | (uint)b;
        }

        var dataStart = file.Position;
        if (allOnes)
        {
            if (!allowUnknownSize)
            {
                return null;
            }

            return new El(id, at, dataStart, file.Length - dataStart);
        }

        return new El(id, at, dataStart, size);
    }

    private static int LeadingZeros(byte b)
    {
        var n = 0;
        for (var mask = 0x80; mask > 0 && (b & mask) == 0; mask >>= 1)
        {
            n++;
        }

        return n;
    }

    private static ulong ReadUInt(Stream file, El el)
    {
        file.Position = el.DataStart;
        ulong v = 0;
        for (var i = 0; i < el.Size; i++)
        {
            v = (v << 8) | (byte)file.ReadByte();
        }

        return v;
    }

    private static string ReadText(Stream file, El el)
    {
        file.Position = el.DataStart;
        var bytes = new byte[el.Size];
        file.ReadExactly(bytes);
        return System.Text.Encoding.UTF8.GetString(bytes).TrimEnd('\0');
    }

    private static byte[] Raw(Stream file, El el)
    {
        file.Position = el.Start;
        var bytes = new byte[el.End - el.Start];
        file.ReadExactly(bytes);
        return bytes;
    }

    /// <summary>An EBML element: its id, its size (in the fewest bytes, plus [extraSizeBytes]), then [data].</summary>
    public static byte[] Element(uint id, byte[] data, int extraSizeBytes = 0)
    {
        var idBytes = id > 0xFFFFFF ? 4 : id > 0xFFFF ? 3 : id > 0xFF ? 2 : 1;
        var size = SizeBytes(data.Length, extraSizeBytes);
        var output = new byte[idBytes + size.Length + data.Length];
        for (var i = 0; i < idBytes; i++)
        {
            output[i] = (byte)(id >> (8 * (idBytes - 1 - i)));
        }

        size.CopyTo(output, idBytes);
        data.CopyTo(output, idBytes + size.Length);
        return output;
    }

    private static byte[] SizeBytes(long value, int extra)
    {
        var length = 1;
        while (length < 8 && value >= (1L << (7 * length)) - 1)
        {
            length++;
        }

        length = Math.Min(8, length + extra);
        var bytes = new byte[length];
        for (var i = 0; i < length; i++)
        {
            bytes[length - 1 - i] = (byte)(value >> (8 * i));
        }

        bytes[0] |= (byte)(0x80 >> (length - 1));
        return bytes;
    }

    /// <summary>A Void element exactly [total] bytes long (at least 2).</summary>
    public static byte[] VoidOf(long total)
    {
        // Id (1 byte) + size field + zeros; the size field grows only for large voids.
        for (var sizeLength = 1; sizeLength <= 8; sizeLength++)
        {
            var data = total - 1 - sizeLength;
            if (data >= 0 && data < (1L << (7 * sizeLength)) - 1)
            {
                var output = new byte[total];
                output[0] = (byte)Void;
                var size = SizeBytes(data, 0);
                if (size.Length < sizeLength)
                {
                    size = SizeBytes(data, sizeLength - size.Length);
                }

                size.CopyTo(output, 1);
                return output;
            }
        }

        throw new MkvTagException(Said.It("mkv_padding_could_not_written", "The padding could not be written."));
    }
}
