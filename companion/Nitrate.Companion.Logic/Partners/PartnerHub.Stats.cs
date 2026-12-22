using Nitrate.Companion.Insights;

namespace Nitrate.Companion.Partners;

/// <summary>One of a group's titles: how many parts it has, how many everyone has watched with the group, and how many only some have.</summary>
public record GroupTitleStats(Guid Id, string Name, int Parts, int Everyone, int Some);

/// <summary>How much one member has watched with the group (members see each other's progress already).</summary>
public record GroupMemberStats(Guid Id, string Name, int Parts);

/// <summary>
/// A watch group's own numbers, for one of its members. <paramref name="Parts"/> and
/// <paramref name="WatchedMs"/> count each part once, whoever watched it. The Together figures are
/// only of what the caller was there for: another member's evenings without them aren't told.
/// </summary>
/// <param name="Since">When the group began.</param>
/// <param name="Parts">Episodes and films anyone in it has watched with it.</param>
/// <param name="WatchedMs">How long those are.</param>
/// <param name="Together">Those the caller watched at the same time as someone else in it.</param>
/// <param name="TogetherMs">How long those are.</param>
/// <param name="TogetherDays">On how many days that was.</param>
/// <param name="Weekday">The day of the week they most often did (0 = Sunday); null with too few days, or no one day ahead.</param>
/// <param name="Titles">Its titles, in its own order.</param>
/// <param name="Members">Everyone in it, who has watched most first.</param>
public record GroupStatsView(
    DateTimeOffset Since, int Parts, long WatchedMs, int Together, long TogetherMs, int TogetherDays, int? Weekday,
    IReadOnlyList<GroupTitleStats> Titles, IReadOnlyList<GroupMemberStats> Members);

/// <summary>A watch group's own numbers (feature <c>groupstats</c>), worked out from its record as they're asked for.</summary>
public partial class PartnerHub
{
    /// <summary>Two people finishing a part within this long of each other watched it together.</summary>
    public static readonly TimeSpan SameTime = TimeSpan.FromMinutes(30);

    /// <summary>On how many days a group must have watched together before one of the week's days is named.</summary>
    public const int DaysToName = 3;

    /// <summary>The numbers of a group <paramref name="user"/> is in, by days <paramref name="offset"/> from UTC.</summary>
    public GroupStatsView Stats(Guid user, Guid groupId, TimeSpan offset)
    {
        SeedRecords();
        DateTimeOffset since;
        List<(Guid Id, string Name)> titles;
        List<Guid> members;
        List<GroupWatch> record;
        lock (_lock)
        {
            var g = _state.Groups.FirstOrDefault(x => x.Id == groupId && x.Members.Contains(user))
                ?? throw new PartnerException(PartnerError.NotFound, Said.It("partner_no_such_group", "No such group."));
            since = g.Since;
            titles = g.Titles.Select(t => (t.Id, t.Name)).ToList();
            members = g.Members.ToList();
            record = g.Watched.ToList();
        }

        // Outside the lock: it reads the library. Accounts that are gone hold nobody back.
        members = members.Where(m => _directory.NameOf(m) is not null).ToList();
        record = record.Where(w => members.Contains(w.Member)).ToList();
        var byPart = record.GroupBy(w => w.ItemId).ToDictionary(x => x.Key, x => x.ToList());
        var length = byPart.Keys.ToDictionary(i => i, i => _watch.RuntimeMs(i));

        var together = new List<(Guid Item, DateTimeOffset At)>();
        foreach (var (item, watched) in byPart)
        {
            if (watched.FirstOrDefault(w => w.Member == user)?.At is { } mine
                && watched.Any(w => w.Member != user && w.At is { } at && (at - mine).Duration() <= SameTime))
            {
                together.Add((item, mine));
            }
        }

        var days = together.Select(t => DateOnly.FromDateTime(t.At.ToOffset(offset).DateTime)).Distinct().ToList();
        var week = days.GroupBy(d => d.DayOfWeek).Select(x => (Day: (int)x.Key, Count: x.Count())).OrderByDescending(x => x.Count).ToList();
        int? weekday = days.Count >= DaysToName && (week.Count == 1 || week[0].Count > week[1].Count) ? week[0].Day : null;

        var lines = new List<GroupTitleStats>();
        foreach (var (id, name) in titles)
        {
            var order = _watch.Order(id, user).Distinct().ToList();
            var by = order.Select(i => byPart.TryGetValue(i, out var w) ? w.Select(x => x.Member).Distinct().Count() : 0).ToList();
            var everyone = by.Count(n => n > 0 && n == members.Count);
            if (order.Count > 0)
            {
                lines.Add(new GroupTitleStats(id, name, order.Count, everyone, by.Count(n => n > 0) - everyone));
            }
        }

        return new GroupStatsView(
            since, byPart.Count, length.Values.Sum(), together.Count, together.Sum(t => length[t.Item]), days.Count, weekday, lines,
            members.Select(m => new GroupMemberStats(m, _directory.NameOf(m)!, record.Where(w => w.Member == m).Select(w => w.ItemId).Distinct().Count()))
                .OrderByDescending(m => m.Parts).ThenBy(m => m.Name, StringComparer.CurrentCultureIgnoreCase).ToList());
    }
}
