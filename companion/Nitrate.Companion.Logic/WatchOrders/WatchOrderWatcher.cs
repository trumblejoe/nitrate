using System.Collections.Concurrent;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Playlists;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Nitrate.Companion.Partners;

namespace Nitrate.Companion.WatchOrders;

/// <summary>
/// Keeps watch orders current between runs: soon after the server starts; as a watch group gets a copy
/// of one; and, for people whose playlists start at their next unwatched title, as they watch.
/// </summary>
public sealed class WatchOrderWatcher : IHostedService, IDisposable
{
    private static readonly TimeSpan AfterStart = TimeSpan.FromSeconds(90);

    /// <summary>
    /// How long marks have to stand before a playlist follows them. Jellyfin repeats a mark every few
    /// seconds during the credits, and what's watched from a playlist or with a group is marked and put
    /// back as it stops.
    /// </summary>
    private static readonly TimeSpan Settle = TimeSpan.FromSeconds(30);

    private readonly WatchOrderKeeper _keeper;
    private readonly ILibraryManager _library;
    private readonly IUserDataManager _userData;
    private readonly ILogger<WatchOrderWatcher> _log;
    private readonly CancellationTokenSource _stopping = new();
    private readonly ConcurrentDictionary<Guid, int> _latest = new();
    private readonly ConcurrentDictionary<Guid, bool> _copies = new();

    /// <summary>Initializes a new instance of the <see cref="WatchOrderWatcher"/> class.</summary>
    public WatchOrderWatcher(WatchOrderKeeper keeper, ILibraryManager library, IUserDataManager userData, ILogger<WatchOrderWatcher> log)
    {
        _keeper = keeper;
        _library = library;
        _userData = userData;
        _log = log;
    }

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        _library.ItemUpdated += OnUpdated;
        _userData.UserDataSaved += OnSaved;
        if (_keeper.Due)
        {
            Later(AfterStart, () => _keeper.RunAsync(_stopping.Token));
        }

        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public Task StopAsync(CancellationToken cancellationToken)
    {
        _library.ItemUpdated -= OnUpdated;
        _userData.UserDataSaved -= OnSaved;
        _stopping.Cancel();
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public void Dispose() => _stopping.Dispose();

    private void OnUpdated(object? sender, ItemChangeEventArgs e)
    {
        // Filling it says "updated" again.
        if (e.Item is Playlist && !string.IsNullOrEmpty(e.Item.GetProviderId(JellyfinGroupCopies.GroupKey)) && _keeper.Working && _copies.TryAdd(e.Item.Id, true))
        {
            var id = e.Item.Id;
            Later(TimeSpan.Zero, () => _keeper.CopiedAsync(id, _stopping.Token));
        }
    }

    private void OnSaved(object? sender, UserDataSaveEventArgs e)
    {
        if (e.UserData is null || !(e.UserData.Played || e.SaveReason == UserDataSaveReason.TogglePlayed) || !_keeper.Follows(e.UserId))
        {
            return;
        }

        var (person, mine) = (e.UserId, _latest.AddOrUpdate(e.UserId, 1, (_, n) => n + 1));
        Later(Settle, () => _latest.GetValueOrDefault(person) == mine ? _keeper.WatchedAsync(person, _stopping.Token) : Task.CompletedTask);
    }

    private void Later(TimeSpan wait, Func<Task> work) => _ = Task.Run(async () =>
    {
        try
        {
            await Task.Delay(wait, _stopping.Token).ConfigureAwait(false);
            await work().ConfigureAwait(false);
        }
        catch (Exception e) when (e is OperationCanceledException or ObjectDisposedException)
        {
            // The server is stopping; the next run catches up.
        }
        catch (Exception e)
        {
            _log.LogWarning(e, "The watch orders couldn't be updated.");
        }
    });
}
