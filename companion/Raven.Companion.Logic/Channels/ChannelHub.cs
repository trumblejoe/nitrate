using System.Text.Json;

namespace Raven.Companion.Channels;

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
/// Later: they could watch it, but an earlier title of a playlist of theirs, which the channel hasn't, is still to come.
/// </remarks>
public record GuideProgram(Guid ItemId, DateTimeOffset Start, DateTimeOffset End, string Title, string? Subtitle, string Kind, string? Block, bool Available, bool Later = false);

/// <summary>What a program plays for those tuned in.</summary>
/// <param name="ItemId">The episode or film.</param>
/// <param name="Label">What it's called.</param>
/// <param name="Fresh">A part of a show, film series or list they haven't all watched here: it plays from its beginning.</param>
/// <param name="RuntimeMs">How long it runs (0: not known).</param>
public record ChannelPick(Guid ItemId, ProgramLabel Label, bool Fresh, long RuntimeMs);

/// <summary>A show, film series or list someone has a place in on a channel.</summary>
/// <param name="ChannelId">The channel.</param>
/// <param name="ItemId">One of its titles watched there (what starting it over is asked with).</param>
/// <param name="Title">Its name; empty for a list of the channel's the person can't open.</param>
/// <param name="Kind">"Series", "Franchise" or "List".</param>
/// <param name="Watched">How many of its titles they've watched there.</param>
/// <param name="Total">How many it has that they may watch.</param>
public record ChannelPlace(Guid ChannelId, Guid ItemId, string Title, string Kind, int Watched, int Total);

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
public class ChannelHub : Raven.Companion.Titles.IFollowsTitles
{
    /// <summary>How far ahead the guide goes.</summary>
    public static readonly TimeSpan Ahead = TimeSpan.FromDays(3);

    private readonly IChannelStorage _storage;
    private readonly IChannelLibrary _library;
    private readonly TimeProvider _time;
    private readonly TimeZoneInfo _tz;
    private readonly ChannelPlaces _places;
    private readonly AutoChannelStore _auto;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, StoredChannel> _channels;

    /// <summary>Initializes a new instance of the <see cref="ChannelHub"/> class.</summary>
    public ChannelHub(IChannelStorage storage, IChannelLibrary library, TimeProvider time, TimeZoneInfo? tz = null, ChannelPlaces? places = null, AutoChannelStore? auto = null)
    {
        _places = places ?? new ChannelPlaces(null, time);
        _auto = auto ?? new AutoChannelStore(null);
        _storage = storage;
        _library = library;
        _time = time;
        _tz = tz ?? TimeZoneInfo.Local;
        _channels = storage.LoadAll().ToDictionary(c => c.Id);
    }

    /// <summary>The titles channels are made of.</summary>
    public IReadOnlyList<Guid> Titles()
    {
        lock (_lock)
        {
            return _channels.Values.SelectMany(c => c.Sources.Concat(c.Blocks.SelectMany(b => b.Sources))).Select(s => s.Id).Distinct().ToList();
        }
    }

