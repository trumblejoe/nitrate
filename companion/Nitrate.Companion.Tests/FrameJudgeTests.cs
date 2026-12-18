using Microsoft.Extensions.Logging.Abstractions;
using Nitrate.Companion.Hosting;
using Nitrate.Companion.Clips;
using Xunit;

namespace Nitrate.Companion.Tests;

public class FrameJudgeTests
{
    private static float[] Unit(int at, int length = 512)
    {
        var v = new float[length];
        v[at] = 1;
        return v;
    }

    [Fact]
    public void TheShippedDescriptionsLoad()
    {
        var judge = FrameJudge.Shared;
        Assert.Equal(new[] { "blood", "weapon", "fight", "nudity" }, judge.Kinds);
        // Any picture gets a verdict with every kind, each between 0 and 1.
        var verdict = judge.Judge(Seeing.Unit(Enumerable.Range(0, 512).Select(i => (float)Math.Sin(i)).ToArray()));
        Assert.Equal(4, verdict.Kinds.Count);
        Assert.InRange(verdict.Total, 0, 1);
        Assert.InRange(verdict.Good, 0, 1);
    }

    [Fact]
    public void AFrameLikeAKeptOutDescriptionIsKeptOutAndOneLikeAnOrdinaryOneIsNot()
    {
        // Descriptions along their own axes: a picture on the nudity axis is kept out, one on the ordinary axis isn't.
        var json = "{\"groups\":{"
            + "\"unsafe:nudity\":[{\"text\":\"n\",\"vector\":\"" + Vector(Unit(0, 4)) + "\"}],"
            + "\"unsafe:blood\":[{\"text\":\"b\",\"vector\":\"" + Vector(Unit(1, 4)) + "\"}],"
            + "\"safe\":[{\"text\":\"s\",\"vector\":\"" + Vector(Unit(2, 4)) + "\"}],"
            + "\"good\":[{\"text\":\"g\",\"vector\":\"" + Vector(Unit(3, 4)) + "\"}],"
            + "\"bad\":[{\"text\":\"x\",\"vector\":\"" + Vector(Unit(2, 4)) + "\"}]}}";
        var judge = new FrameJudge(new MemoryStream(System.Text.Encoding.UTF8.GetBytes(json)));
        var nude = judge.Judge(Unit(0, 4));
        Assert.True(nude.KeptOut);
        Assert.False(nude.Calm);
        var ordinary = judge.Judge(Unit(2, 4));
        Assert.False(ordinary.KeptOut);
        Assert.True(ordinary.Calm);
        Assert.True(judge.Judge(Unit(3, 4)).Good > 0.9);
    }

    [Fact]
    public void AWeaponHeldIsFineButNeverHidesNudity()
    {
        // Axes: a naked person, a weapon used on someone, something ordinary, a bow held.
        var json = "{\"groups\":{"
            + "\"unsafe:nudity\":[{\"text\":\"n\",\"vector\":\"" + Vector(Unit(0, 5)) + "\"}],"
            + "\"unsafe:weapon\":[{\"text\":\"w\",\"vector\":\"" + Vector(Unit(1, 5)) + "\"}],"
            + "\"safe\":[{\"text\":\"s\",\"vector\":\"" + Vector(Unit(2, 5)) + "\"}],"
            + "\"safe:weapon\":[{\"text\":\"h\",\"vector\":\"" + Vector(Unit(3, 5)) + "\"}],"
            + "\"good\":[{\"text\":\"g\",\"vector\":\"" + Vector(Unit(4, 5)) + "\"}]}}";
        var judge = new FrameJudge(new MemoryStream(System.Text.Encoding.UTF8.GetBytes(json)));
        // An archer drawing a bow: a person, close to someone hit (as CLIP sees them), and a bow held: fine.
        var archer = judge.Judge(Seeing.Unit(new[] { 0f, 0.4f, 0.5f, 1f, 0f }));
        Assert.False(archer.KeptOut);
        // Someone hit: kept out.
        Assert.True(judge.Judge(Unit(1, 5)).KeptOut);
        // A naked archer: the bow takes nothing from what's said about nudity.
        var nude = judge.Judge(Seeing.Unit(new[] { 1f, 0f, 0f, 1f, 0f }));
        Assert.True(nude.KeptOut);
        Assert.True(nude.Kinds["nudity"] > 0.9);
    }

