using System.Text.Json;

namespace Nitrate.Companion.Channels;

/// <summary>Why a channel request was refused.</summary>
public enum ChannelError
{
    /// <summary>No such channel, or not one this user can watch.</summary>
    NotFound,

    /// <summary>Only admins change channels.</summary>
    NotAdmin,

    /// <summary>The channel as sent can't be saved (the message says why).</summary>
    Invalid,
}

/// <summary>A refused channel request.</summary>
public class ChannelException : SaidException
{
    /// <summary>Initializes a new instance of the <see cref="ChannelException"/> class.</summary>
    public ChannelException(ChannelError error, Said said)
        : base(said) => Error = error;

    /// <summary>Gets why.</summary>
    public ChannelError Error { get; }
}

/// <summary>A channel as an admin sends it.</summary>
public record ChannelEdit(
    string Name,
    int Number,
    IReadOnlyList<ChannelSource> Sources,
    ChannelMix Mix,
    int AlignMinutes,
    IReadOnlyList<ChannelBlock>? Blocks,
    bool Everyone,
    IReadOnlyList<Guid>? Users);

/// <summary>A program in the guide, for one viewer.</summary>
/// <remarks>
/// In the guide it's what's recommended (a show, a film or a franchise), with ItemId that title's; tuning in, ItemId is what plays.
/// Title is empty when the title is no longer in the library (the apps say so); Kind is a code ("Series", "Movie", "Franchise", "Unknown").
/// Instead: something else of the show or franchise plays than the schedule has.
/// </remarks>
public record GuideProgram(Guid ItemId, DateTimeOffset Start, DateTimeOffset End, string Title, string? Subtitle, string Kind, string? Block, bool Available, bool Instead = false);

/// <summary>Where channels are kept.</summary>
public interface IChannelStorage
{
    /// <summary>Every channel.</summary>
    IEnumerable<StoredChannel> LoadAll();

    /// <summary>Saves one.</summary>
    void Save(StoredChannel channel);

    /// <summary>Forgets one.</summary>
    void Delete(Guid id);
}

/// <summary>One JSON file per channel.</summary>
public class FileChannelStorage : IChannelStorage
{
    private static readonly JsonSerializerOptions Json = new();
    private readonly string _dir;

    /// <summary>Initializes a new instance of the <see cref="FileChannelStorage"/> class.</summary>
    public FileChannelStorage(string dir)
    {
        _dir = dir;
        Directory.CreateDirectory(dir);
    }

    /// <inheritdoc />
    public IEnumerable<StoredChannel> LoadAll()
    {
        foreach (var file in Directory.EnumerateFiles(_dir, "*.json"))
        {
            StoredChannel? channel = null;
            try
            {
                channel = JsonSerializer.Deserialize<StoredChannel>(File.ReadAllText(file), Json);
            }
            catch (JsonException)
            {
                // Left alone rather than lost.
            }

            if (channel is not null)
            {
                yield return channel;
            }
        }
    }

    /// <inheritdoc />
    public void Save(StoredChannel channel)
    {
        var path = Path.Combine(_dir, channel.Id.ToString("N") + ".json");
        var temp = path + ".tmp";
        File.WriteAllText(temp, JsonSerializer.Serialize(channel, Json));
        File.Move(temp, path, true);
    }

    /// <inheritdoc />
    public void Delete(Guid id) => File.Delete(Path.Combine(_dir, id.ToString("N") + ".json"));
}

/// <summary>
/// The household's channels: made by admins, each watchable by everyone or by the people it's
/// granted to. A channel's schedule is made a few days ahead when someone looks at the guide or
/// tunes in, and kept, so everyone sees the same guide; watching is always on demand from the
/// start of a program (see <see cref="ChannelScheduler"/>).
/// </summary>
public class ChannelHub
{
    /// <summary>How far ahead the guide goes.</summary>
    public static readonly TimeSpan Ahead = TimeSpan.FromDays(3);

