using Nitrate.Companion.Clips;
using Xunit;

namespace Nitrate.Companion.Tests;

public class ClipFramingTests
{
    private const int Size = 100;

    // A mask with a figure filling [left, right) across and [top, bottom) down.
    private static byte[] Figure(int left, int right, int top, int bottom)
    {
        var mask = new byte[Size * Size];
        for (var r = top; r < bottom; r++)
        {
            for (var c = left; c < right; c++)
            {
                mask[(r * Size) + c] = 255;
            }
        }

        return mask;
    }

    [Fact]
    public void TheFocusSitsInTheMiddleOfTheFigureAcrossAndNearItsTopDown()
    {
        // A person standing on the right third, from 20% to 100% of the way down.
        var focus = ClipFocusRules.Of(new[] { Figure(70, 90, 20, 100) }, Size);
        Assert.NotNull(focus);
        Assert.Equal(0.8, focus!.Value.X, 2);
        Assert.Equal(0.44, focus.Value.Y, 2);
    }

    [Fact]
    public void FramesWithMoreFigureCountForMoreAndEmptyOrFullOnesForNothing()
    {
        var big = Figure(0, 40, 0, 100);     // 40% of the frame, on the left
        var small = Figure(80, 90, 40, 50);  // 1% of the frame, on the right
        var focus = ClipFocusRules.Of(new[] { big, small, new byte[Size * Size], Figure(0, 100, 0, 100) }, Size);
        Assert.NotNull(focus);
        Assert.True(focus!.Value.X < 0.3, $"x {focus.Value.X}");

        Assert.Null(ClipFocusRules.Of(new[] { new byte[Size * Size] }, Size));
        Assert.Null(ClipFocusRules.Of(new[] { Figure(0, 100, 0, 100) }, Size));
        Assert.Null(ClipFocusRules.Of(Array.Empty<byte[]>(), Size));
    }
}