    /// <inheritdoc />
    public void MoveTitle(Guid from, Guid to)
    {
        lock (_lock)
        {
            foreach (var c in _channels.Values.ToList())
            {
                // In its lineup, its schedule and its places alike (those go by the short form).
                var json = JsonSerializer.Serialize(c);
                var moved = json.Replace(from.ToString("D"), to.ToString("D"), StringComparison.Ordinal).Replace(from.ToString("N"), to.ToString("N"), StringComparison.Ordinal);
                if (moved != json)
                {
                    _channels[c.Id] = JsonSerializer.Deserialize<StoredChannel>(moved)!;
                    _storage.Save(_channels[c.Id]);
                }
            }
        }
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
            _places.Forget(id);
        }
    }

    /// <summary>Everyone with channels only they see.</summary>
    public IReadOnlyCollection<Guid> People()
    {
        lock (_lock)
        {
            return _channels.Values.Select(c => c.Person).OfType<Guid>().ToHashSet();
        }
    }

    /// <summary>Deletes the channels only <paramref name="person"/> saw (their account is deleted).</summary>
    public void ForgetPerson(Guid person)
    {
        lock (_lock)
        {
            foreach (var c in _channels.Values.Where(c => c.Person == person).ToList())
            {
                _channels.Remove(c.Id);
                _storage.Delete(c.Id);
                _places.Forget(c.Id);
            }
        }
    }

    /// <summary>
    /// The guide between <paramref name="from"/> and <paramref name="to"/> for the user's channels, as they'd watch them
    /// alone or, with <paramref name="group"/>, with that watch group.
    /// </summary>
    public IReadOnlyList<(StoredChannel Channel, IReadOnlyList<GuideProgram> Programs)> Guide(Guid userId, bool admin, DateTimeOffset from, DateTimeOffset to, Guid? group = null)
    {
        var now = _time.GetUtcNow();
        to = to > now + Ahead + TimeSpan.FromDays(5) ? now + Ahead + TimeSpan.FromDays(5) : to;
        lock (_lock)
        {
            var guide = new List<(StoredChannel, IReadOnlyList<GuideProgram>)>();
            foreach (var c in List(userId, admin))
            {
                Ensure(c, to);
                if (c.Automatic is not null && !Suits(c, userId, now))
                {
                    continue;
                }

                var picker = new Picker(this, c, new[] { userId }, group);
                guide.Add((c, c.Playout.Programs.Where(p => p.End > from && p.Start < to).Select(p => Show(p, picker, userId))
                    // Nobody chose what an automatic channel holds: what this person can't watch isn't named to them.
                    .Where(p => p.Available || p.Later || c.Automatic is null).ToList()));
            }

            return guide;
        }
    }

    /// <summary>
    /// Tuning in on one's own: the program on now, at <paramref name="from"/>, or, once one has ended, the next after the one that
    /// began at <paramref name="after"/>; playing what <see cref="ChannelPicks"/> says is theirs to watch now, and passing over what has
    /// nothing for them. One at a time: what follows depends on what was really watched. Null when there's nothing.
    /// </summary>
    /// <param name="id">The channel.</param>
    /// <param name="userId">Who's tuning in.</param>
    /// <param name="admin">Whether they're an admin.</param>
    /// <param name="from">A later program's time.</param>
    /// <param name="after">When the program just ended began, on the schedule.</param>
    /// <param name="finished">What it played, watched to its end though the server may not have been told yet.</param>
    public GuideProgram? Tune(Guid id, Guid userId, bool admin, DateTimeOffset? from = null, DateTimeOffset? after = null, Guid? finished = null)
    {
        lock (_lock)
        {
            var c = Get(id, userId, admin);
            var picker = new Picker(this, c, new[] { userId }, null, finished);
            foreach (var p in Slots(c, from, after))
            {
                if (picker.Pick(p.ItemId, p.Cursor) is { } pick)
                {
                    return new GuideProgram(pick.ItemId, p.Start, p.End, pick.Label.Title, pick.Label.Subtitle, pick.Label.Kind, p.Block, true);
                }
            }

            return null;
        }
    }

    /// <summary>The schedule from what's on now, for a group to tune in to; what each program plays for them is asked as it comes (<see cref="Choose"/>).</summary>
    public IReadOnlyList<ScheduledProgram> Upcoming(Guid id, Guid userId, bool admin)
    {
        lock (_lock)
        {
            return Slots(Get(id, userId, admin), null, null).ToList();
        }
    }

    /// <summary>
    /// What the program holding <paramref name="scheduled"/> (from the source with <paramref name="cursor"/>) plays for <paramref name="people"/>,
    /// watching with <paramref name="group"/>. Null when nothing it could play is safe for all of them, or the channel is gone.
    /// </summary>
    public ChannelPick? Choose(Guid id, Guid scheduled, string cursor, IReadOnlyList<Guid> people, Guid? group)
    {
        lock (_lock)
        {
            return _channels.TryGetValue(id, out var c) && people.Count > 0 ? new Picker(this, c, people, group).Pick(scheduled, cursor) : null;
        }
    }

    /// <summary><paramref name="userId"/> watched <paramref name="itemId"/> to its end in <paramref name="use"/>.</summary>
    public void Watched(Guid userId, ChannelUse use, Guid itemId) => _places.Add(userId, use, itemId);

    /// <summary>What <paramref name="userId"/> has a place in on their channels, alone or with <paramref name="group"/>.</summary>
    public IReadOnlyList<ChannelPlace> Places(Guid userId, bool admin, Guid? group = null)
    {
        lock (_lock)
        {
            var places = new List<ChannelPlace>();
            foreach (var c in List(userId, admin))
            {
                var left = _places.Watched(userId, new ChannelUse(c.Id, group)).ToHashSet();
                while (left.Count > 0)
                {
                    var item = left.First();
                    left.Remove(item);
                    if (StoryOf(c, item, userId) is not { } story)
                    {
                        continue;
                    }

                    var open = story.Order.Distinct().Where(i => _library.CanSee(i, userId)).ToList();
                    var watched = open.Count(i => i == item || left.Contains(i));
                    left.ExceptWith(story.Order);
                    if (open.Count > 1 && watched > 0)
                    {
                        places.Add(new ChannelPlace(c.Id, item, story.Name, story.Kind, watched, open.Count));
                    }
                }
            }

            return places;
        }
    }

    /// <summary>The show, film series or list of the channel's that <paramref name="itemId"/> is in starts from its beginning again for the user, in <paramref name="use"/> only.</summary>
    public void StartOver(Guid userId, bool admin, ChannelUse use, Guid itemId)
    {
        lock (_lock)
        {
            var c = Get(use.Channel, userId, admin);
            _places.Clear(userId, use, StoryOf(c, itemId, userId)?.Order ?? new[] { itemId });
        }
    }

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
                _places.Forget(gone.Id);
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

    private IEnumerable<ScheduledProgram> Slots(StoredChannel c, DateTimeOffset? from, DateTimeOffset? after)
    {
        var now = _time.GetUtcNow();
        var at = from is { } f && f > now ? f : now;
        at = at > now + Ahead ? now + Ahead : at;
        Ensure(c, at + TimeSpan.FromDays(1));
        return c.Playout.Programs.Where(p => after is { } last ? p.Start.ToUnixTimeMilliseconds() > last.ToUnixTimeMilliseconds() : p.End > at).ToList();
    }

    private GuideProgram Show(ScheduledProgram p, Picker picker, Guid userId)
    {
        var label = _library.Describe(p.ItemId);
        var open = label is not null && _library.CanSee(p.ItemId, userId);
        var later = false;
        // A show in no list plays one of its own episodes, whichever that is.
        if (open && (label!.Kind != ChannelRun.Series || picker.Listed(p.ItemId, p.Cursor)))
        {
            var pick = picker.Pick(p.ItemId, p.Cursor);
            later = pick is null;
            if (pick is not null && pick.ItemId != p.ItemId)
            {
                // A film further into a franchise than they've got to: the franchise is what's recommended.
                label = _library.RunOf(p.ItemId) is { Kind: ChannelRun.Franchise } run && run.Order.Contains(pick.ItemId) ? new ProgramLabel(run.Id, run.Name, null, run.Kind) : pick.Label;
            }
        }

        return new GuideProgram(label?.Id ?? p.ItemId, p.Start, p.End, label?.Title ?? string.Empty, label?.Subtitle, label?.Kind ?? "Unknown", p.Block, open && !later, later);
    }

    /// <summary>What a title is started over with: the channel's own list it's in, or its show or franchise.</summary>
    private (string Name, string Kind, IReadOnlyList<Guid> Order)? StoryOf(StoredChannel c, Guid item, Guid userId)
    {
        // Its name is only for those who can open it (the guide names no sources either).
        (string, string, IReadOnlyList<Guid>)? List(SourceKind kind) => Sources(c).Where(s => s.Kind == kind).Select(s => (Source: s, List: _library.OrderOf(s)))
            .Where(s => s.List?.Order.Contains(item) == true)
            .Select(s => ((string, string, IReadOnlyList<Guid>)?)(_library.CanSee(s.Source.Id, userId) ? s.Source.Name : string.Empty, "List", s.List!.Order)).FirstOrDefault();
        return List(SourceKind.Playlist) ?? (_library.RunOf(item) is { } run ? (run.Name, run.Kind, run.Order) : List(SourceKind.Collection));
    }

    private static List<ChannelSource> Sources(StoredChannel c) => c.Sources.Concat(c.Blocks.SelectMany(b => b.Sources)).DistinctBy(s => s.Key).ToList();

    /// <summary>Picks for some people in one use of a channel, reading each show and list once however often it comes round.</summary>
    private sealed class Picker
    {
        private readonly IChannelLibrary _library;
        private readonly IReadOnlyList<ChannelViewer> _people;
        private readonly List<ChannelSource> _sources;
        private readonly Dictionary<string, ChannelOrder?> _orders = new();
        private readonly Dictionary<Guid, ChannelRun?> _runs = new();
        private readonly Dictionary<Guid, bool> _here = new();

        public Picker(ChannelHub hub, StoredChannel channel, IReadOnlyList<Guid> people, Guid? group, Guid? finished = null)
        {
            _library = hub._library;
            _sources = Sources(channel);
            _people = people.Select(u =>
            {
                var watched = hub._places.Watched(u, new ChannelUse(channel.Id, group));
                var open = new Dictionary<Guid, bool>();
                var lists = new Dictionary<Guid, IReadOnlyList<ChannelOrder>>();
                return new ChannelViewer(
                    i => i == finished || watched.Contains(i),
                    i => Once(open, i, x => _library.CanSee(x, u)),
                    i => Once(lists, i, x => _library.ListsOf(x, u)));
            }).ToList();
        }

        /// <summary>Whether an order other than its show's or franchise's holds a title.</summary>
        public bool Listed(Guid item, string cursor) => Shared(item, cursor).Any(o => o.Id != RunOf(item)?.Id) || _people.Any(p => p.Lists(item).Count > 0);

        public ChannelPick? Pick(Guid scheduled, string cursor)
        {
            // From a playlist, the playlist's own order is what's followed, whatever else its titles are in.
            var playlist = From(cursor) is not null;
            var people = playlist ? _people.Select(p => p with { Lists = _ => Array.Empty<ChannelOrder>() }).ToList() : _people;
            if (_library.Describe(scheduled) is null
                || ChannelPicks.For(scheduled, people, i => Shared(i, cursor), i => Once(_here, i, x => _library.Holds(_sources, x))) is not { } item
                || _library.Describe(item) is not { } label)
            {
                return null;
            }

            var part = Shared(item, cursor).Any(o => o.Order.Count > 1) || people.Any(p => p.Lists(item).Count > 0);
            return new ChannelPick(item, label, part && !people.All(p => p.Watched(item)), _library.Expand(new ChannelSource(SourceKind.Item, item, string.Empty)).Select(p => p.RuntimeMs).FirstOrDefault());
        }

        private static T Once<TKey, T>(Dictionary<TKey, T> known, TKey key, Func<TKey, T> read)
            where TKey : notnull
        {
            if (!known.TryGetValue(key, out var value))
            {
                known[key] = value = read(key);
            }

            return value;
        }

        /// <summary>The playlist a program comes from (its cursor names its source), if it does.</summary>
        private ChannelOrder? From(string cursor) =>
            _sources.FirstOrDefault(s => s.Kind == SourceKind.Playlist && cursor.EndsWith("|" + s.Key, StringComparison.Ordinal)) is { } source ? OrderOf(source) : null;

        private ChannelOrder? OrderOf(ChannelSource source) => Once(_orders, source.Key, _ => _library.OrderOf(source));

        // A show's episodes are read once, whichever of them is asked about.
        private ChannelRun? RunOf(Guid item)
        {
            if (!_runs.TryGetValue(item, out var run))
            {
                run = _library.RunOf(item);
                _runs[item] = run;
                foreach (var part in run?.Order ?? Array.Empty<Guid>())
                {
                    _runs.TryAdd(part, run);
                }
            }

            return run;
        }

        private IReadOnlyList<ChannelOrder> Shared(Guid item, string cursor)
        {
            if (From(cursor) is { } playlist)
            {
                return new[] { playlist };
            }

            var orders = new List<ChannelOrder>();
            if (RunOf(item) is { } run)
            {
                orders.Add(new ChannelOrder(run.Id, run.Order));
            }

            orders.AddRange(_sources.Where(s => s.Kind is SourceKind.Collection or SourceKind.Playlist).Select(OrderOf).OfType<ChannelOrder>().Where(o => o.Order.Contains(item)));
            return orders;
        }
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