    private readonly IChannelStorage _storage;
    private readonly IChannelLibrary _library;
    private readonly TimeProvider _time;
    private readonly TimeZoneInfo _tz;
    private readonly ChannelHistory _history;
    private readonly AutoChannelStore _auto;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, StoredChannel> _channels;

    /// <summary>Initializes a new instance of the <see cref="ChannelHub"/> class.</summary>
    public ChannelHub(IChannelStorage storage, IChannelLibrary library, TimeProvider time, TimeZoneInfo? tz = null, ChannelHistory? history = null, AutoChannelStore? auto = null)
    {
        _history = history ?? new ChannelHistory(null, time);
        _auto = auto ?? new AutoChannelStore(null);
        _storage = storage;
        _library = library;
        _time = time;
        _tz = tz ?? TimeZoneInfo.Local;
        _channels = storage.LoadAll().ToDictionary(c => c.Id);
    }

    /// <summary>The channels <paramref name="userId"/> can watch (admins: all but other people's personal ones), by number.</summary>
    public IReadOnlyList<StoredChannel> List(Guid userId, bool admin)
    {
        lock (_lock)
        {
            return _channels.Values.Where(c => CanWatch(c, userId, admin)).OrderBy(c => c.Number).ThenBy(c => c.Name, StringComparer.OrdinalIgnoreCase).ToList();
        }
    }

    /// <summary>One channel the user can watch.</summary>
    public StoredChannel Get(Guid id, Guid userId, bool admin)
    {
        lock (_lock)
        {
            return _channels.TryGetValue(id, out var c) && CanWatch(c, userId, admin) ? c : throw NotFound();
        }
    }

    /// <summary>Makes a channel (admins).</summary>
    public StoredChannel Create(ChannelEdit edit, Guid by, bool admin)
    {
        RequireAdmin(admin);
        Validate(edit);
        lock (_lock)
        {
            var c = new StoredChannel { Id = Guid.NewGuid(), CreatedBy = by, Playout = new Playout { Seed = Random.Shared.Next() } };
            Apply(c, edit);
            _channels[c.Id] = c;
            ChannelScheduler.Extend(c, _library.Expand, _time.GetUtcNow(), _time.GetUtcNow() + Ahead, _tz);
            _storage.Save(c);
            return c;
        }
    }

    /// <summary>
    /// Changes a channel (admins). What's on now stays; the rest of the schedule is made again
    /// from where each show had got to, or from the very beginning with <paramref name="startOver"/>.
    /// An automatic channel keeps up with the library under its new name or number; given another
    /// lineup, times or audience, it's the admin's own from then on.
    /// </summary>
    public StoredChannel Update(Guid id, ChannelEdit edit, bool admin, bool startOver = false)
    {
        RequireAdmin(admin);
        Validate(edit);
        lock (_lock)
        {
            var c = _channels.TryGetValue(id, out var found) && found.Person is null ? found : throw NotFound();
            if (c.Automatic is { } key)
            {
                if (startOver || !SameButName(c, edit))
                {
                    _auto.Hide(key);
                    c.Automatic = null;
                }

                if (c.Name != edit.Name.Trim())
                {
                    c.Renamed = true;
                    c.Word = null;
                }
            }

            Apply(c, edit);
            var now = _time.GetUtcNow();
            if (startOver)
            {
                c.Playout = new Playout { Seed = Random.Shared.Next() };
            }
            else
            {
                ChannelScheduler.DropFuture(c, now);
            }

            ChannelScheduler.Extend(c, _library.Expand, now, now + Ahead, _tz);
            _storage.Save(c);
            return c;
        }
    }

    /// <summary>Deletes a channel (admins).</summary>
    public void Delete(Guid id, bool admin)
    {
        RequireAdmin(admin);
        lock (_lock)
        {
            if (!_channels.TryGetValue(id, out var c) || c.Person is not null)
            {
                throw NotFound();
            }

            if (c.Automatic is { } key)
            {
                _auto.Hide(key);
            }

            _channels.Remove(id);

            _storage.Delete(id);
        }
    }

