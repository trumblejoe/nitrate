using System.Globalization;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Raven.Companion.Storage;

namespace Raven.Companion.Accounts;

/// <summary>
/// Deletes what was a deleted account's alone: its diary, its playlists' records (rewatches and watchlists'
/// too), where it stopped in things (for its groups, in catalogs' books), what it watched when, its log of
/// watched changes, its places on channels, its children's limits and minutes, its saved moments and
/// subtitle looks, its own channels, its devices' reports and trust, its favorite chats and how far it read
/// them, its votes on found parts (one already decided stays so) and its leave to edit metadata. What it wrote to others stays, under
/// "Former account", and so do its screenplays, which may be shared. Jellyfin doesn't tell plugins' logic of a deletion, so the accounts are compared
/// with whose data is kept; one counts as deleted only when it has been missing for <see cref="Wait"/>, and
/// nothing is decided while no account can be read at all.
/// </summary>
public class AccountKeeper
{
    /// <summary>How long an account is missing before its data goes.</summary>
    public static readonly TimeSpan Wait = TimeSpan.FromDays(1);

    private const string MissingKind = "account-missing";

    /// <summary>The kinds whose owner is a person.</summary>
    private static readonly string[] Owned = ["diary", "plrecord", "catalog-place", "sitting", "watchlog", "watchq", "watchundo", "chplace", "childlimits", "childminutes", "childday", "moment", "looks.people"];

    /// <summary>The kinds whose key is, or begins with, a person.</summary>
    private static readonly string[] Keyed = [Insights.ThreadBook.FavouriteKind, Insights.ThreadBook.ReadKind, Insights.SegmentVotes.Kind];

    private readonly CompanionDb _db;
    private readonly Func<IReadOnlyCollection<Guid>> _accounts;
    private readonly Diary.DiaryHub _diary;
    private readonly Partners.PartnerHub _partners;
    private readonly Devices.DeviceHub _devices;
    private readonly Trusted.TrustedDevices _trusted;
    private readonly Channels.ChannelHub _channels;
    private readonly Metadata.MetadataEditorStore _editors;
    private readonly TimeProvider _time;

    /// <summary>Initializes a new instance of the <see cref="AccountKeeper"/> class ([accounts]: every account there is, disabled ones too).</summary>
    public AccountKeeper(CompanionDb db, Func<IReadOnlyCollection<Guid>> accounts, Diary.DiaryHub diary, Partners.PartnerHub partners, Devices.DeviceHub devices, Trusted.TrustedDevices trusted, Channels.ChannelHub channels, Metadata.MetadataEditorStore editors, TimeProvider time)
    {
        _db = db;
        _accounts = accounts;
        _diary = diary;
        _partners = partners;
        _devices = devices;
        _trusted = trusted;
        _channels = channels;
        _editors = editors;
        _time = time;
    }

    /// <summary>Looks once; the accounts whose data was deleted now.</summary>
    public IReadOnlyList<Guid> Look()
    {
        var accounts = _accounts().ToHashSet();
        if (accounts.Count == 0)
        {
            return [];
        }

        var now = _time.GetUtcNow();
        var people = Owned.SelectMany(k => _db.Rows("SELECT DISTINCT owner, '' FROM records WHERE kind = $k", ("$k", k))).Select(r => r.Key)
            .Concat(Keyed.SelectMany(k => _db.Rows("SELECT DISTINCT substr(key, 1, 32), '' FROM records WHERE kind = $k", ("$k", k))).Select(r => r.Key))
            .Select(o => Guid.TryParseExact(o, "N", out var id) ? id : Guid.Empty)
            .Concat(_partners.Resuming()).Concat(_devices.People()).Concat(_trusted.People()).Concat(_channels.People()).Concat(_editors.Editors().Select(e => e.UserId)).Where(id => id != Guid.Empty).ToHashSet();
        var missing = _db.Pairs(MissingKind);
        var gone = new List<Guid>();
        foreach (var id in people.Where(p => !accounts.Contains(p)))
        {
            var key = id.ToString("N");
            if (!missing.TryGetValue(key, out var since) || !long.TryParse(since, out var ms))
            {
                _db.PutPair(MissingKind, key, now.ToUnixTimeMilliseconds().ToString(CultureInfo.InvariantCulture));
            }
            else if (now - DateTimeOffset.FromUnixTimeMilliseconds(ms) >= Wait)
            {
                _diary.Forget(id);
                _partners.ForgetResume(id);
                _devices.Forget(id);
                _trusted.Forget(id);
                _channels.ForgetPerson(id);
                _editors.Remove(id);
                foreach (var kind in Keyed)
                {
                    _db.Execute("DELETE FROM records WHERE kind = $k AND substr(key, 1, 32) = $p", ("$k", kind), ("$p", key));
                }

                foreach (var kind in Owned)
                {
                    _db.Execute("DELETE FROM records WHERE kind = $k AND owner = $o", ("$k", kind), ("$o", key));
                    _db.Execute("DELETE FROM records WHERE kind = 'damaged' AND owner = $o", ("$o", kind + "|" + key));
                }

                _db.DeletePair(MissingKind, key);
                gone.Add(id);
            }
        }

        // Back again (Jellyfin's own database restored).
        foreach (var key in missing.Keys.Where(k => Guid.TryParseExact(k, "N", out var id) && accounts.Contains(id)))
        {
            _db.DeletePair(MissingKind, key);
        }

        return gone;
    }
}

/// <summary>Runs <see cref="AccountKeeper"/> a quarter of an hour after the start, then every six hours.</summary>
public class AccountKeeping(AccountKeeper keeper, TimeProvider time, ILogger<AccountKeeping> log) : BackgroundService
{
    /// <inheritdoc />
    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        try
        {
            await Task.Delay(TimeSpan.FromMinutes(15), time, stoppingToken).ConfigureAwait(false);
            while (true)
            {
                try
                {
                    if (keeper.Look() is { Count: > 0 } gone)
                    {
                        log.LogInformation("Raven Companion: deleted the private data of {Count} deleted accounts", gone.Count);
                    }
                }
                catch (Exception e) when (e is not OperationCanceledException)
                {
                    log.LogWarning(e, "Raven Companion: couldn't look for deleted accounts");
                }

                await Task.Delay(TimeSpan.FromHours(6), time, stoppingToken).ConfigureAwait(false);
            }
        }
        catch (OperationCanceledException)
        {
            // Stopping (or swapped out): the next logic carries on.
        }
    }
}
