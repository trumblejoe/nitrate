using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using Nitrate.Companion.Moments;
using Nitrate.Companion.Openings;
using Nitrate.Companion.Storage;

namespace Nitrate.Companion.Clips;

/// <summary>
/// The rules every kind made overnight follows (openings, moments and cutouts), apart from the
/// server so they can be tested.
/// </summary>
public static class TitleClipRules
{
    /// <summary>
    /// Whether someone has reached a place in an episode: watched it, or stopped past [atMs] in it.
    /// Everything taken from an episode (a later moment, a frame's cutout) is shown to a person only
    /// once they have; [atMs] 0 (not known) asks for the episode watched.
    /// </summary>
    public static bool Reached(bool played, long positionMs, long atMs) =>
        played || (atMs > 0 && positionMs >= atMs);

    /// <summary>
    /// What plays behind a show: the latest later moment the person has reached, else its opening,
    /// else its first moment; a film's moment ([opening] null). Each given only when ready, not hidden
    /// by the person, and calm enough when asked for.
    /// </summary>
    public static T? Pick<T>(T? opening, T? first, IEnumerable<(T Clip, int Season, int Number)> reachedLater)
        where T : class =>
        reachedLater.OrderBy(m => m.Season).ThenBy(m => m.Number).Select(m => m.Clip).LastOrDefault() ?? opening ?? first;
}

/// <summary>
/// Clips each person chose "Hide for me" for: never played for them, still for everyone else. Kept in
/// the database by person (results kind <c>cliphidden</c>), at most <see cref="Most"/> each.
/// </summary>
public sealed class HiddenClips
{
    /// <summary>The most kept for one person (the oldest go first).</summary>
    public const int Most = 500;

    private const string Kind = "cliphidden";

    private readonly CompanionDb? _db;
    private readonly Dictionary<Guid, List<string>> _hidden;
    private readonly object _lock = new();

    /// <summary>Initializes a new instance of the <see cref="HiddenClips"/> class ([db] null: in memory only).</summary>
    public HiddenClips(CompanionDb? db)
    {
        _db = db;
        _hidden = db?.Results<List<string>>(Kind) ?? new();
    }

    /// <summary>Whether [user] hid clip [id].</summary>
    public bool IsHidden(Guid user, string id)
    {
        lock (_lock)
        {
            return _hidden.TryGetValue(user, out var ids) && ids.Contains(id);
        }
    }

    /// <summary>Hides clip [id] for [user], forgetting their hidden clips that no longer exist ([exists]).</summary>
    public void Hide(Guid user, string id, Func<string, bool> exists)
    {
        lock (_lock)
        {
            var ids = (_hidden.GetValueOrDefault(user) ?? new()).Where(exists).Where(i => i != id).Append(id).ToList();
            Keep(user, ids.Skip(Math.Max(0, ids.Count - Most)).ToList());
        }
    }

    /// <summary>Shows [user] the clips among [ids] they hid again; how many.</summary>
    public int Unhide(Guid user, IEnumerable<string> ids)
    {
        lock (_lock)
        {
            if (_hidden.GetValueOrDefault(user) is not { } held)
            {
                return 0;
            }

            var set = ids.ToHashSet();
            var left = held.Where(i => !set.Contains(i)).ToList();
            Keep(user, left);
            return held.Count - left.Count;
        }
    }

    private void Keep(Guid user, List<string> ids)
    {
        _hidden[user] = ids;
        if (ids.Count == 0)
        {
            _hidden.Remove(user);
            _db?.DeleteResults(Kind, new[] { user });
        }
        else
        {
            _db?.PutResult(Kind, user, ids);
        }
    }
}

/// <summary>One clip of a title, wherever it's kept.</summary>
/// <param name="Kind">"opening" or "moment".</param>
/// <param name="Clip">Its record.</param>
/// <param name="Store">The store keeping it.</param>
/// <param name="Episode">The episode it's from, for a show's.</param>
/// <param name="First">The title's first moment (always reached).</param>
public sealed record TitleClipHeld(string Kind, OpeningClip Clip, OpeningStore Store, Episode? Episode, bool First);

/// <summary>
/// Every clip of a title together (its opening, first moment and later moments) and which one plays
/// for a person (<see cref="TitleClipRules"/>), shared by the apps' answer and the overview.
/// </summary>
public sealed class TitleClipChoice
{
    private readonly OpeningStore _openings;
    private readonly MomentStore _moments;
    private readonly HiddenClips _hidden;
    private readonly TitleSwitches _switches;
    private readonly ILibraryManager _library;
    private readonly IUserDataManager _userData;

    /// <summary>Initializes a new instance of the <see cref="TitleClipChoice"/> class.</summary>
    public TitleClipChoice(OpeningStore openings, MomentStore moments, HiddenClips hidden, TitleSwitches switches, ILibraryManager library, IUserDataManager userData)
    {
        _openings = openings;
        _moments = moments;
        _hidden = hidden;
        _switches = switches;
        _library = library;
        _userData = userData;
    }

    /// <summary>The show or film [item] stands for (an episode's or season's show).</summary>
    public static BaseItem? TitleOf(BaseItem? item) => item switch
    {
        Movie m => m,
        Series s => s,
        Season s => s.Series,
        Episode e => e.Series,
        _ => null,
    };

