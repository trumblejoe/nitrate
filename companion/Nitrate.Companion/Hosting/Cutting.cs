using System.Runtime.InteropServices;
using System.Security.Cryptography;
using Microsoft.Extensions.Logging;
using Microsoft.ML.OnnxRuntime;
using Microsoft.ML.OnnxRuntime.Tensors;

namespace Nitrate.Companion.Hosting;

/// <summary>
/// Cutting a title's characters (or machines, or whatever stands in front) out of its own pictures,
/// for the apps' title themes (the logic's Cutouts): the segmentation model BiRefNet lite (MIT),
/// run on the CPU through ONNX Runtime (MIT). In the shell, because ONNX Runtime's native library
/// loads from a file beside the plugin and stays loaded, which a swapped logic can't do. The model is
/// downloaded once, on first use, from Nitrate's "companion-models" GitHub release, checked against
/// its SHA-256.
/// </summary>
public interface ICutting
{
    /// <summary>The side of the square picture the model reads (RGB) and the mask it gives back.</summary>
    int Size { get; }

    /// <summary>Gets the model ready (downloading it the first time): null when ready, else why it can't cut.</summary>
    Task<string?> PrepareAsync(CancellationToken cancellationToken);

    /// <summary>
    /// How sure the model is that each pixel of <paramref name="rgb"/> (<see cref="Size"/> square,
    /// 8-bit RGB, row by row) belongs to what stands in front: 0 to 255 per pixel. Call
    /// <see cref="PrepareAsync"/> first.
    /// </summary>
    Task<byte[]> MaskAsync(byte[] rgb, CancellationToken cancellationToken);
}

/// <summary>The shell's <see cref="ICutting"/>: one model, one picture at a time.</summary>
public sealed class Cutting : ICutting, IDisposable
{
    /// <summary>BiRefNet lite as ONNX (ZhengPeng7/BiRefNet_lite, MIT; onnx-community's export, 32-bit floats).</summary>
    public static readonly (string Name, string Sha256) Model = ("birefnet-lite.onnx", "5600024376f572a557870a5eb0afb1e5961636bef4e1e22132025467d0f03333");

    private const int Side = 1024;
    private static readonly float[] Mean = { 0.485f, 0.456f, 0.406f };
    private static readonly float[] Deviation = { 0.229f, 0.224f, 0.225f };
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromMinutes(20) };
    private static int _resolverSet;

    private readonly string _folder;
    private readonly ILogger _log;
    private readonly Func<string, string, CancellationToken, Task>? _download;
    private readonly SemaphoreSlim _gate = new(1, 1);
    private InferenceSession? _session;

    /// <summary>Initializes a new instance of the <see cref="Cutting"/> class.</summary>
    /// <param name="folder">Where the model is kept (the server's data folder).</param>
    /// <param name="log">The log.</param>
    /// <param name="download">Fetches a URL to a file (tests); by default over HTTPS.</param>
    public Cutting(string folder, ILogger log, Func<string, string, CancellationToken, Task>? download = null)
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
            var why = await ModelFiles.EnsureAsync(_folder, Model, "segmentation", _download, Http, _log, cancellationToken).ConfigureAwait(false);
            if (why != null)
            {
                return why;
            }

            try
            {
                FindNativeLibrary();
                var options = new SessionOptions
                {
                    GraphOptimizationLevel = GraphOptimizationLevel.ORT_ENABLE_ALL,
                    // Half the cores at most: a cutout is made in the background while people watch.
                    IntraOpNumThreads = Math.Max(1, Math.Min(4, Environment.ProcessorCount / 2)),
                };
                _session = new InferenceSession(Path.Combine(_folder, Model.Name), options);
                return null;
            }
            catch (Exception e) when (e is not OperationCanceledException)
            {
                _log.LogWarning(e, "Cutting: the segmentation engine could not start");
                return "The segmentation engine could not start on this server (" + e.Message + ")."; // English on purpose: the server's log and the admin's task log only
            }
        }
        finally
        {
            _gate.Release();
        }
    }

    /// <inheritdoc />
    public async Task<byte[]> MaskAsync(byte[] rgb, CancellationToken cancellationToken)
    {
        var session = _session ?? throw new InvalidOperationException("Cutting is not ready: call PrepareAsync first.");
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
                    var plane = Side * Side;
                    var buffer = input.Buffer.Span;
                    for (var i = 0; i < plane; i++)
                    {
                        for (var c = 0; c < 3; c++)
                        {
                            buffer[(c * plane) + i] = ((rgb[(i * 3) + c] / 255f) - Mean[c]) / Deviation[c];
                        }
                    }

                    cancellationToken.ThrowIfCancellationRequested();
                    var name = session.InputMetadata.Keys.First();
                    using var results = session.Run(new[] { NamedOnnxValue.CreateFromTensor(name, input) });
                    // The model's last output is the finest mask, as logits.
                    var output = results[^1].AsEnumerable<float>().ToArray();
                    var mask = new byte[plane];
                    for (var i = 0; i < plane && i < output.Length; i++)
                    {
                        mask[i] = (byte)Math.Clamp((int)MathF.Round(255f / (1f + MathF.Exp(-output[i]))), 0, 255);
                    }

                    return mask;
                },
                cancellationToken).ConfigureAwait(false);
        }
        finally
        {
            _gate.Release();
        }
    }

    /// <inheritdoc />
    public void Dispose()
    {
        _session?.Dispose();
        _gate.Dispose();
    }

    /// <summary>
    /// ONNX Runtime's native library sits beside the plugin in runtimes/&lt;platform&gt;/native/; the
    /// server's own lookup doesn't search there for a plugin, so it's pointed at the file.
    /// </summary>
    internal static void FindNativeLibrary()
    {
        if (Interlocked.Exchange(ref _resolverSet, 1) == 1)
        {
            return;
        }

        var here = Path.GetDirectoryName(typeof(Cutting).Assembly.Location) ?? string.Empty;
        var (platform, file) = RuntimeInformation.IsOSPlatform(OSPlatform.Windows) ? ("win", "onnxruntime.dll")
            : RuntimeInformation.IsOSPlatform(OSPlatform.OSX) ? ("osx", "libonnxruntime.dylib")
            : ("linux", "libonnxruntime.so");
        var arch = RuntimeInformation.ProcessArchitecture == Architecture.Arm64 ? "arm64" : "x64";
        var path = Path.Combine(here, "runtimes", platform + "-" + arch, "native", file);
        NativeLibrary.SetDllImportResolver(typeof(InferenceSession).Assembly, (name, _, _) =>
            name.StartsWith("onnxruntime", StringComparison.Ordinal) && File.Exists(path) ? NativeLibrary.Load(path) : IntPtr.Zero);
    }
}

