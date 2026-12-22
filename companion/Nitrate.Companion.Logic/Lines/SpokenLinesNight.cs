using MediaBrowser.Model.Tasks;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.Lines;

/// <summary>
/// The nightly "Index spoken lines" as the server runs it: theme songs kept for details pages first
/// (short: <see cref="Nitrate.Companion.Themes.ThemeKeeper"/>), then the subtitles read (<see cref="LineIndexJob"/>),
/// then the pictures of new titles not read as they were added, for smart subtitle styling (<see cref="Nitrate.Companion.TrackFixes.PictureLines"/>),
/// until done. The task keeps the line indexer's name and key.
/// </summary>
public class SpokenLinesNight : IScheduledTask
{
    private readonly LineIndexJob _lines;
    private readonly Nitrate.Companion.TrackFixes.PictureLines _pictures;
    private readonly Nitrate.Companion.Themes.ThemeKeeper _themes;
    private readonly Nitrate.Companion.Stills.StillKeeper _stills;
    private readonly ILogger<SpokenLinesNight> _log;

    /// <summary>Initializes a new instance of the <see cref="SpokenLinesNight"/> class.</summary>
    public SpokenLinesNight(LineIndexJob lines, Nitrate.Companion.TrackFixes.PictureLines pictures, Nitrate.Companion.Themes.ThemeKeeper themes, Nitrate.Companion.Stills.StillKeeper stills, ILogger<SpokenLinesNight> log)
    {
        _lines = lines;
        _pictures = pictures;
        _themes = themes;
        _stills = stills;
        _log = log;
    }

    /// <inheritdoc />
    public string Name => _lines.Name;

    /// <inheritdoc />
    public string Key => _lines.Key;

    /// <inheritdoc />
    public string Description => _lines.Description + " Then, for titles added and not read yet, reads where signs are, when writing sits low in the picture and where scenes cut, for smart subtitle styling. Also keeps a short copy of each title's theme music.";

    /// <inheritdoc />
    public string Category => _lines.Category;

    /// <inheritdoc />
    public IEnumerable<TaskTriggerInfo> GetDefaultTriggers() => _lines.GetDefaultTriggers();

    /// <inheritdoc />
    public async Task ExecuteAsync(IProgress<double> progress, CancellationToken cancellationToken)
    {
        try
        {
            // Catch up's kept pictures past their time let go (no media file is opened).
            _stills.Tidy();
        }
        catch (Exception e)
        {
            _log.LogWarning("Catch up: tidying the kept pictures stopped: {Message}", e.Message);
        }

        try
        {
            await _themes.NightAsync(cancellationToken).ConfigureAwait(false);
        }
        catch (OperationCanceledException)
        {
            throw;
        }
        catch (Exception e)
        {
            _log.LogWarning("Theme songs: the night's copying stopped: {Message}", e.Message);
        }

        await _lines.ExecuteAsync(new Progress<double>(p => progress.Report(p * 0.9)), cancellationToken).ConfigureAwait(false);
        try
        {
            await _pictures.NightAsync(cancellationToken).ConfigureAwait(false);
        }
        catch (OperationCanceledException)
        {
            throw;
        }
        catch (Exception e)
        {
            _log.LogWarning("Smart subtitles: the night's picture reading stopped: {Message}", e.Message);
        }

        progress.Report(100);
    }
}