    /// <summary>The usual season and episode shorthand ("S1E2") of an episode.</summary>
    public static string EpisodeLabel(BaseItem episode) =>
        "S" + (episode.ParentIndexNumber ?? 0) + "E" + (episode.IndexNumber ?? 0); // English on purpose: the usual season and episode shorthand, the same in every language Nitrate may add

    /// <summary>Whether [user] has reached [atMs] in [episode] (<see cref="TitleClipRules.Reached"/>).</summary>
    public bool Reached(User user, BaseItem episode, long atMs)
    {
        var data = _userData.GetUserData(user, episode);
        return TitleClipRules.Reached(data?.Played == true, (data?.PlaybackPositionTicks ?? 0) / TimeSpan.TicksPerMillisecond, atMs);
    }

    /// <summary>Whether [user] has reached a moment: past its end in its episode.</summary>
    public bool Reached(User user, TitleClipHeld clip) =>
        clip.First || clip.Episode is not { } e || Reached(user, e, clip.Clip.StartMs + (long)MomentRules.ClipLength.TotalMilliseconds);

    /// <summary>Every clip record of [title]: its opening (a show's), its first moment and its later moments, in that order (a show's later ones in airing order, a film's by where they start).</summary>
    public IReadOnlyList<TitleClipHeld> All(BaseItem title)
    {
        var held = new List<TitleClipHeld>();
        if (title is Series && _openings.Get(title.Id) is { } opening)
        {
            held.Add(new TitleClipHeld("opening", opening, _openings, EpisodeOf(opening.Episode), false));
        }

        if (_moments.Clips.Get(title.Id) is { } first)
        {
            held.Add(new TitleClipHeld("moment", first, _moments.Clips, EpisodeOf(first.Episode), true));
        }

        if (title is Movie)
        {
            held.AddRange(_moments.LaterOf(title.Id)
                .Select(l => new TitleClipHeld("moment", l.Value, _moments.Later, null, false))
                .OrderBy(h => h.Clip.StartMs));
        }
        else if (title is Series)
        {
            held.AddRange(_moments.LaterOf(title.Id)
                .Select(l => new TitleClipHeld("moment", l.Value, _moments.Later, EpisodeOf(l.Key), false))
                .Where(h => h.Episode != null)
                .OrderBy(h => h.Episode!.ParentIndexNumber ?? 0)
                .ThenBy(h => h.Episode!.IndexNumber ?? 0));
        }

        return held;
    }

    /// <summary>Whether a clip is ready to play: made, and its file there.</summary>
    public static bool IsReady(TitleClipHeld h) =>
        h.Clip is { Status: OpeningStatus.Ready, Id: { } id } && h.Store.FileOf(id) != null;

    /// <summary>
    /// What plays behind [title] for [user] ([calm]: only calm clips): null with "off" when the admin
    /// turned everything off for it, or with "waiting" when nothing is ready for them yet; and the
    /// clips that take turns (a film's every moment, one each visit; a show's the one chosen). Asking moves
    /// the title up tonight's list.
    /// </summary>
    public (TitleClipHeld? Clip, string Status, IReadOnlyList<TitleClipHeld> Turns) Playing(BaseItem title, User user, bool calm)
    {
        var openingsOn = title is Series && _openings.Settings.On;
        var momentsOn = _moments.Clips.Settings.On;
        if (_switches.IsOff(title.Id) || (!openingsOn && !momentsOn))
        {
            return (null, "off", Array.Empty<TitleClipHeld>());
        }

        var now = DateTimeOffset.UtcNow;
        if (openingsOn)
        {
            _openings.Asked(title.Id, now);
        }

        if (momentsOn)
        {
            _moments.Clips.Asked(title.Id, now);
        }

        var usable = All(title)
            .Where(h => (h.Kind == "opening" ? openingsOn : momentsOn) && IsReady(h) && (!calm || h.Clip.Calm) && !_hidden.IsHidden(user.Id, h.Clip.Id!))
            .ToList();
        var opening = usable.FirstOrDefault(h => h.Kind == "opening");
        var first = usable.FirstOrDefault(h => h.First);
        var later = usable.Where(h => h.Kind == "moment" && !h.First && Reached(user, h))
            .Select(h => (h, h.Episode!.ParentIndexNumber ?? 0, h.Episode!.IndexNumber ?? 0));
        var chosen = TitleClipRules.Pick(opening, first, later);
        // A film's moments all come from early on: every one takes its turn, one each visit.
        IReadOnlyList<TitleClipHeld> turns = title is Movie ? usable : chosen is null ? Array.Empty<TitleClipHeld>() : new[] { chosen };
        return (chosen, chosen != null ? OpeningStatus.Ready : OpeningStatus.Waiting, turns);
    }

    /// <summary>The file of clip [id] (an opening or a moment), when it's kept.</summary>
    public string? FileOf(string id) => _openings.FileOf(id) ?? _moments.FileOf(id);

    /// <summary>[title]'s clip [id], when it holds one.</summary>
    public TitleClipHeld? Find(BaseItem title, string id) => All(title).FirstOrDefault(h => h.Clip.Id == id);

    private Episode? EpisodeOf(Guid? id) => id is { } e ? _library.GetItemById(e) as Episode : null;
}