/// <summary>The models the shell downloads once from the "companion-models" release, checked against their SHA-256.</summary>
public static class ModelFiles
{
    /// <summary>Where the models are published (a fixed release, like the plugin repository's).</summary>
    public const string ModelsUrl = "https://github.com/trumblejoe/nitrate/releases/download/companion-models/";

    /// <summary>Makes sure <paramref name="model"/> is in <paramref name="folder"/>: null when it is, else why not.</summary>
    public static async Task<string?> EnsureAsync(string folder, (string Name, string Sha256) model, string what, Func<string, string, CancellationToken, Task>? download, HttpClient http, ILogger log, CancellationToken cancellationToken)
    {
        var path = Path.Combine(folder, model.Name);
        if (File.Exists(path) && await Sha256Async(path, cancellationToken).ConfigureAwait(false) == model.Sha256)
        {
            return null;
        }

        var partial = path + ".download";
        try
        {
            log.LogInformation("Downloading the {What} model {Model}", what, model.Name);
            if (download != null)
            {
                await download(ModelsUrl + model.Name, partial, cancellationToken).ConfigureAwait(false);
            }
            else
            {
                using var response = await http.GetAsync(ModelsUrl + model.Name, HttpCompletionOption.ResponseHeadersRead, cancellationToken).ConfigureAwait(false);
                response.EnsureSuccessStatusCode();
                await using var file = File.Create(partial);
                await response.Content.CopyToAsync(file, cancellationToken).ConfigureAwait(false);
            }

            if (await Sha256Async(partial, cancellationToken).ConfigureAwait(false) != model.Sha256)
            {
                File.Delete(partial);
                return "The " + what + " model downloaded from GitHub did not match its checksum, so it was not used."; // English on purpose: the server's log and the admin's task log only
            }

            File.Move(partial, path, overwrite: true);
            return null;
        }
        catch (Exception e) when (e is HttpRequestException or IOException or TaskCanceledException && !cancellationToken.IsCancellationRequested)
        {
            log.LogWarning(e, "Could not download the {What} model {Model}", what, model.Name);
            return "The " + what + " model could not be downloaded from GitHub (" + e.Message + ")."; // English on purpose: the server's log and the admin's task log only
        }
    }

    private static async Task<string> Sha256Async(string path, CancellationToken cancellationToken)
    {
        await using var file = File.OpenRead(path);
        return Convert.ToHexStringLower(await SHA256.HashDataAsync(file, cancellationToken).ConfigureAwait(false));
    }
}