    /// <summary>The guide between <paramref name="from"/> and <paramref name="to"/> for the user's channels.</summary>
    public IReadOnlyList<(StoredChannel Channel, IReadOnlyList<GuideProgram> Programs)> Guide(Guid userId, bool admin, DateTimeOffset from, DateTimeOffset to)
    {
        var now = _time.GetUtcNow();
        to = to > now + Ahead + TimeSpan.FromDays(5) ? now + Ahead + TimeSpan.FromDays(5) : to;
        lock (_lock)
        {
            var watched = _history.Watched(userId);
            var guide = new List<(StoredChannel, IReadOnlyList<GuideProgram>)>();
            foreach (var c in List(userId, admin))
            {
                Ensure(c, to);
                if (c.Automatic is not null && !Suits(c, userId, now))
                {
                    continue;
                }

                guide.Add((c, c.Playout.Programs.Where(p => p.End > from && p.Start < to).Select(p => Show(p, userId, watched))
                    // Nobody chose what an automatic channel holds: what this person can't watch isn't named to them.
                    .Where(p => p.Available || c.Automatic is null).ToList()));
            }

            return guide;
        }
    }

    /// <summary>
    /// Tuning in: the program on now (or at <paramref name="from"/>), from its start, then the ones after
    /// it in order (skipping any the user can't watch), <paramref name="count"/> in all. Each plays what
    /// <see cref="ChannelPicks"/> says for the user, or for everyone in <paramref name="with"/> together:
    /// a repeat only of what they've all watched, else the show or franchise from where they've got to on channels.
    /// </summary>
    public IReadOnlyList<GuideProgram> Tune(Guid id, Guid userId, bool admin, int count, DateTimeOffset? from = null, IReadOnlyList<Guid>? with = null)
    {
        lock (_lock)
        {
            var c = Get(id, userId, admin);
            var now = _time.GetUtcNow();
            var at = from is { } f && f > now ? f : now;
            at = at > now + Ahead ? now + Ahead : at;
            Ensure(c, at + TimeSpan.FromDays(1));
            var people = with is { Count: > 0 } ? with : new[] { userId };
            var histories = people.Select(_history.Watched).ToList();
            var given = new HashSet<Guid>();
            var runs = new Dictionary<Guid, ChannelRun?>();
            var tuned = new List<GuideProgram>();
            foreach (var p in c.Playout.Programs.Where(p => p.End > at))
            {
                if (tuned.Count >= Math.Clamp(count, 1, 200))
                {
                    break;
                }

                if (_library.Describe(p.ItemId) is not { } label)
                {
                    continue;
                }

                // A show's episodes are read once however often it comes round.
                if (!runs.TryGetValue(label.Id, out var run))
                {
                    runs[label.Id] = run = _library.RunOf(p.ItemId);
                }

                var item = ChannelPicks.For(p.ItemId, run,
                    i => !given.Contains(i) && people.All(u => _library.Watched(i, u)),
                    i => given.Contains(i) || histories.All(h => h.Contains(i)),
                    i => _library.CanSee(i, userId));
                if (!_library.CanSee(item, userId) || _library.Describe(item) is not { } plays)
                {
                    continue;
                }

                given.Add(item);
                tuned.Add(new GuideProgram(item, p.Start, p.End, plays.Title, plays.Subtitle, plays.Kind, p.Block, true, item != p.ItemId));
            }

            return tuned;
        }
    }

    /// <summary><paramref name="userId"/> watched <paramref name="itemId"/> to the end on a channel.</summary>
    public void Watched(Guid userId, Guid itemId) => _history.Add(userId, itemId);

    /// <summary>The keys of the automatic channels there are.</summary>
    public IReadOnlySet<string> AutomaticKeys()
    {
        lock (_lock)
        {
            return _channels.Values.Select(c => c.Automatic).OfType<string>().ToHashSet();
        }
    }

