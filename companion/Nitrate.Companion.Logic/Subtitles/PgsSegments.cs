namespace Nitrate.Companion.Subtitles;

/// <summary>
/// Cuts a Blu-ray picture subtitle stream (<c>.sup</c>) into whole segments as it arrives, so what's
/// passed on never stops in the middle of one and a <see cref="Heartbeat"/> can go between any two.
/// </summary>
public sealed class PgsSegments
{
    private const int Header = 13;
    private byte[] _held = [];

    /// <summary>
    /// A segment of no meaning (type 0xFF, no data) sent while a film has no subtitles for a while, so
    /// neither the app nor a proxy in between takes the quiet for a lost connection.
    /// </summary>
    public static ReadOnlyMemory<byte> Heartbeat { get; } = new byte[] { (byte)'P', (byte)'G', 0, 0, 0, 0, 0, 0, 0, 0, 0xFF, 0, 0 };

    /// <summary>Takes [bytes] in and gives back the segments that are whole now (empty when none are).</summary>
    public byte[] Add(ReadOnlySpan<byte> bytes)
    {
        var all = new byte[_held.Length + bytes.Length];
        _held.CopyTo(all, 0);
        bytes.CopyTo(all.AsSpan(_held.Length));
        var end = 0;
        while (end + Header <= all.Length)
        {
            if (all[end] != 'P' || all[end + 1] != 'G')
            {
                throw new InvalidDataException("Not a PGS stream");
            }

            var next = end + Header + ((all[end + 11] << 8) | all[end + 12]);
            if (next > all.Length)
            {
                break;
            }

            end = next;
        }

        _held = all[end..];
        return all[..end];
    }
}
