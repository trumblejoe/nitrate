using Nitrate.Companion.TrackFixes;
using Xunit;

namespace Nitrate.Companion.Tests;

public class PictureFaceTests
{
    [Theory]
    // Readings from libass-drawn signs: Noto Sans, Exo 2 (mixed case), Noto Serif, EB Garamond (mixed
    // case), Courier Prime, DejaVu Sans Mono, Roboto Condensed (mixed case).
    [InlineData(1.12, 1.00, 0.77, 0.17, 15, "sans")]
    [InlineData(1.14, 1.62, 0.67, 0.26, 14, "sans")]
    [InlineData(1.80, 1.56, 0.88, 0.37, 14, "serif")]
    [InlineData(1.40, 1.86, 0.55, 0.38, 14, "serif")]
    [InlineData(1.14, 3.62, 0.92, 0.05, 15, "mono")]
    [InlineData(1.29, 1.11, 0.68, 0.04, 15, "mono")]
    [InlineData(1.14, 1.12, 0.58, 0.26, 14, "condensed")]
    [InlineData(1.14, 1.12, 0.58, 0.26, 3, null)]
    public void TheLetteringsStyleChoosesTheTypeface(double contrast, double feet, double narrow, double spread, int letters, string? style)
    {
        Assert.Equal(style, PictureFace.Style(new FaceReading(contrast, feet, narrow, spread, letters, 1, 0)));
    }

    [Fact]
    public void ACurveIsMeasuredAsDrawn()
    {
        // Letters set 80 px deep along an arc read a bend of 0.26 with writing 0.045 of the frame high.
        Assert.InRange(PictureFace.Sag(new FaceReading(1, 1, 0.7, 0.2, 7, 1, 0.26), 0.045), 0.070, 0.078);
        Assert.Equal(0, PictureFace.Sag(new FaceReading(1, 1, 0.7, 0.2, 7, 1, 0.01), 0.045));
    }

    [Fact]
    public void LettersAlongAnArcReadTheirBend()
    {
        // Twelve block letters, the middle ones 20 rows lower than the ends.
        const int w = 600, h = PictureFace.Height;
        var luma = new byte[w * h];
        for (var k = 0; k < 12; k++)
        {
            var u = (k - 5.5) / 5.5;
            var top = 20 + (int)Math.Round(20 * (1 - (u * u)));
            for (var y = top; y < top + 36; y++)
            {
                for (var x = 20 + (k * 48); x < 20 + (k * 48) + 30; x++)
                {
                    var stroke = x < 20 + (k * 48) + 6 || y < top + 5 || y >= top + 31 || x >= 20 + (k * 48) + 24;
                    if (stroke)
                    {
                        luma[(y * w) + x] = 255;
                    }
                }
            }
        }

        var reading = PictureFace.Read(luma, w, h);
        Assert.NotNull(reading);
        Assert.Equal(12, reading!.Letters);
        Assert.True(reading.Bend > PictureFace.FlatBend, reading.ToString());
        // Evenly spaced boxes read as a typewriter's.
        Assert.True(reading.Spread < PictureFace.MonoSpread, reading.ToString());
    }

    [Fact]
    public void ASignPartlyHiddenKeepsItsPlaceAndTheTranslationIsCut()
    {
        var moments = SignPlacing.TrackMoments(0, 2_000);
        TextBox At(double x, double length) => new(x, 0.4, length, 0.05, 0, 0xFFFFFF, 0, 3);
        // A still sign 0.3 long at x 0.5; for two moments its right half is hidden (seen 0.35 to 0.5).
        var found = moments.Select((m, i) => (IReadOnlyList<TextBox>)new List<TextBox>
        {
            i is 2 or 3 ? At(0.425, 0.15) : At(0.5, 0.3),
        }).ToList();
        var place = SignPlacing.Track(0, 2_000, moments, found)!;
        Assert.NotNull(place);
        var hidden = place.Path!.Where(p => p.Length == 5).ToList();
        Assert.Equal(2, hidden.Count);
        // Its centre stays where the sign is; the part seen is its left half.
        Assert.All(hidden, p => Assert.InRange(p[1], 0.49, 0.51));
        Assert.All(hidden, p => Assert.Equal(0, p[3], 2));
        Assert.All(hidden, p => Assert.Equal(0.5, p[4], 2));
        Assert.Equal(0.3, place.Length, 2);
    }
}
