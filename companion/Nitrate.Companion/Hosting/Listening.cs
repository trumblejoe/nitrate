using System.Security.Cryptography;
using Microsoft.Extensions.Logging;
using Whisper.net;
using Whisper.net.LibraryLoader;

namespace Nitrate.Companion.Hosting;

/// <summary>What the speech models heard in one stretch of audio.</summary>
/// <param name="Voice">Whether a voice speaks in the stretch at all (the speech detector).</param>
/// <param name="Own">How likely it is spoken in the language asked about (the audio track's own), 0 to 1; 0 without a voice.</param>
public sealed record Heard(bool Voice, float Own);

/// <summary>
/// Listening to a title's audio (the logic's tracks tools): the speech model (whisper.cpp's tiny
/// model through Whisper.net, MIT) tells which language a line is spoken in, and the speech detector
/// (Silero, MIT) whether anyone speaks at all. In the shell, because the engine's native libraries
/// load from files beside the plugin and stay loaded, which a swapped logic can't do. The models are
/// downloaded once, on first use, from Nitrate's "companion-models" GitHub release, checked against
/// their SHA-256.
/// </summary>
public interface IListening
{
    /// <summary>Gets the models ready (downloading them the first time): null when ready, else why it can't listen.</summary>
    Task<string?> PrepareAsync(CancellationToken cancellationToken);

    /// <summary>
    /// For each stretch of <paramref name="samples"/> (16 kHz mono, -1 to 1; sample offsets), whether a
    /// voice is in it and how likely it is spoken in <paramref name="ownLanguage"/> (ISO 639-1). Call
    /// <see cref="PrepareAsync"/> first.
    /// </summary>
    Task<IReadOnlyList<Heard>> HearAsync(float[] samples, IReadOnlyList<(int Start, int End)> stretches, string ownLanguage, CancellationToken cancellationToken);
}

/// <summary>The shell's <see cref="IListening"/>: one model each, used one stretch at a time.</summary>
public sealed class Listening : IListening, IDisposable
{
    /// <summary>Where the models are published (a fixed release, like the plugin repository's).</summary>
    public const string ModelsUrl = "https://github.com/trumblejoe/nitrate/releases/download/companion-models/";

    /// <summary>The speech model: whisper.cpp's multilingual tiny model.</summary>
    public static readonly (string Name, string Sha256) SpeechModel = ("ggml-tiny.bin", "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21");

    /// <summary>The speech detector: Silero VAD 5.1.2 in whisper.cpp's format.</summary>
    public static readonly (string Name, string Sha256) VoiceModel = ("ggml-silero-v5.1.2.bin", "29940d98d42b91fbd05ce489f3ecf7c72f0a42f027e4875919a28fb4c04ea2cf");

    /// <summary>A stretch counts as having a voice with at least this much speech in it.</summary>
    public const int MinVoiceMs = 250;

    /// <summary>
    /// The model reads this much audio per line (encoder frames, 50 a second: 10 seconds) instead of
    /// its usual 30, which makes each line about three times quicker; longer lines are heard in their
    /// first 10 seconds.
    /// </summary>
    public const int AudioContext = 500;

