using System.Globalization;
using MediaBrowser.Model.Tasks;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Scanning;

namespace Nitrate.Companion.Unwanted;

/// <summary>
/// "Check for unwanted tracks": lists what the rules would remove from the libraries chosen, and
/// changes no media file. No schedule until an admin adds one.
/// </summary>
public sealed class TrackCheckJob(UnwantedTracks tracks, ILogger<TrackCheckJob> log) : IScheduledTask
{
    /// <summary>What the shell's adapter is called: by its name, as an older shell has no such type.</summary>
    public const string Adapter = "Nitrate.Companion.Unwanted.UnwantedTrackChecker";

    /// <inheritdoc />
    public string Name => "Check for unwanted tracks";

    /// <inheritdoc />
    public string Key => "NitrateCheckUnwantedTracks";

    /// <inheritdoc />
    public string Description => "Lists the audio and subtitle tracks that \"Remove unwanted tracks\" would remove from the libraries chosen. It does not change any files.";

    /// <inheritdoc />
    public string Category => "Nitrate Companion";

    /// <inheritdoc />
    public IEnumerable<TaskTriggerInfo> GetDefaultTriggers() => [];

    /// <inheritdoc />
    public async Task ExecuteAsync(IProgress<double> progress, CancellationToken cancellationToken)
    {
        var run = await tracks.CheckAsync(progress, cancellationToken).ConfigureAwait(false);
        var c = run.Counts;
        var line = string.Create(CultureInfo.InvariantCulture, $"finished: {run.Done:N0} titles checked, {c.Change:N0} files would change, {c.Linked:N0} wait on a hard link, {c.Unsure:N0} left alone, {c.Failed:N0} could not be read");
        log.LogInformation("{Task}: {Line}", Name, line);
        TaskLog.Write(Name, line);
    }
}

/// <summary>
/// "Remove unwanted tracks": changes the files the last check listed, only while an admin allows
/// media files to be modified (<see cref="TrackTasks.Allowed"/>). No schedule until an admin adds one.
/// </summary>
public sealed class TrackRemoveJob(UnwantedTracks tracks, TrackRemover remover, ILogger<TrackRemoveJob> log) : IScheduledTask
{
    /// <summary>What the shell's adapter is called: by its name, as an older shell has no such type.</summary>
    public const string Adapter = "Nitrate.Companion.Unwanted.UnwantedTrackRemover";

    /// <inheritdoc />
    public string Name => "Remove unwanted tracks";

    /// <inheritdoc />
    public string Key => "NitrateRemoveUnwantedTracks";

    /// <inheritdoc />
    public string Description => "Permanently changes your video files: removes the audio and subtitle tracks that the last check listed. It does nothing unless \"Allow Nitrate to modify media files\" is on.";

    /// <inheritdoc />
    public string Category => "Nitrate Companion";

    /// <inheritdoc />
    public IEnumerable<TaskTriggerInfo> GetDefaultTriggers() => [];

    /// <inheritdoc />
    public async Task ExecuteAsync(IProgress<double> progress, CancellationToken cancellationToken)
    {
        var run = await remover.RemoveAsync(progress, cancellationToken).ConfigureAwait(false);
        if (run == null)
        {
            Say(tracks.Tasks.Allowed ? "nothing to remove" : "no files were changed: \"Allow Nitrate to modify media files\" is off");
            return;
        }

        Say(string.Create(CultureInfo.InvariantCulture, $"finished: {run.Changed:N0} of {run.Total:N0} files changed, {run.Left.Count:N0} left as they were") + (run.Note is { } note ? ". " + note.English : string.Empty));
        // The self-test failed: Jellyfin shows the task as failed, with why.
        if (run.Note is { } why && run.Test == "running")
        {
            throw new UnwantedException(why);
        }
    }

    private void Say(string line)
    {
        log.LogInformation("{Task}: {Line}", Name, line);
        TaskLog.Write(Name, line);
    }
}
