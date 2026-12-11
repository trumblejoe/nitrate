namespace Nitrate.Companion.Scanning;

/// <summary>One line of the nightly tasks' log, as the settings page's Activity tab shows it.</summary>
/// <param name="At">When.</param>
/// <param name="Task">The task's log prefix ("Credit scenes", "Black bars").</param>
/// <param name="Level">"info" or "warning".</param>
/// <param name="Text">The line, without its prefix.</param>
public record TaskLogLine(DateTimeOffset At, string Task, string Level, string Text);

/// <summary>
/// The last lines the Companion's nightly tasks wrote to Jellyfin's log (when they started and
/// finished, each title they read, slow and failed titles), kept in memory for the settings page's
/// Activity tab (<c>GET /Nitrate/Tasks/Log</c>, administrators), so what's going on can be seen
/// without opening the server's log files. Lost when the server restarts or the logic updates.
/// </summary>
public static class TaskLog
{
    /// <summary>Lines kept.</summary>
    public const int Kept = 400;

    private static readonly LinkedList<TaskLogLine> Lines = new();

    /// <summary>Keeps one line.</summary>
    public static void Write(string task, string text, bool warning = false)
    {
        lock (Lines)
        {
            Lines.AddFirst(new TaskLogLine(DateTimeOffset.UtcNow, task, warning ? "warning" : "info", text));
            while (Lines.Count > Kept)
            {
                Lines.RemoveLast();
            }
        }
    }

    /// <summary>The lines kept, newest first.</summary>
    public static IReadOnlyList<TaskLogLine> Recent()
    {
        lock (Lines)
        {
            return Lines.ToList();
        }
    }
}
