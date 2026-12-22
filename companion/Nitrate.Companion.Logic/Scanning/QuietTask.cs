using MediaBrowser.Model.Tasks;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Tracks;

namespace Nitrate.Companion.Scanning;

/// <summary>
/// A nightly task that reads media files, run only while nobody is watching: stopped as someone
/// starts, and run again once they stop, over what it hadn't done (results are kept per file).
/// </summary>
public sealed class QuietTask(IScheduledTask task, Func<bool> watching, TimeSpan lookEvery, ILogger log) : IScheduledTask
{
    /// <inheritdoc />
    public string Name => task.Name;

    /// <inheritdoc />
    public string Key => task.Key;

    /// <inheritdoc />
    public string Description => task.Description;

    /// <inheritdoc />
    public string Category => task.Category;

    /// <inheritdoc />
    public IEnumerable<TaskTriggerInfo> GetDefaultTriggers() => task.GetDefaultTriggers();

    /// <inheritdoc />
    public Task ExecuteAsync(IProgress<double> progress, CancellationToken cancellationToken) => NewTitleWork.WhileNobodyWatchesAsync(
        token => task.ExecuteAsync(progress, token),
        watching,
        lookEvery,
        () =>
        {
            log.LogInformation("{Task}: waits while someone is watching", task.Name);
            TaskLog.Write(task.Name, "waits while someone is watching");
        },
        cancellationToken);
}