    private const int SampleRate = 16_000;
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromMinutes(10) };

    private readonly string _folder;
    private readonly ILogger _log;
    private readonly Func<string, string, CancellationToken, Task>? _download;
    private readonly SemaphoreSlim _gate = new(1, 1);
    private WhisperFactory? _speech;
    private WhisperVadFactory? _voice;

    /// <summary>Initializes a new instance of the <see cref="Listening"/> class.</summary>
    /// <param name="folder">Where the models are kept (the server's data folder).</param>
    /// <param name="log">The log.</param>
    /// <param name="download">Fetches a URL to a file (tests); by default over HTTPS.</param>
    public Listening(string folder, ILogger log, Func<string, string, CancellationToken, Task>? download = null)
    {
        _folder = folder;
        _log = log;
        _download = download;
    }

    /// <inheritdoc />
    public async Task<string?> PrepareAsync(CancellationToken cancellationToken)
    {
        await _gate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            if (_speech != null && _voice != null)
            {
                return null;
            }

            Directory.CreateDirectory(_folder);
            foreach (var model in new[] { SpeechModel, VoiceModel })
            {
                var why = await EnsureAsync(model, cancellationToken).ConfigureAwait(false);
                if (why != null)
                {
                    return why;
                }
            }

            try
            {
                // The native libraries sit beside this assembly (runtimes/<platform>/), which the engine
                // looks for next to the path given here.
                RuntimeOptions.LibraryPath = Path.Combine(Path.GetDirectoryName(typeof(Listening).Assembly.Location) ?? string.Empty, "whisper");
                _speech ??= WhisperFactory.FromPath(Path.Combine(_folder, SpeechModel.Name));
                _voice ??= WhisperVadFactory.FromPath(Path.Combine(_folder, VoiceModel.Name));
                return null;
            }
            catch (Exception e) when (e is not OperationCanceledException)
            {
                _log.LogWarning(e, "Listening: the speech engine could not start");
                return "The speech engine could not start on this server (" + e.Message + ").";
            }
        }
        finally
        {
            _gate.Release();
        }
    }

    /// <inheritdoc />
    public async Task<IReadOnlyList<Heard>> HearAsync(float[] samples, IReadOnlyList<(int Start, int End)> stretches, string ownLanguage, CancellationToken cancellationToken)
    {
        if (_speech == null || _voice == null)
        {
            throw new InvalidOperationException("Listening is not ready: call PrepareAsync first.");
        }

        await _gate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            return await Task.Run(
                () =>
                {
                    using var detector = _voice.CreateBuilder().Build();
                    using var processor = _speech.CreateBuilder().WithThreads(Math.Max(1, Math.Min(8, Environment.ProcessorCount))).WithAudioContextSize(AudioContext).Build();
                    var heard = new List<Heard>(stretches.Count);
                    foreach (var (start, end) in stretches)
                    {
                        cancellationToken.ThrowIfCancellationRequested();
                        var from = Math.Clamp(start, 0, samples.Length);
                        var to = Math.Clamp(end, from, samples.Length);
                        var piece = samples.AsSpan(from, Math.Min(to - from, SampleRate * AudioContext / 50)).ToArray();
                        var speech = piece.Length == 0 ? TimeSpan.Zero : detector.DetectSpeech(piece).Aggregate(TimeSpan.Zero, (sum, s) => sum + (s.End - s.Start));
                        if (speech.TotalMilliseconds < MinVoiceMs)
                        {
                            heard.Add(new Heard(false, 0));
                            continue;
                        }

                        // One pass of the model per line (each pass reads a fixed 30-second window, so it
                        // costs the same however short the line): how likely the audio track's own language is.
                        var (_, own) = processor.DetectLanguageWithProbability(piece, new[] { ownLanguage });
                        heard.Add(new Heard(true, own));
                    }

                    return (IReadOnlyList<Heard>)heard;
                },
                cancellationToken).ConfigureAwait(false);
        }
        finally
        {
            _gate.Release();
        }
    }

    /// <summary>Seconds of 16 kHz audio as a sample offset.</summary>
    public static int Sample(long ms) => (int)Math.Min(int.MaxValue, ms * SampleRate / 1000);

    /// <inheritdoc />
    public void Dispose()
    {
        _speech?.Dispose();
        _voice?.Dispose();
        _gate.Dispose();
    }

    private async Task<string?> EnsureAsync((string Name, string Sha256) model, CancellationToken cancellationToken)
    {
        var path = Path.Combine(_folder, model.Name);
        if (File.Exists(path) && await Sha256Async(path, cancellationToken).ConfigureAwait(false) == model.Sha256)
        {
            return null;
        }

        var partial = path + ".download";
        try
        {
            _log.LogInformation("Listening: downloading {Model}", model.Name);
            if (_download != null)
            {
                await _download(ModelsUrl + model.Name, partial, cancellationToken).ConfigureAwait(false);
            }
            else
            {
                using var response = await Http.GetAsync(ModelsUrl + model.Name, HttpCompletionOption.ResponseHeadersRead, cancellationToken).ConfigureAwait(false);
                response.EnsureSuccessStatusCode();
                await using var file = File.Create(partial);
                await response.Content.CopyToAsync(file, cancellationToken).ConfigureAwait(false);
            }

            if (await Sha256Async(partial, cancellationToken).ConfigureAwait(false) != model.Sha256)
            {
                File.Delete(partial);
                return "The speech model downloaded from GitHub did not match its checksum, so it was not used.";
            }

            File.Move(partial, path, overwrite: true);
            return null;
        }
        catch (Exception e) when (e is HttpRequestException or IOException or TaskCanceledException && !cancellationToken.IsCancellationRequested)
        {
            _log.LogWarning(e, "Listening: could not download {Model}", model.Name);
            return "The speech model could not be downloaded from GitHub (" + e.Message + ").";
        }
    }

    private static async Task<string> Sha256Async(string path, CancellationToken cancellationToken)
    {
        await using var file = File.OpenRead(path);
        return Convert.ToHexStringLower(await SHA256.HashDataAsync(file, cancellationToken).ConfigureAwait(false));
    }
}
