using Microsoft.Extensions.Logging.Abstractions;
using Nitrate.Companion.Hosting;
using Nitrate.Companion.TrackFixes;
using Xunit;

namespace Nitrate.Companion.Tests;

public class ListeningTests
{
    private static RawCue Cue(long start, long end, string text = "Some words") => new(start, end, text);

    private static Heard Voice(float own) => new(true, own);

    [Fact]
    public void CollectorKeepsOnlyTheWantedStretchesAcrossReads()
    {
        // Stretches 2..5 and 8..12 of a 0..15 stream, read in reads of 4 samples.
        var collector = AudioCollector.For(new[] { (8, 12), (2, 5) });
        var stream = Enumerable.Range(0, 15).Select(i => (float)i).ToArray();
        for (var at = 0; at < stream.Length && !collector.Done(at); at += 4)
        {
            collector.Add(at, stream.AsSpan(at, Math.Min(4, stream.Length - at)));
        }

        // In the order asked for: 8..11 first, then 2..4.
        Assert.Equal(new float[] { 8, 9, 10, 11, 2, 3, 4 }, collector.Samples);
        Assert.Equal(new[] { (0, 4), (4, 7) }, collector.Stretches);
        Assert.True(collector.Done(12));
        Assert.False(collector.Done(11));
    }

    [Fact]
    public void ListensOnlyToSpokenLinesLongEnoughAndNotPickedYet()
    {
        var picked = Cue(0, 2000, "Already from the subtitles");
        var full = new[] { picked, Cue(3000, 3300, "Hey!"), Cue(4000, 6000, "[door slams]"), Cue(7000, 9000, "♪ la la ♪"), Cue(10000, 12000, "A real line") };
        var listen = TrackPicking.ToListen(full, new[] { new PickedCue(picked, "matches an existing forced track") });
        Assert.Equal(new[] { full[4] }, listen);
    }

    [Fact]
    public void LinesHeardInAnotherLanguageFillTheGaps()
    {
        var lines = new (RawCue, Heard)[]
        {
            (Cue(0, 2000), Voice(0.9f)),
            (Cue(3000, 5000), Voice(0.02f)),
            // An invented language: nothing is very likely, but English is not.
            (Cue(6000, 8000), Voice(0.05f)),
            // Unsure: English somewhat likely.
            (Cue(9000, 11000), Voice(0.3f)),
            (Cue(12000, 14000), new Heard(false, 0)),
            (Cue(15000, 17000), Voice(0.95f)),
            (Cue(18000, 20000), Voice(0.95f)),
        };
        var picked = TrackPicking.ForeignByListening(lines);
        Assert.Equal(new long[] { 3000, 6000 }, picked.Select(p => p.Cue.StartMs));
        Assert.All(picked, p => Assert.Equal(TrackPicking.HeardForeign, p.Why));
    }

    [Fact]
    public void MostLinesForeignMeansTheWrongAudioWasHeard()
    {
        var lines = Enumerable.Range(0, 10).Select(i => (Cue(i * 3000, (i * 3000) + 2000), i < 7 ? Voice(0.01f) : Voice(0.9f))).ToList();
        Assert.Empty(TrackPicking.ForeignByListening(lines));
    }

    [Fact]
    public void LanguagesAreNamedAsTheSpeechModelNamesThem()
    {
        Assert.Equal("en", TrackFixer.Language1("eng"));
        Assert.Equal("ja", TrackFixer.Language1("jpn"));
        Assert.Equal("es", TrackFixer.Language1("spa"));
        Assert.Null(TrackFixer.Language1("und"));
        Assert.Null(TrackFixer.Language1(null));
    }