    /// <summary>
    /// Has exactly <paramref name="plans"/> as the automatic channels (less those an admin hid): new ones
    /// are made, ones there take their lineup, the rest go. Schedules follow with <see cref="Refresh"/>.
    /// </summary>
    public void KeepAutomatic(IReadOnlyList<AutoPlan> plans)
    {
        lock (_lock)
        {
            var hidden = _auto.Settings.Hidden.ToHashSet();
            var wanted = plans.Where(p => !hidden.Contains(p.Key)).ToDictionary(p => p.Key);
            foreach (var gone in _channels.Values.Where(c => c.Automatic is { } key && !wanted.ContainsKey(key)).ToList())
            {
                _channels.Remove(gone.Id);
                _storage.Delete(gone.Id);
            }

            var there = _channels.Values.Where(c => c.Automatic is not null).ToDictionary(c => c.Automatic!);
            foreach (var plan in wanted.Values)
            {
                if (!there.TryGetValue(plan.Key, out var c))
                {
                    c = new StoredChannel
                    {
                        Id = Guid.NewGuid(), Automatic = plan.Key, Person = plan.Person, AlignMinutes = 30, Number = FreeNumber(plan.Person),
                        Everyone = plan.Person is null, Users = plan.Person is { } only ? new List<Guid> { only } : new List<Guid>(),
                        Playout = new Playout { Seed = Random.Shared.Next() }, UpdatedAt = _time.GetUtcNow(),
                    };
                    _channels[c.Id] = c;
                }

                if (!c.Renamed)
                {
                    c.Name = plan.Name;
                    c.Word = plan.Word;
                }

                c.Sources = plan.Sources.ToList();
            }
        }
    }

    /// <summary>
    /// Makes what's to come of every channel again from what its shows and lists hold now, each source
    /// carrying on from its place: with nothing changed it's the same guide.
    /// </summary>
    public void Refresh(CancellationToken cancellationToken = default)
    {
        List<Guid> ids;
        lock (_lock)
        {
            ids = _channels.Keys.ToList();
        }

        // One at a time, so nobody opening the guide waits for them all.
        foreach (var id in ids)
        {
            cancellationToken.ThrowIfCancellationRequested();
            lock (_lock)
            {
                if (_channels.TryGetValue(id, out var c))
                {
                    var now = _time.GetUtcNow();
                    ChannelScheduler.DropFuture(c, now);
                    ChannelScheduler.Extend(c, _library.Expand, now, now + Ahead + TimeSpan.FromDays(1), _tz);
                    _storage.Save(c);
                }
            }
        }
    }

    /// <summary>Whether <paramref name="itemId"/> is in the library and open to <paramref name="userId"/>.</summary>
    public bool CanSee(Guid itemId, Guid userId) => _library.CanSee(itemId, userId);

    /// <summary>Whether the channel is there and granted to <paramref name="userId"/>.</summary>
    public bool Granted(Guid id, Guid userId, bool admin)
    {
        lock (_lock)
        {
            return _channels.TryGetValue(id, out var c) && CanWatch(c, userId, admin);
        }
    }

    private void Ensure(StoredChannel c, DateTimeOffset until)
    {
        var now = _time.GetUtcNow();
        var target = until > now + Ahead ? until : now + Ahead;
        // Made a day further than asked at a time, so most requests change nothing.
        if (c.Playout.Programs.Count == 0 || c.Playout.Programs[^1].End < until || c.Playout.Programs[0].End < now - ChannelScheduler.KeepPast)
        {
            if (ChannelScheduler.Extend(c, _library.Expand, now, target + TimeSpan.FromDays(1), _tz))
            {
                _storage.Save(c);
            }
        }
    }

    private GuideProgram Show(ScheduledProgram p, Guid userId, IReadOnlySet<Guid> watched)
    {
        var label = _library.Describe(p.ItemId);
        // A film further into a franchise than they've got to: the franchise is what's recommended.
        if (label?.Kind == "Movie" && _library.RunOf(p.ItemId) is { } run
            && ChannelPicks.For(p.ItemId, run, i => _library.Watched(i, userId), watched.Contains, i => _library.CanSee(i, userId)) != p.ItemId)
        {
            label = new ProgramLabel(run.Id, run.Name, null, run.Kind);
        }

        return new GuideProgram(label?.Id ?? p.ItemId, p.Start, p.End, label?.Title ?? string.Empty, label?.Subtitle, label?.Kind ?? "Unknown", p.Block, label is not null && _library.CanSee(p.ItemId, userId));
    }

