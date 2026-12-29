using System.Buffers.Binary;
using System.Security.Cryptography;

namespace Raven.Companion.Unwanted;

/// <summary>Bytes a copy took over unchanged: where they were in the original, where they are in the copy, and how many.</summary>
public readonly record struct CopiedRun(long Was, long Now, long Length);

/// <summary>
/// What a copy without some tracks left out of its original, kept in a small file: with the copy it
/// makes the original again, byte for byte. A header (a mark, the original's and the copy's sizes,
/// the original's SHA-256), then turns of bytes only the original had and a run to take from the copy.
/// </summary>
public static class RemovedTracks
{
    private const int HeaderLength = 8 + 8 + 8 + 32;

    /// <summary>Shorter runs cost more to point at than to keep.</summary>
    private const int ShortestRun = 64;

    private static readonly byte[] Mark = "RAVENRT1"u8.ToArray();

    /// <summary>The mark until December 2026: what those files hold is the same.</summary>
    private static readonly byte[] FirstMark = "NITRATE1"u8.ToArray();

    /// <summary>Adds a run, joined to the last where it carries straight on.</summary>
    public static void Add(List<CopiedRun> runs, CopiedRun run)
    {
        if (runs.Count > 0 && runs[^1] is var last && last.Was + last.Length == run.Was && last.Now + last.Length == run.Now)
        {
            runs[^1] = last with { Length = last.Length + run.Length };
        }
        else
        {
            runs.Add(run);
        }
    }

    /// <summary>Writes to [kept] what [original] has beyond the [runs] its copy (of [copyLength] bytes) took.</summary>
    public static void Write(Stream original, long copyLength, IReadOnlyList<CopiedRun> runs, Stream kept, CancellationToken cancellationToken)
    {
        using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
        kept.Write(new byte[HeaderLength]);
        original.Position = 0;
        long at = 0;
        foreach (var run in runs.Where(r => r.Length >= ShortestRun).OrderBy(r => r.Was).Append(new CopiedRun(original.Length, 0, 0)))
        {
            Number(kept, run.Was - at);
            Pass(original, run.Was - at, kept, hash, cancellationToken);
            Number(kept, run.Now);
            Number(kept, run.Length);
            Pass(original, run.Length, null, hash, cancellationToken);
            at = run.Was + run.Length;
        }

        var end = kept.Position;
        kept.Position = 0;
        kept.Write(Mark);
        Number(kept, original.Length);
        Number(kept, copyLength);
        kept.Write(hash.GetHashAndReset());
        kept.Position = end;
    }

    /// <summary>
    /// Makes the original again from [copy] and [kept], into [output] or (null) only to see that it can
    /// be. False unless every byte is the original's.
    /// </summary>
    public static bool Rebuild(Stream copy, Stream kept, Stream? output, CancellationToken cancellationToken, Action<double>? progress = null)
    {
        kept.Position = 0;
        var header = new byte[HeaderLength];
        if (kept.ReadAtLeast(header, HeaderLength, throwOnEndOfStream: false) < HeaderLength || !(header.AsSpan(0, 8).SequenceEqual(Mark) || header.AsSpan(0, 8).SequenceEqual(FirstMark)))
        {
            return false;
        }

        var length = BinaryPrimitives.ReadInt64BigEndian(header.AsSpan(8));
        if (BinaryPrimitives.ReadInt64BigEndian(header.AsSpan(16)) != copy.Length)
        {
            return false;
        }

        using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA256);
        try
        {
            for (long done = 0; done < length;)
            {
                var own = Number(kept);
                Pass(kept, own, output, hash, cancellationToken);
                copy.Position = Number(kept);
                var run = Number(kept);
                Pass(copy, run, output, hash, cancellationToken);
                if (own < 0 || run < 0 || own + run == 0)
                {
                    return false;
                }

                done += own + run;
                progress?.Invoke((double)done / length);
            }
        }
        catch (Exception e) when (e is EndOfStreamException or ArgumentOutOfRangeException)
        {
            return false;
        }

        return hash.GetHashAndReset().AsSpan().SequenceEqual(header.AsSpan(24));
    }

    private static void Number(Stream to, long value)
    {
        Span<byte> bytes = stackalloc byte[8];
        BinaryPrimitives.WriteInt64BigEndian(bytes, value);
        to.Write(bytes);
    }

    private static long Number(Stream from)
    {
        Span<byte> bytes = stackalloc byte[8];
        from.ReadExactly(bytes);
        return BinaryPrimitives.ReadInt64BigEndian(bytes);
    }

    private static void Pass(Stream from, long count, Stream? to, IncrementalHash hash, CancellationToken cancellationToken)
    {
        var buffer = System.Buffers.ArrayPool<byte>.Shared.Rent((int)Math.Clamp(count, 1, 1024 * 1024));
        try
        {
            while (count > 0)
            {
                cancellationToken.ThrowIfCancellationRequested();
                var bytes = buffer.AsSpan(0, (int)Math.Min(count, buffer.Length));
                from.ReadExactly(bytes);
                hash.AppendData(bytes);
                to?.Write(bytes);
                count -= bytes.Length;
            }
        }
        finally
        {
            System.Buffers.ArrayPool<byte>.Shared.Return(buffer);
        }
    }
}
