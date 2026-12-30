using System.Text.Json;

namespace Raven.Companion.Partners;

/// <summary>
/// A group's own copy of a playlist a plugin keeps for each person (<see cref="IGroupCopies"/>): made as
/// the title joins the group, put in the title's place everywhere the group mentions it, and deleted once
/// no group has it. With no such plugin (or an older one that marks nothing) the playlist itself is shared.
/// </summary>
public partial class PartnerHub
{
    /// <summary>How often the copies and shares are looked over with nothing changed: the plugin may be installed, or a copy deleted, any time.</summary>
    private static readonly TimeSpan LookOverEvery = TimeSpan.FromHours(1);

    private readonly IGroupCopies? _copies;

    /// <summary>Told (group, title before, title now) as a copy takes a title's place, for what others keep by title.</summary>
    private readonly Action<Guid, Guid, Guid>? _titleMoved;

    private DateTimeOffset _lookedOver = DateTimeOffset.MinValue;

    /// <summary>Whether <paramref name="t"/> is the title someone means by <paramref name="titleId"/>: itself, or their own playlist of the same list.</summary>
    private static bool Same(GroupTitle t, Guid titleId, string? list) => t.Id == titleId || (list is not null && t.List == list);

    /// <summary>Gives each group its own copy of each kept playlist (outside the lock: it asks Jellyfin).</summary>
    private void CopyPlaylists()
    {
        if (_copies is null)
        {
            return;
        }

        List<(Guid Group, Guid Title, string? List, List<Guid> Members)> titles;
        lock (_lock)
        {
            // A group watching together right now keeps its titles as they are until it's over.
            var now = _time.GetUtcNow();
            var live = _sessions.Values.Where(s => now - s.At < SessionLifetime).SelectMany(s => s.Groups).Select(r => r.Group).ToHashSet();
            titles = _state.Groups.Where(g => !live.Contains(g.Id))
                .SelectMany(g => g.Titles.DistinctBy(t => t.Id).Select(t => (g.Id, t.Id, t.List, g.Members.ToList()))).ToList();
        }

        var made = new Dictionary<(Guid Group, string List), Guid>();
        foreach (var (group, title, known, members) in titles)
        {
            try
            {
                var exists = _copies.Exists(title);
                var list = exists ? _copies.ListOf(title) : known;
                if (list is null)
                {
                    continue;
                }

                if (exists && _copies.IsCopyOf(title, group))
                {
                    made.TryAdd((group, list), title);
                    if (known != list)
                    {
                        Remark(group, title, list);
                    }

                    continue;
                }

                // Deleted by someone: made again from a member's own.
                var source = exists ? title : members.Select(m => _copies.Own(m).TryGetValue(list, out var own) ? own : Guid.Empty).FirstOrDefault(id => id != Guid.Empty);
                if (source == Guid.Empty)
                {
                    continue;
                }

                if (!made.TryGetValue((group, list), out var copy))
                {
                    if (_copies.Make(source, group, members) is not { } fresh)
                    {
                        continue;
                    }

                    made[(group, list)] = copy = fresh;
                }

                PutInPlace(group, title, copy, list);
            }
            catch (Exception)
            {
                // The playlist itself is shared meanwhile; tried again at the next look.
            }
        }

        HashSet<Guid> used;
        lock (_lock)
        {
            if (_state.Incomplete)
            {
                // A copy no group here has may be that of a group that couldn't be read.
                return;
            }

            used = _state.Groups.SelectMany(g => g.Titles).Select(t => t.Id).ToHashSet();
        }

        try
        {
            _copies.DeleteUnused(used);
        }
        catch (Exception)
        {
            // Tried again at the next look.
        }
    }

    /// <summary>The copy's list goes by another mark now (its id, once the old plugin's playlists are taken over).</summary>
    private void Remark(Guid groupId, Guid title, string list)
    {
        lock (_lock)
        {
            foreach (var t in _state.Groups.Where(g => g.Id == groupId).SelectMany(g => g.Titles).Where(t => t.Id == title))
            {
                t.List = list;
            }

            _storage.Save(_state);
        }
    }

    /// <summary>The group's copy takes the title's place: in its titles, record, resume points, breaks, schedule and sessions.</summary>
    private void PutInPlace(Guid groupId, Guid title, Guid copy, string list)
    {
        lock (_lock)
        {
            var at = _state.Groups.FindIndex(g => g.Id == groupId && g.HasTitle(title));
            if (at < 0)
            {
                // Left the group meanwhile; the copy goes with the unused ones.
                return;
            }

            // Every mention, whatever the group keeps by title: ids are written one way throughout.
            var g = JsonSerializer.Deserialize<WatchGroup>(JsonSerializer.Serialize(_state.Groups[at]).Replace(title.ToString("D"), copy.ToString("D"), StringComparison.Ordinal))!;
            foreach (var t in g.Titles.Where(t => t.Id == copy))
            {
                t.List = list;
            }

            // Two people's playlists of the same list, both in the group: one title now.
            g.Titles = g.Titles.DistinctBy(t => (t.Id, t.Broadcast)).ToList();
            g.Watched = g.Watched.DistinctBy(w => (w.Member, w.ItemId, w.TitleId, w.Broadcast)).ToList();
            FirstTitle(g);
            _state.Groups[at] = g;
            foreach (var n in _state.Parties.Where(n => n.GroupId == groupId && n.TitleId == title))
            {
                n.TitleId = copy;
            }

            // Shared as it was made.
            _state.PlaylistShares.AddRange(g.Members.Select(m => Share(copy, m)).Where(k => !_state.PlaylistShares.Contains(k)));
            _storage.Save(_state);
        }

        _titleMoved?.Invoke(groupId, title, copy);
    }

    /// <summary>The caller's view with their own playlist of each copied one: where their page's Individual is.</summary>
    private GroupView WithOwn(GroupView view, IReadOnlyDictionary<string, Guid> own, IReadOnlyDictionary<Guid, string> lists) =>
        own.Count == 0 ? view : view with
        {
            Titles = view.Titles?.Select(t => lists.TryGetValue(t.Id, out var list) && own.TryGetValue(list, out var id) ? t with { OwnId = id } : t).ToList(),
        };

    private List<GroupView> WithOwn(Guid user, List<GroupView> views)
    {
        Dictionary<Guid, string> lists;
        lock (_lock)
        {
            lists = _state.Groups.Where(g => g.Members.Contains(user)).SelectMany(g => g.Titles).Where(t => t.List is not null).DistinctBy(t => t.Id).ToDictionary(t => t.Id, t => t.List!);
        }

        if (_copies is null || lists.Count == 0)
        {
            return views;
        }

        var own = _copies.Own(user);
        return views.Select(v => WithOwn(v, own, lists)).ToList();
    }
}
