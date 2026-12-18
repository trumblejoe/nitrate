using System.Globalization;
using MediaBrowser.Controller.MediaEncoding;
using Nitrate.Companion.Hosting;

namespace Nitrate.Companion.Clips;

/// <summary>
/// Where the people are in a clip, apart from the server so it can be tested: from the cutout
/// model's masks of a few of its frames, the point the apps frame it on and drift towards (as
/// fractions of the picture, 0 to 1 from the left and the top).
/// </summary>
public static class ClipFocusRules
{
    /// <summary>The seconds into a clip whose frames are read (every clip is at least 20 s long).</summary>
    public static readonly IReadOnlyList<double> Seconds = new[] { 3.0, 9.0, 15.0 };

    /// <summary>A pixel this sure (of 255) is part of a figure.</summary>
    public const byte Sure = 128;

    /// <summary>Less of a frame than this is no figure.</summary>
    public const double Least = 0.01;

    /// <summary>More of a frame than this is the whole picture (a close texture, not a person).</summary>
    public const double Most = 0.85;

    /// <summary>How far down a figure the point sits (towards the head rather than the middle of the body).</summary>
    public const double Down = 0.3;

    /// <summary>
    /// The point to frame on from [masks] (each <paramref name="size"/> square, 0 to 255 a pixel): across
    /// the left and right, the middle of the figures; down the picture, a little below their tops
    /// (<see cref="Down"/> of the way through them); the frames weighed by how much of them is figure.
    /// Null when no frame shows one.
    /// </summary>
    public static (double X, double Y)? Of(IEnumerable<byte[]> masks, int size)
    {
        double x = 0, y = 0, weight = 0;
        foreach (var mask in masks)
        {
            if (mask.Length != size * size)
            {
                continue;
            }

            var rows = new long[size];
            long sumX = 0, count = 0;
            for (var r = 0; r < size; r++)
            {
                for (var c = 0; c < size; c++)
                {
                    if (mask[(r * size) + c] >= Sure)
                    {
                        rows[r]++;
                        sumX += c;
                        count++;
                    }
                }
            }

            var share = count / (double)(size * size);
            if (share < Least || share > Most)
            {
                continue;
            }

            // The row a [Down] share of the figure lies above.
            long seen = 0;
            var row = 0;
            for (; row < size; row++)
            {
                seen += rows[row];
                if (seen >= count * Down)
                {
                    break;
                }
            }

            x += ((sumX / (double)count) + 0.5) / size * count;
            y += (row + 0.5) / size * count;
            weight += count;
        }

        return weight == 0 ? null : (Math.Round(x / weight, 3), Math.Round(y / weight, 3));
    }
}

/// <summary>
/// Finds where the people are in a finished clip (<see cref="ClipFocusRules"/>), with the shell's
/// cutout model (<see cref="ICutting"/>) over a few of its frames, read by Jellyfin's ffmpeg from the
/// clip itself (square pixels, standard range already).
/// </summary>
public sealed class ClipFraming
{
    private readonly ICutting? _cutting;
    private readonly IMediaEncoder? _encoder;

    /// <summary>Initializes a new instance of the <see cref="ClipFraming"/> class.</summary>
    public ClipFraming(IMediaEncoder? encoder = null, ICutting? cutting = null)
    {
        _encoder = encoder;
        _cutting = cutting;
    }

    /// <summary>Whether clips can be framed here (the cutout model and ffmpeg are there).</summary>
    public bool Can => _cutting != null && !string.IsNullOrEmpty(_encoder?.EncoderPath);

    /// <summary>
    /// Where the people are in the clip at [file]; null when none shows, or it couldn't be read
    /// ([read] false: try again another time).
    /// </summary>
    public async Task<(bool Read, (double X, double Y)? Focus)> FocusAsync(string file, CancellationToken token)
    {
        if (!Can || await _cutting!.PrepareAsync(token).ConfigureAwait(false) != null)
        {
            return (false, null);
        }

        var size = _cutting.Size;
        var masks = new List<byte[]>();
        foreach (var at in ClipFocusRules.Seconds)
        {
            var input = new[] { "-ss", at.ToString("0.###", CultureInfo.InvariantCulture), "-i", file };
            if (await FrameReader.DecodeAsync(_encoder!.EncoderPath, input, "scale=" + size + ":" + size + ":flags=bicubic", "rgb24", token).ConfigureAwait(false) is { } frame
                && frame.Width == size && frame.Height == size)
            {
                masks.Add(await _cutting.MaskAsync(frame.Data, token).ConfigureAwait(false));
            }
        }

        return masks.Count == 0 ? (false, null) : (true, ClipFocusRules.Of(masks, size));
    }

    /// <summary>[clip], just made into [file], with where its people are (unchanged when it couldn't be read).</summary>
    public async Task<Openings.OpeningClip> FramedAsync(Openings.OpeningClip clip, string file, CancellationToken token)
    {
        var (read, focus) = await FocusAsync(file, token).ConfigureAwait(false);
        return read ? clip with { Framed = true, FocusX = focus?.X, FocusY = focus?.Y } : clip;
    }

    /// <summary>A ready clip made before clips were framed ([key]'s in [store]): framed now. True when it was.</summary>
    public async Task<bool> FrameKeptAsync(Openings.OpeningStore store, Guid key, CancellationToken token)
    {
        if (!Can || store.Get(key) is not { Status: Openings.OpeningStatus.Ready, Framed: false, Id: { } id } old || store.FileOf(id) is not { } file)
        {
            return false;
        }

        var framed = await FramedAsync(old, file, token).ConfigureAwait(false);
        if (!framed.Framed || store.Get(key)?.Id != id)
        {
            return false;
        }

        store.Put(key, framed);
        return true;
    }
}
