using Microsoft.Extensions.Logging;
using Microsoft.ML.OnnxRuntime;
using Microsoft.ML.OnnxRuntime.Tensors;

namespace Nitrate.Companion.Hosting;

/// <summary>
/// Seeing what a picture shows, for the logic's clip pipeline: CLIP's image half turns a frame into
/// a vector the logic compares with its own written descriptions (what to keep out, what makes a good
/// moment). The descriptions live in the logic, so they change without a plugin update.
/// </summary>
public interface ISeeing
{
    /// <summary>The side of the square RGB picture the model reads.</summary>
    int Size { get; }

    /// <summary>Gets the model ready (downloading it the first time): null when ready, else why it can't see.</summary>
    Task<string?> PrepareAsync(CancellationToken cancellationToken);

    /// <summary>
    /// The picture's vector: <paramref name="rgb"/> is <see cref="Size"/> square, 8-bit RGB, row by
    /// row; the answer has unit length. Call <see cref="PrepareAsync"/> first.
    /// </summary>
    Task<float[]> EmbedAsync(byte[] rgb, CancellationToken cancellationToken);
}

/// <summary>The shell's <see cref="ISeeing"/>: one model, one picture at a time, on the CPU through ONNX Runtime.</summary>
public sealed class Seeing : ISeeing, IDisposable
{
    /// <summary>CLIP ViT-B/32's image model (OpenAI, MIT; Xenova's ONNX export, 8-bit weights).</summary>
    public static readonly (string Name, string Sha256) Model = ("clip-vit-b32-vision-q8.onnx", "583fd1110a514667812fee7d684952aaf82a99b959760c8d7dca7e0ab9839299");

    private const int Side = 224;
    private static readonly float[] Mean = { 0.48145466f, 0.4578275f, 0.40821073f };
    private static readonly float[] Deviation = { 0.26862954f, 0.26130258f, 0.27577711f };
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromMinutes(20) };

    private readonly string _folder;
    private readonly ILogger _log;
    private readonly Func<string, string, CancellationToken, Task>? _download;
    private readonly SemaphoreSlim _gate = new(1, 1);
    private InferenceSession? _session;

    /// <summary>Initializes a new instance of the <see cref="Seeing"/> class.</summary>
    /// <param name="folder">Where the model is kept (the server's data folder).</param>
    /// <param name="log">The log.</param>
    /// <param name="download">Fetches a URL to a file (tests); by default over HTTPS.</param>
    public Seeing(string folder, ILogger log, Func<string, string, CancellationToken, Task>? download = null)
    {
        _folder = folder;
        _log = log;
        _download = download;
    }

    /// <inheritdoc />
    public int Size => Side;

    /// <inheritdoc />
    public async Task<string?> PrepareAsync(CancellationToken cancellationToken)
    {
        await _gate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            if (_session != null)
            {
                return null;
            }

            Directory.CreateDirectory(_folder);
            var why = await ModelFiles.EnsureAsync(_folder, Model, "picture-reading", _download, Http, _log, cancellationToken).ConfigureAwait(false);
            if (why != null)
            {
                return why;
            }

            try
            {
                Cutting.FindNativeLibrary();
                var options = new SessionOptions
                {
                    GraphOptimizationLevel = GraphOptimizationLevel.ORT_ENABLE_ALL,
                    // Two threads: frames are read in the background, overnight.
                    IntraOpNumThreads = Math.Max(1, Math.Min(2, Environment.ProcessorCount / 2)),
                };
                _session = new InferenceSession(Path.Combine(_folder, Model.Name), options);
                return null;
            }
            catch (Exception e) when (e is not OperationCanceledException)
            {
                _log.LogWarning(e, "Seeing: the picture-reading engine could not start");
                return "The picture-reading engine could not start on this server (" + e.Message + ")."; // English on purpose: the server's log and the admin's task log only
            }
        }
        finally
        {
            _gate.Release();
        }
    }

    /// <inheritdoc />
    public async Task<float[]> EmbedAsync(byte[] rgb, CancellationToken cancellationToken)
    {
        var session = _session ?? throw new InvalidOperationException("Seeing is not ready: call PrepareAsync first.");
        if (rgb.Length != Side * Side * 3)
        {
            throw new ArgumentException("Expected a " + Side + " square RGB picture.", nameof(rgb));
        }

        await _gate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            return await Task.Run(
                () =>
                {
                    var input = new DenseTensor<float>(new[] { 1, 3, Side, Side });
                    Fill(rgb, input.Buffer.Span);
                    cancellationToken.ThrowIfCancellationRequested();
                    var name = session.InputMetadata.Keys.First();
                    using var results = session.Run(new[] { NamedOnnxValue.CreateFromTensor(name, input) });
                    return Unit(results[0].AsEnumerable<float>().ToArray());
                },
                cancellationToken).ConfigureAwait(false);
        }
        finally
        {
            _gate.Release();
        }
    }

    /// <summary>The model's input from 8-bit RGB: planes of red, green and blue, normalised as CLIP was trained.</summary>
    public static void Fill(byte[] rgb, Span<float> planes)
    {
        const int Plane = Side * Side;
        for (var i = 0; i < Plane; i++)
        {
            for (var c = 0; c < 3; c++)
            {
                planes[(c * Plane) + i] = ((rgb[(i * 3) + c] / 255f) - Mean[c]) / Deviation[c];
            }
        }
    }

    /// <summary>[v] scaled to unit length (unchanged when it's all zeros).</summary>
    public static float[] Unit(float[] v)
    {
        var length = MathF.Sqrt(v.Sum(x => x * x));
        return length > 0 ? v.Select(x => x / length).ToArray() : v;
    }

    /// <inheritdoc />
    public void Dispose()
    {
        _session?.Dispose();
        _gate.Dispose();
    }
}
