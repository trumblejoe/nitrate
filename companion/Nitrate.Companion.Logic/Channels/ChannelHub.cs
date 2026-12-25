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
    IReadOnlyList<Guid>? Users,
    int? StartYear = null);

/// <summary>What following a playlist or show at broadcast pace from a year would be: whether it suits, how many titles, the first day and the last.</summary>
public record BroadcastPreview(bool Suits, int Count, DateOnly? First, DateOnly? Last);

/// <summary>A program in the guide, for one viewer.</summary>
/// <remarks>Title is empty when the title is no longer in the library (the apps say so); Kind is a code ("Movie", "Episode", "Unknown").</remarks>
public record GuideProgram(Guid ItemId, DateTimeOffset Start, DateTimeOffset End, string Title, string? Subtitle, string Kind, string? Block, bool Available);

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
/// start of a program (see <see cref="ChannelScheduler"/>). A channel with a start year follows one
/// playlist or show at broadcast pace instead (<see cref="BroadcastDates"/>): its days are worked
/// out, never stored, and each person's and group's place in it is their own.
/// </summary>
public class ChannelHub
{
    /// <summary>How far ahead the guide goes.</summary>
    public static readonly TimeSpan Ahead = TimeSpan.FromDays(3);

    /// <summary>When a broadcast channel's evening begins in the guide.</summary>
    private static readonly TimeOnly Evening = new(20, 0);

    /// <summary>How long worked-out broadcast dates are kept before the library is read again.</summary>
    private static readonly TimeSpan PlacedFor = TimeSpan.FromMinutes(5);

    private readonly IChannelStorage _storage;
    private readonly IChannelLibrary _library;
    private readonly TimeProvider _time;
    private readonly TimeZoneInfo _tz;
    private readonly object _lock = new();
    private readonly Dictionary<Guid, StoredChannel> _channels;

    /// <summary>Initializes a new instance of the <see cref="ChannelHub"/> class.</summary>
    public ChannelHub(IChannelStorage storage, IChannelLibrary library, TimeProvider time, TimeZoneInfo? tz = null)
    {
        _storage = storage;
        _library = library;
        _time = time;
        _tz = tz ?? TimeZoneInfo.Local;
        _channels = storage.LoadAll().ToDictionary(c => c.Id);
    }

    /// <summary>The channels <paramref name="userId"/> can watch (admins: all), by number.</summary>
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
            RequireSuits(c);
            _channels[c.Id] = c;
            if (c.StartYear is null)
            {
                ChannelScheduler.Extend(c, _library.Expand, _time.GetUtcNow(), _time.GetUtcNow() + Ahead, _tz);
            }

