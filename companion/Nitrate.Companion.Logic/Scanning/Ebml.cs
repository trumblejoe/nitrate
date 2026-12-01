namespace Nitrate.Companion.Scanning;

/// <summary>Reading Matroska's EBML elements: ids (length marker kept, as the spec writes them), sizes, numbers.</summary>
public static class Ebml
{
    /// <summary>An element id, its length marker kept (0x1A45DFA3).</summary>
    public static uint ReadId(Stream stream)
    {
        var first = Next(stream);
        var length = first >= 0x80 ? 1 : first >= 0x40 ? 2 : first >= 0x20 ? 3 : first >= 0x10 ? 4 : throw new InvalidDataException("not an EBML id");
        var id = (uint)first;
        for (var i = 1; i < length; i++)
        {
            id = (id << 8) | (uint)Next(stream);
        }

        return id;
    }

    /// <summary>An element's size; null when unknown (all ones).</summary>
    public static long? ReadSize(Stream stream) => ReadVint(stream, unknownIsNull: true);

    /// <summary>A variable-length number (marker removed): sizes, and track numbers in blocks.</summary>
    public static long? ReadVint(Stream stream, bool unknownIsNull = false)
    {
        var first = Next(stream);
        var length = 1;
        while (length <= 8 && (first & (0x80 >> (length - 1))) == 0)
        {
            length++;
        }

        if (length > 8)
        {
            throw new InvalidDataException("bad EBML number");
        }

        long value = first & ((0x80 >> (length - 1)) - 1);
        var allOnes = value == (0x80 >> (length - 1)) - 1;
        for (var i = 1; i < length; i++)
        {
            var b = Next(stream);
            allOnes &= b == 0xFF;
            value = (value << 8) | (uint)b;
        }

        return allOnes && unknownIsNull ? null : value;
    }

    /// <summary>An unsigned number [length] bytes long.</summary>
    public static ulong ReadUnsigned(Stream stream, int length)
    {
        if (length is < 0 or > 8)
        {
            throw new InvalidDataException("bad EBML integer");
        }

        ulong value = 0;
        for (var i = 0; i < length; i++)
        {
            value = (value << 8) | (uint)Next(stream);
        }

        return value;
    }

    /// <summary>[length] bytes.</summary>
    public static byte[] ReadBytes(Stream stream, long length)
    {
        if (length is < 0 or > 256L * 1024 * 1024)
        {
            throw new InvalidDataException("element too large");
        }

        var buffer = new byte[length];
        stream.ReadExactly(buffer);
        return buffer;
    }

    private static int Next(Stream stream)
    {
        var b = stream.ReadByte();
        return b < 0 ? throw new EndOfStreamException() : b;
    }
}