    [Fact]
    public async Task AModelThatDoesNotMatchItsChecksumIsNotUsed()
    {
        var folder = Path.Combine(Path.GetTempPath(), "nitrate-listening-" + Guid.NewGuid().ToString("N"));
        try
        {
            using var listening = new Listening(folder, NullLogger.Instance, (url, to, _) => File.WriteAllTextAsync(to, "not a model"));
            var why = await listening.PrepareAsync(CancellationToken.None);
            Assert.Contains("did not match its checksum", why);
            Assert.False(File.Exists(Path.Combine(folder, Listening.SpeechModel.Name)));
        }
        finally
        {
            if (Directory.Exists(folder))
            {
                Directory.Delete(folder, true);
            }
        }
    }

    /// <summary>
    /// The real models on real speech, run by hand: NITRATE_SPEECH names a folder with the two models
    /// and en/es/fr/invented/noise .f32 clips (16 kHz mono floats, e.g. from espeak-ng and ffmpeg).
    /// Without it (on CI, which has no models) this passes without listening.
    /// </summary>
    [Fact]
    public async Task TheRealModelsTellLanguagesAndVoices()
    {
        var folder = Environment.GetEnvironmentVariable("NITRATE_SPEECH");
        if (string.IsNullOrEmpty(folder))
        {
            return;
        }

        using var listening = new Listening(folder, NullLogger.Instance, (url, to, _) => throw new InvalidOperationException("the models should already be there"));
        Assert.Null(await listening.PrepareAsync(CancellationToken.None));
        var clips = new[] { "en", "es", "fr", "invented", "noise" };
        var samples = new List<float>();
        var stretches = new List<(int Start, int End)>();
        foreach (var clip in clips)
        {
            var bytes = await File.ReadAllBytesAsync(Path.Combine(folder, clip + ".f32"));
            var floats = System.Runtime.InteropServices.MemoryMarshal.Cast<byte, float>(bytes).ToArray();
            stretches.Add((samples.Count, samples.Count + floats.Length));
            samples.AddRange(floats);
        }

        var clock = System.Diagnostics.Stopwatch.StartNew();
        var heard = await listening.HearAsync(samples.ToArray(), stretches, "en", CancellationToken.None);
        Console.WriteLine($"heard {clips.Length} clips in {clock.ElapsedMilliseconds} ms");
        var byClip = clips.Zip(heard).ToDictionary(x => x.First, x => x.Second);
        foreach (var (clip, h) in byClip)
        {
            Console.WriteLine($"{clip}: voice {h.Voice}, English {h.Own:0.00}");
        }

        Assert.True(byClip["en"].Voice);
        Assert.True(byClip["en"].Own > 0.5f);
        Assert.True(byClip["es"].Own <= TrackPicking.OwnAtMost);
        Assert.True(byClip["fr"].Own <= TrackPicking.OwnAtMost);
        Assert.True(byClip["invented"].Own <= TrackPicking.OwnAtMost);
        Assert.False(byClip["noise"].Voice);
    }
}

public class SubtitleLanguageTests
{
    [Theory]
    [InlineData("We ride at dawn, and you will come with us.", "eng", true)]
    [InlineData("I don’t know what she just said.", "eng", true)]
    [InlineData("¿Qué estás haciendo aquí, amigo?", "eng", false)]
    [InlineData("Nous devons partir avant la nuit, c'est très dangereux.", "eng", false)]
    [InlineData("[speaking Spanish]", "eng", false)]
    [InlineData("(in Arabic)", "eng", false)]
    [InlineData("Run!", "eng", null)]
    [InlineData("Vamos, rápido, que no hay tiempo.", "spa", true)]
    [InlineData("Anything at all", "jpn", null)]
    public void ToldByCommonWords(string text, string language, bool? expected) =>
        Assert.Equal(expected, SubtitleLanguage.ReadsAs(text, language));

    [Fact]
    public void ACowboysMockingSpanishLeftAsSpokenIsNotTranslated()
    {
        // Heard as Spanish; the English track shows the Spanish as spoken: no forced line.
        Assert.False(SubtitleLanguage.ReadsAs("<i>Adiós, amigo. Hasta la vista.</i>", "eng"));
        // The same moment translated: kept.
        Assert.True(SubtitleLanguage.ReadsAs("<i>Goodbye, my friend. See you around.</i>", "eng"));
    }
}
