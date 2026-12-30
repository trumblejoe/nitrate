using System.Text.Json;

namespace Raven.Companion.Partners;

/// <summary>What's kept by a title or a person that is no longer there under that id.</summary>
public partial class PartnerHub : Raven.Companion.Titles.IFollowsTitles
{
    /// <inheritdoc />
    public void MoveTitle(Guid from, Guid to)
    {
        // Every mention, whatever is kept by title: ids are written one way throughout.
        T Moved<T>(T kept, ref bool changed)
        {
            var json = JsonSerializer.Serialize(kept);
            if (!json.Contains(from.ToString("D"), StringComparison.Ordinal))
            {
                return kept;
            }

            changed = true;
            return JsonSerializer.Deserialize<T>(json.Replace(from.ToString("D"), to.ToString("D"), StringComparison.Ordinal))!;
        }

        lock (_lock)
        {
            var any = false;
            for (var i = 0; i < _state.Groups.Count; i++)
            {
                var changed = false;
                var g = Moved(_state.Groups[i], ref changed);
                if (!changed)
                {
                    continue;
                }

                // Watched or stopped in under both: once now, as first watched and as last stopped.
                g.Titles = g.Titles.DistinctBy(t => (t.Id, t.Broadcast)).ToList();
                g.Watched = g.Watched.OrderBy(w => w.At ?? DateTimeOffset.MinValue).DistinctBy(w => (w.Member, w.ItemId, w.TitleId, w.Broadcast)).ToList();
                g.Resume = g.Resume.OrderByDescending(r => r.At).DistinctBy(r => (r.Member, r.ItemId, r.TitleId, r.Broadcast)).ToList();
                g.Passed = g.Passed.Distinct().ToList();
                FirstTitle(g);
                _state.Groups[i] = g;
                any = true;
            }

            _state.Requests = _state.Requests.Select(r => Moved(r, ref any)).ToList();
            _state.Parties = _state.Parties.Select(n => Moved(n, ref any)).ToList();
            if (any)
            {
                _storage.Save(_state);
            }
        }
    }

    /// <summary>Everyone with a resume point in a group.</summary>
    public IReadOnlyCollection<Guid> Resuming()
    {
        lock (_lock)
        {
            return _state.Groups.SelectMany(g => g.Resume).Select(r => r.Member).ToHashSet();
        }
    }

    /// <summary>Lets go of where [user] stopped in every group's titles (their account is deleted).</summary>
    public void ForgetResume(Guid user)
    {
        lock (_lock)
        {
            if (_state.Groups.Sum(g => g.Resume.RemoveAll(r => r.Member == user)) > 0)
            {
                _storage.Save(_state);
            }
        }
    }
}