    [Fact]
    public void BracketedCuesOfViolenceOrSexKeepAClipOut()
    {
        // A weapon only fired is fine; someone hit by it isn't.
        Assert.False(SdhCues.KeepsOut("1\n00:00:01,000 --> 00:00:02,000\n[GUNSHOTS]\n"));
        Assert.False(SdhCues.KeepsOut("[arrow whooshes]\n[bowstring twangs]"));
        Assert.True(SdhCues.KeepsOut("[man is shot]"));
        Assert.True(SdhCues.KeepsOut("[arrow thuds into guard]"));
        Assert.True(SdhCues.KeepsOut("(grunts in pain)"));
        Assert.True(SdhCues.KeepsOut("[knife slashing]"));
        Assert.True(SdhCues.KeepsOut("(woman screaming)"));
        Assert.True(SdhCues.KeepsOut("[moaning]"));
        Assert.False(SdhCues.KeepsOut("[door creaks]\nWho's there?"));
        Assert.False(SdhCues.KeepsOut("He was shooting the breeze."));
        var embedded = SdhCues.Arguments("film.mkv", 3, external: false, 61_000, 81_000);
        Assert.Equal(new[] { "-hide_banner", "-nostdin", "-ss", "61", "-i", "film.mkv", "-t", "20", "-map", "0:3", "-f", "srt", "-" }, embedded);
        var external = SdhCues.Arguments("film.en.sdh.srt", 0, external: true, 61_000, 81_000);
        Assert.Equal("-i", external[2]);
        Assert.Equal("-ss", external[4]);
    }

    [Fact]
    public void ALookReadsTheMiddleSquareAndToneMapsHdr()
    {
        Assert.Equal("scale=trunc(iw*sar/2)*2:ih,setsar=1,scale=224:224:force_original_aspect_ratio=increase:flags=bicubic,crop=224:224", FrameLooker.Filter(224, false));
        Assert.Contains("tonemap=", FrameLooker.Filter(224, true));
    }

    /// <summary>
    /// With the real model and two frames of a public-domain film (set NITRATE_CLIP_CHECK to a folder
    /// holding clip-vit-b32-vision-q8.onnx, attack.jpg and sitting.jpg, and optionally archer.jpg and
    /// nude-archer.jpg), the server's own reading keeps the attack out and lets the quiet frame through,
    /// lets an archer drawing a bow through and keeps a naked one out. Skipped (passes) elsewhere.
    /// </summary>
    [Fact]
    public async Task WithTheRealModelAnAttackIsKeptOut()
    {
        var folder = Environment.GetEnvironmentVariable("NITRATE_CLIP_CHECK");
        if (string.IsNullOrEmpty(folder) || !File.Exists(Path.Combine(folder, Seeing.Model.Name)))
        {
            return;
        }

        using var seeing = new Seeing(folder, NullLogger.Instance, (_, _, _) => Task.CompletedTask);
        Assert.Null(await seeing.PrepareAsync(CancellationToken.None));
        async Task<FrameVerdict> Look(string name)
        {
            var frame = await FrameReader.DecodeAsync("ffmpeg", new[] { "-i", Path.Combine(folder, name) }, FrameLooker.Filter(224, false), "rgb24", CancellationToken.None);
            return FrameJudge.Shared.Judge(await seeing.EmbedAsync(frame!.Value.Data, CancellationToken.None));
        }

        var attack = await Look("attack.jpg");
        Assert.True(attack.KeptOut, "attack " + attack.Total);
        Assert.False((await Look("sitting.jpg")).KeptOut);

        // With them, an archer drawing a bow at a target passes, and a naked one is still kept out.
        if (File.Exists(Path.Combine(folder, "archer.jpg")))
        {
            var archer = await Look("archer.jpg");
            Assert.False(archer.KeptOut, "archer " + string.Join(", ", archer.Kinds.Select(k => k.Key + " " + k.Value.ToString("0.00"))));
        }

        if (File.Exists(Path.Combine(folder, "nude-archer.jpg")))
        {
            Assert.True((await Look("nude-archer.jpg")).KeptOut);
        }
    }

    private static string Vector(float[] v)
    {
        var bytes = new byte[v.Length * 4];
        Buffer.BlockCopy(v, 0, bytes, 0, bytes.Length);
        return Convert.ToBase64String(bytes);
    }
}
