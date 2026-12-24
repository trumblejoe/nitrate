using System.Globalization;
using Nitrate.Companion.Credits;
using Nitrate.Companion.Intros;
using Nitrate.Companion.Scanning;

namespace Nitrate.Companion.Skips;

/// <summary>
/// One skip mark's state for one title (an intro, a recap, the final credits), for the admins'
/// skip-marks overview (<c>/Nitrate/Skips</c>).
/// </summary>
/// <param name="State">
/// <c>found</c>; <c>none</c> (read, nothing there); <c>rejected</c> (people said it was wrong);
/// <c>notYet</c> (not read yet); <c>missing</c> (the file isn't on disk); <c>unreadable</c> (ffmpeg
/// couldn't read it: <paramref name="Why"/>); <c>alone</c> (the only episode of its season here:
/// nothing to compare an intro with); <c>short</c> (too short to have credits worth reading).
/// </param>
/// <param name="StartMs">Where it starts (found).</param>
/// <param name="EndMs">Where it ends (found).</param>
/// <param name="Why">Why there's none, in a few words.</param>
public record SkipMark(string State, long? StartMs = null, long? EndMs = null, Said? Why = null)
{
    /// <summary>Found.</summary>
    public const string Found = "found";

    /// <summary>Read, nothing there.</summary>
    public const string None = "none";

    /// <summary>People said it was wrong.</summary>
    public const string Rejected = "rejected";

    /// <summary>Not read yet.</summary>
    public const string NotYet = "notYet";

    /// <summary>The file isn't on disk.</summary>
    public const string Missing = "missing";

    /// <summary>ffmpeg couldn't read it.</summary>
    public const string Unreadable = "unreadable";

    /// <summary>The only episode of its season.</summary>
    public const string Alone = "alone";

    /// <summary>Too short for credits.</summary>
    public const string Short = "short";
}

/// <summary>How many titles are in each state (<see cref="SkipMark.State"/>).</summary>
public record SkipCounts(int Found = 0, int None = 0, int NotYet = 0, int Missing = 0, int Unreadable = 0, int Rejected = 0, int Alone = 0, int Short = 0)
{
    /// <summary>The counts of [marks].</summary>
    public static SkipCounts Of(IEnumerable<SkipMark> marks)
    {
        var c = new SkipCounts();
        foreach (var m in marks)
        {
            c = m.State switch
            {
                SkipMark.Found => c with { Found = c.Found + 1 },
                SkipMark.None => c with { None = c.None + 1 },
                SkipMark.NotYet => c with { NotYet = c.NotYet + 1 },
                SkipMark.Missing => c with { Missing = c.Missing + 1 },
                SkipMark.Unreadable => c with { Unreadable = c.Unreadable + 1 },
                SkipMark.Rejected => c with { Rejected = c.Rejected + 1 },
                SkipMark.Alone => c with { Alone = c.Alone + 1 },
                _ => c with { Short = c.Short + 1 },
            };
        }

        return c;
    }
}

/// <summary>Each title's skip marks from what the nightly tasks kept.</summary>
public static class SkipMarks
{
    /// <summary>
    /// An episode's intro: what "Find intros" found for this version of its file, else why not
    /// ([failure]: its last failed read; [compared]: how many episodes its season has here).
    /// </summary>
    public static SkipMark Intro(IntroResult? result, string version, ReadFailure? failure, int compared, long runtimeMs)
    {
        if (result != null && result.Version == version)
        {
            if (result.IntroRejected)
            {
                return new SkipMark(SkipMark.Rejected, result.Intro?.StartMs, result.Intro?.EndMs, Reported);
            }

            return result.Intro is { } i
                ? new SkipMark(SkipMark.Found, i.StartMs, i.EndMs)
                : new SkipMark(SkipMark.None, Why: Said.It("skip_no_shared_audio", "no audio long enough for an intro (up to 2.5 min) shared with the neighbouring episodes in the first " + Minutes(IntroFinder.SearchMs(runtimeMs > 0 ? runtimeMs : 30 * 60_000)), MinutesNumber(IntroFinder.SearchMs(runtimeMs > 0 ? runtimeMs : 30 * 60_000))));
        }

        return Unread(failure, version) ?? (compared < 2
            ? new SkipMark(SkipMark.Alone, Why: Said.It("skip_alone", "the only episode of its season here: nothing to compare with"))
            : new SkipMark(SkipMark.NotYet, Why: Said.It("skip_waiting_intros", "waiting for tonight's Find intros")));
    }

    /// <summary>An episode's "Previously on…" recap.</summary>
    public static SkipMark Recap(IntroResult? result, string version, ReadFailure? failure)
    {
        if (result != null && result.Version == version)
        {
            if (result.RecapRejected)
            {
                return new SkipMark(SkipMark.Rejected, result.Recap?.StartMs, result.Recap?.EndMs, Reported);
            }

            return result.Recap is { } r ? new SkipMark(SkipMark.Found, r.StartMs, r.EndMs) : new SkipMark(SkipMark.None);
        }

        return Unread(failure, version) ?? new SkipMark(SkipMark.NotYet);
    }

    /// <summary>A film's or episode's final credits ([episode]: read after films, newest first, a few hours a night).</summary>
    public static SkipMark Credits(CreditResult? result, string version, ReadFailure? failure, long runtimeMs, bool episode)
    {
        if (runtimeMs > 0 && runtimeMs < CreditScanJob.MinRuntimeMs)
        {
            return new SkipMark(SkipMark.Short, Why: Said.It("skip_too_short", "shorter than 10 min"));
        }

        if (result != null && result.Version == version)
        {
            if (result.OutroRejected)
            {
                return new SkipMark(SkipMark.Rejected, result.OutroStartMs, result.OutroEndMs, Reported);
            }

            return result.OutroStartMs is { } start
                ? new SkipMark(SkipMark.Found, start, result.OutroEndMs)
                : new SkipMark(SkipMark.None, Why: Said.It("skip_no_plain_credits", "no final credits on a plain background at the end (credits over pictures are not found)"));
        }

        return Unread(failure, version) ?? new SkipMark(SkipMark.NotYet, Why: episode
            ? Said.It("skip_waiting_episode_credits", "waiting for Find scenes in the credits (episodes: newest first, " + CreditScanJob.EpisodeBudget.TotalHours.ToString("0", CultureInfo.InvariantCulture) + " h a night)", CreditScanJob.EpisodeBudget.TotalHours.ToString("0", CultureInfo.InvariantCulture))
            : Said.It("skip_waiting_credits", "waiting for tonight's Find scenes in the credits"));
    }

    /// <summary>Why a title wasn't read, from its last failed read; null when it simply hasn't been yet.</summary>
    private static SkipMark? Unread(ReadFailure? failure, string version) => failure switch
    {
        { Missing: true } => new SkipMark(SkipMark.Missing, Why: ReadFailures.NotOnDisk),
        { } f when f.Version == version => new SkipMark(SkipMark.Unreadable, Why: f.Said ?? Said.It("read_failed_unsaid", "could not be read")),
        _ => null,
    };

    /// <summary>Why a mark was dropped.</summary>
    private static readonly Said Reported = Said.It("skip_reported_wrong", "people reported that the one found was wrong");

    /// <summary>"10", "3.5" (minutes, for a Said's value).</summary>
    public static string MinutesNumber(long ms) => (ms / 60_000.0).ToString("0.#", CultureInfo.InvariantCulture);

    /// <summary>"10 min", "3.5 min".</summary>
    public static string Minutes(long ms) => (ms / 60_000.0).ToString("0.#", CultureInfo.InvariantCulture) + " min";
}
