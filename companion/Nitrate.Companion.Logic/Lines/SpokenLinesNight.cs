using MediaBrowser.Model.Tasks;
using Microsoft.Extensions.Logging;

namespace Nitrate.Companion.Lines;

/// <summary>
/// The nightly "Index spoken lines" as the server runs it: the subtitles read (<see cref="LineIndexJob"/>),
/// then the newest titles' pictures read ahead for smart subtitle styling (<see cref="Nitrate.Companion.TrackFixes.PictureLines"/>),
/// within its own budget, then the newest titles' Blu-ray picture subtitles copied out (<see cref="Nitrate.Companion.Subtitles.PgsSubtitles"/>). The task keeps the line indexer's name and key.
/// </summary>
public class SpokenLinesNight : IScheduledTask
{
    private readonly LineIndexJob _lines;
    private readonly Nitrate.Companion.TrackFixes.PictureLines _pictures;
    private readonly Nitrate.Companion.Subtitles.PgsSubtitles _pgs;
    private readonly ILogger<SpokenLinesNight> _log;

    /// <summary>Initializes a new instance of the <see cref="SpokenLinesNight"/> class.</summary>
    public SpokenLinesNight(LineIndexJob lines, Nitrate.Companion.TrackFixes.PictureLines pictures, Nitrate.Companion.Subtitles.PgsSubtitles pgs, ILogger<SpokenLinesNight> log)
    {
        _lines = lines;
        _pictures = pictures;
        _pgs = pgs;
        _log = log;
    }

    /// <inheritdoc />
    public string Name => _lines.Name;

    /// <inheritdoc />
    public string Key => _lines.Key;

    /// <inheritdoc />
    public string Description => _lines.Description + " Then reads where the newest titles' signs are, and when writing sits low in the picture, for smart subtitle styling, and copies out the newest titles' Blu-ray picture subtitles so they are ready to play.";

    /// <inheritdoc />
    public string Category => _lines.Category;

    /// <inheritdoc />
    public IEnumerable<TaskTriggerInfo> GetDefaultTriggers() => _lines.GetDefaultTriggers();

    /// <inheritdoc />
    public async Task ExecuteAsync(IProgress<double> progress, CancellationToken cancellationToken)
    {
        await _lines.ExecuteAsync(new Progress<double>(p => progress.Report(p * 0.8)), cancellationToken).ConfigureAwait(false);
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

        progress.Report(90);
        try
        {
            await _pgs.NightAsync(cancellationToken).ConfigureAwait(false);
        }
        catch (OperationCanceledException)
        {
            throw;
        }
        catch (Exception e)
        {
            _log.LogWarning("Picture subtitles: the night's copying stopped: {Message}", e.Message);
        }

        progress.Report(100);
    }
}