    /// <summary>Whether an automatic channel is for this person: at least half of its next day is theirs to watch.</summary>
    private bool Suits(StoredChannel c, Guid userId, DateTimeOffset now)
    {
        var day = c.Playout.Programs.Where(p => p.End > now && p.Start < now + TimeSpan.FromDays(1)).ToList();
        return day.Count > 0 && day.Count(p => _library.CanSee(p.ItemId, userId)) * 2 >= day.Count;
    }

    /// <summary>The first number nobody who'd see the channel has: 1 and 2 are left for personal channels.</summary>
    private int FreeNumber(Guid? person)
    {
        var taken = _channels.Values.Where(c => person is null || c.Person is null || c.Person == person).Select(c => c.Number).ToHashSet();
        return Enumerable.Range(person is null ? 3 : 1, _channels.Count + 1).First(n => !taken.Contains(n));
    }

    private static bool SameButName(StoredChannel c, ChannelEdit e) =>
        c.Sources.Select(s => (s.Key, s.Shuffle)).SequenceEqual(e.Sources.Select(s => (s.Key, s.Shuffle))) && c.Mix == e.Mix && c.AlignMinutes == e.AlignMinutes
        && (e.Blocks?.Count ?? 0) == 0 && c.Blocks.Count == 0 && c.Everyone == e.Everyone;

    private static bool CanWatch(StoredChannel c, Guid userId, bool admin) => c.Person is { } only ? only == userId : admin || c.Everyone || c.Users.Contains(userId);

    private static void Apply(StoredChannel c, ChannelEdit e)
    {
        c.Name = e.Name.Trim();
        c.Number = e.Number;
        c.Sources = e.Sources.ToList();
        c.Mix = e.Mix;
        c.AlignMinutes = e.AlignMinutes;
        c.Blocks = (e.Blocks ?? Array.Empty<ChannelBlock>()).ToList();
        c.Everyone = e.Everyone;
        c.Users = (e.Users ?? Array.Empty<Guid>()).Distinct().ToList();
        c.UpdatedAt = DateTimeOffset.UtcNow;
    }

    private static void Validate(ChannelEdit e)
    {
        if (string.IsNullOrWhiteSpace(e.Name))
        {
            throw new ChannelException(ChannelError.Invalid, Said.It("channel_channel_needs_name", "A channel needs a name."));
        }

        if (e.Sources.Count == 0 && (e.Blocks ?? Array.Empty<ChannelBlock>()).All(b => b.Sources.Count == 0))
        {
            throw new ChannelException(ChannelError.Invalid, Said.It("channel_add_something_channel_play", "Add something for the channel to play."));
        }

        if (e.AlignMinutes is < 0 or > 60 || (e.AlignMinutes > 0 && 60 % e.AlignMinutes != 0))
        {
            throw new ChannelException(ChannelError.Invalid, Said.It("channel_programs_start_5_10_15", "Programmes can start on 5, 10, 15, 30 or 60-minute marks."));
        }

        foreach (var b in e.Blocks ?? Array.Empty<ChannelBlock>())
        {
            if (b.Days.Count == 0 || b.Days.Any(d => d is < 0 or > 6) || b.StartMinute is < 0 or >= 1440 || b.EndMinute is < 0 or > 1440)
            {
                throw new ChannelException(ChannelError.Invalid, Said.It("channel_slot_needs_days", $"The time slot \"{b.Name}\" needs days and a time of day.", b.Name));
            }
        }
    }

    /// <summary>Refuses anyone but an admin.</summary>
    internal static void RequireAdmin(bool admin)
    {
        if (!admin)
        {
            throw new ChannelException(ChannelError.NotAdmin, Said.It("channel_only_administrators_change_channels", "Only administrators can change channels."));
        }
    }

    private static ChannelException NotFound() => new(ChannelError.NotFound, Said.It("channel_no_such_channel", "No such channel."));
}