            _storage.Save(c);
            return c;
        }
    }

    /// <summary>
    /// Changes a channel (admins). What's on now stays; the rest of the schedule is made again
    /// from where each show had got to, or from the very beginning with <paramref name="startOver"/>.
    /// </summary>
    public StoredChannel Update(Guid id, ChannelEdit edit, bool admin, bool startOver = false)
    {
        RequireAdmin(admin);
        Validate(edit);
        lock (_lock)
        {
            var c = _channels.TryGetValue(id, out var found) ? found : throw NotFound();
            if ((c.StartYear is null) != (edit.StartYear is null))
            {
                // People's places on the one mean nothing on the other.
                throw new ChannelException(ChannelError.Invalid, Said.It("channel_broadcast_kind_stays", "A channel cannot be changed to or from broadcast pace. Create a new channel instead."));
            }

            var source = c.Sources.FirstOrDefault()?.Id;
            Apply(c, edit);
            if (c.StartYear is not null)
            {
                if (c.Sources[0].Id != source)
                {
                    RequireSuits(c);
                }

                _storage.Save(c);
                return c;
            }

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
            if (!_channels.Remove(id))
            {
                throw NotFound();
            }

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
            return List(userId, admin).Select(c =>
            {
                if (c.StartYear is not null)
                {
                    return (c, Evenings(c, from, to).Select(p => Show(p, userId)).ToList());
                }

                Ensure(c, to);
                IReadOnlyList<GuideProgram> programs = c.Playout.Programs.Where(p => p.End > from && p.Start < to).Select(p => Show(p, userId)).ToList();
                return (c, programs);
            }).ToList();
        }
    }

    /// <summary>
    /// Tuning in: the program on now, from its start, then the ones after it in order (skipping
    /// any the user can't watch), <paramref name="count"/> in all.
    /// </summary>
    public IReadOnlyList<GuideProgram> Tune(Guid id, Guid userId, bool admin, int count)
    {
        lock (_lock)
        {
            var c = Get(id, userId, admin);
            var now = _time.GetUtcNow();
            if (c.StartYear is not null)
            {
                return Evenings(c, now, now + Ahead).Select(p => Show(p, userId)).Where(p => p.Available).Take(Math.Clamp(count, 1, 200)).ToList();
            }

            Ensure(c, now + TimeSpan.FromDays(1));
            return c.Playout.Programs.Where(p => p.End > now).Select(p => Show(p, userId)).Where(p => p.Available).Take(Math.Clamp(count, 1, 200)).ToList();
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

    /// <summary>Whether <paramref name="id"/> is a broadcast channel (whoever asks).</summary>
    public bool IsBroadcast(Guid id)
    {
        lock (_lock)
        {
            return _channels.TryGetValue(id, out var c) && c.StartYear is not null;
        }
    }

    /// <summary>Today where the server is: titles come round as their day begins there.</summary>
    public DateOnly Today => DateOnly.FromDateTime(TimeZoneInfo.ConvertTime(_time.GetUtcNow(), _tz).DateTime);

    /// <summary>When a day begins where the server is.</summary>
    public DateTimeOffset Opens(DateOnly day) => At(day, TimeOnly.MinValue);

    /// <summary>
    /// A broadcast channel's titles the user can watch, each with its day, in the order they come
    /// round; empty for anyone the channel isn't for, and for any other channel. Kept a few
    /// minutes: a page and its cards ask one after another.
    /// </summary>
    public IReadOnlyList<BroadcastPart> Broadcast(Guid id, Guid userId, bool admin = false)
    {
        StoredChannel c;
        lock (_lock)
        {
            if (!_channels.TryGetValue(id, out var found) || found.StartYear is null || !CanWatch(found, userId, admin))
            {
                return Array.Empty<BroadcastPart>();
            }

            c = found;
        }

        return Kept((id, userId), c.UpdatedAt, () => Placed(c).Where(p => _library.CanSee(p.Id, userId)).ToList());
    }

    /// <summary>What a playlist or show would be at broadcast pace from <paramref name="startYear"/> (admins, choosing).</summary>
    public BroadcastPreview Preview(ChannelSource source, int startYear, bool admin)
    {
        RequireAdmin(admin);
        var titles = _library.Titles(source);
        var parts = BroadcastDates.Place(titles, startYear);
        return new BroadcastPreview(BroadcastDates.Suits(titles), parts.Count, parts.Count > 0 ? parts[0].Day : null, parts.Count > 0 ? parts[^1].Day : null);
    }

    private readonly Dictionary<(Guid Channel, Guid User), (DateTimeOffset Of, DateTimeOffset At, IReadOnlyList<BroadcastPart> Parts)> _placed = new();

    private IReadOnlyList<BroadcastPart> Placed(StoredChannel c) =>
        Kept((c.Id, Guid.Empty), c.UpdatedAt, () => BroadcastDates.Place(_library.Titles(c.Sources[0]), c.StartYear!.Value));

    private IReadOnlyList<BroadcastPart> Kept((Guid Channel, Guid User) key, DateTimeOffset of, Func<IReadOnlyList<BroadcastPart>> read)
    {
        var now = _time.GetUtcNow();
        lock (_placed)
        {
            if (_placed.TryGetValue(key, out var hit) && hit.Of == of && now - hit.At < PlacedFor)
            {
                return hit.Parts;
            }
        }

        // Outside the lock: it reads the library.
        var parts = read();
        lock (_placed)
        {
            foreach (var old in _placed.Where(p => now - p.Value.At >= PlacedFor).Select(p => p.Key).ToList())
            {
                _placed.Remove(old);
            }

            _placed[key] = (of, now, parts);
        }

        return parts;
    }

    /// <summary>A broadcast channel in the guide: each day's titles one after another from the evening on.</summary>
    private IEnumerable<ScheduledProgram> Evenings(StoredChannel c, DateTimeOffset from, DateTimeOffset to)
    {
        var first = DateOnly.FromDateTime(TimeZoneInfo.ConvertTime(from, _tz).DateTime).AddDays(-1);
        var last = DateOnly.FromDateTime(TimeZoneInfo.ConvertTime(to, _tz).DateTime);
        foreach (var day in Placed(c).Where(p => p.Day >= first && p.Day <= last).GroupBy(p => p.Day))
        {
            var start = At(day.Key, Evening);
            foreach (var p in day)
            {
                var end = start + TimeSpan.FromMilliseconds(Math.Max(p.RuntimeMs, 60_000));
                if (end > from && start < to)
                {
                    yield return new ScheduledProgram { ItemId = p.Id, Start = start, End = end };
                }

                start = end;
            }
        }
    }

    private DateTimeOffset At(DateOnly day, TimeOnly time)
    {
        var wall = day.ToDateTime(time);
        // A clock change can skip the moment itself: the first one after it.
        while (_tz.IsInvalidTime(wall))
        {
            wall = wall.AddMinutes(30);
        }

        return new DateTimeOffset(wall, _tz.GetUtcOffset(wall));
    }

    private void RequireSuits(StoredChannel c)
    {
        if (c.StartYear is not null && !BroadcastDates.Suits(_library.Titles(c.Sources[0])))
        {
            throw new ChannelException(ChannelError.Invalid, Said.It("channel_broadcast_not_release_order", "Broadcast pace needs titles in the order they were released, with their release dates."));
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

    private GuideProgram Show(ScheduledProgram p, Guid userId)
    {
        var label = _library.Describe(p.ItemId);
        return new GuideProgram(p.ItemId, p.Start, p.End, label?.Title ?? string.Empty, label?.Subtitle, label?.Kind ?? "Unknown", p.Block, label is not null && _library.CanSee(p.ItemId, userId));
    }

    private static bool CanWatch(StoredChannel c, Guid userId, bool admin) => admin || c.Everyone || c.Users.Contains(userId);

    private static void Apply(StoredChannel c, ChannelEdit e)
    {
        c.Name = e.Name.Trim();
        c.Number = e.Number;
        c.Sources = e.Sources.ToList();
        c.Mix = e.Mix;
        c.AlignMinutes = e.AlignMinutes;
        c.Blocks = (e.Blocks ?? Array.Empty<ChannelBlock>()).ToList();
        c.Everyone = e.Everyone;
        c.StartYear = e.StartYear;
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

        if (e.StartYear is { } year)
        {
            if (e.Sources.Count != 1 || e.Sources[0].Kind is not (SourceKind.Playlist or SourceKind.Series) || e.Blocks is { Count: > 0 })
            {
                throw new ChannelException(ChannelError.Invalid, Said.It("channel_broadcast_one_source", "A channel at broadcast pace plays one playlist or one show."));
            }

            if (year is < 1950 or > 2200)
            {
                throw new ChannelException(ChannelError.Invalid, Said.It("channel_broadcast_year", "Choose the year the first title comes round."));
            }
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

    private static void RequireAdmin(bool admin)
    {
        if (!admin)
        {
            throw new ChannelException(ChannelError.NotAdmin, Said.It("channel_only_administrators_change_channels", "Only administrators can change channels."));
        }
    }

    private static ChannelException NotFound() => new(ChannelError.NotFound, Said.It("channel_no_such_channel", "No such channel."));
}
