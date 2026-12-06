using Nitrate.Companion.TrackFixes;
using Xunit;

namespace Nitrate.Companion.Tests;

public class PgsForcedTests
{
    private static PgsForced.Segment Seg(byte type, double seconds, params byte[] payload) => new(type, (uint)(seconds * 90_000), 0, payload);

    private static byte[] Pcs(byte state, params (ushort Id, bool Forced)[] objects)
    {
        var body = new List<byte> { 0x07, 0x80, 0x04, 0x38, 0x10, 0x00, 0x01, state, 0x00, 0x00, (byte)objects.Length };
        foreach (var (id, forced) in objects)
        {
            body.AddRange(new byte[] { (byte)(id >> 8), (byte)id, 0x00, forced ? PgsForced.ForcedFlag : (byte)0, 0x00, 0x10, 0x03, 0x00 });
        }

        return body.ToArray();
    }

    private static PgsForced.Segment[] Set(double at, byte state, bool picture, params (ushort Id, bool Forced)[] objects)
    {
        var list = new List<PgsForced.Segment> { Seg(PgsForced.Pcs, at, Pcs(state, objects)), Seg(PgsForced.Wds, at, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00) };
        if (picture)
        {
            list.Add(Seg(PgsForced.Pds, at, 0x00, 0x00, 0x01, 0x10, 0x80, 0x80, 0xFF));
            list.AddRange(objects.Select(o => Seg(PgsForced.Ods, at, (byte)(o.Id >> 8), (byte)o.Id, 0x00, 0xC0, 0x00, 0x00, 0x05, 0x00, 0x04, 0x00, 0x01, 0xAA)));
        }

        list.Add(Seg(PgsForced.End, at));
        return list.ToArray();
    }

    [Fact]
    public void OnlyTheSubtitlesMarkedForcedAreKeptEachClearedWhereTheTrackNextChanges()
    {
        var sup = PgsForced.Write(
            Set(1, 0x80, true, (0, false))
            .Concat(Set(2, 0x00, false))
            .Concat(Set(3, 0x80, true, (1, true)))
            // The track only updates the forced sign's palette here: its picture comes from earlier.
            .Concat(Set(4, 0x00, false, (1, true)))
            .Concat(Set(5, 0x00, false))
            .Concat(Set(6, 0x80, true, (2, false))));
        var (forced, shown) = PgsForced.ForcedOnly(sup);

        Assert.Equal(new (long, long)[] { (3000, 4000), (4000, 5000) }, shown);
        var segments = PgsForced.Read(forced);
        var compositions = segments.Where(s => s.Type == PgsForced.Pcs).ToList();
        // Two appearances, each written whole as a fresh start, and one clear.
        Assert.Equal(3, compositions.Count);
        Assert.All(compositions.Take(2), c => Assert.Equal(0x80, c.Payload[7]));
        Assert.All(compositions.Take(2), c => Assert.True(PgsForced.Objects(c.Payload).Single().Forced));
        Assert.Empty(PgsForced.Objects(compositions[2].Payload));
        // The update at 4 s carries the picture it borrowed from 3 s.
        Assert.Equal(2, segments.Count(s => s.Type == PgsForced.Ods));
        Assert.DoesNotContain(segments, s => s.Type == PgsForced.Ods && s.Payload[1] != 1);
    }

    [Fact]
    public void AMixedCompositionKeepsOnlyItsForcedObject()
    {
        var sup = PgsForced.Write(Set(1, 0x80, true, (0, false), (1, true)).Concat(Set(2, 0x00, false)));
        var (forced, shown) = PgsForced.ForcedOnly(sup);
        Assert.Single(shown);
        var first = PgsForced.Read(forced).First(s => s.Type == PgsForced.Pcs);
        Assert.Equal((ushort)1, PgsForced.Objects(first.Payload).Single().ObjectId);
    }

    [Fact]
    public void ATrackWithNothingForcedGivesNothing()
    {
        var sup = PgsForced.Write(Set(1, 0x80, true, (0, false)).Concat(Set(2, 0x00, false)));
        var (forced, shown) = PgsForced.ForcedOnly(sup);
        Assert.Empty(shown);
        Assert.Empty(forced);
    }
}
