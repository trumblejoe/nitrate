using Jellyfin.Database.Implementations;
using MediaBrowser.Controller;
using MediaBrowser.Controller.Library;
using Microsoft.EntityFrameworkCore;

namespace Raven.Companion.Offsite;

/// <summary>One of a person's settings that Raven's apps keep in Jellyfin: watchlists, display settings, device backups.</summary>
public record KeptSetting(Guid Person, Guid Place, string Key, string Value);

/// <summary>The server's accounts, and what Raven's apps keep in Jellyfin for them.</summary>
public interface IHousehold
{
    /// <summary>Every account.</summary>
    IReadOnlyList<(Guid Id, string Name)> People();

    /// <summary>Everyone's settings.</summary>
    IReadOnlyList<KeptSetting> Settings();

    /// <summary>Keeps [settings], over those of the same name; others stay.</summary>
    void Save(IReadOnlyList<KeptSetting> settings);
}

/// <summary>Jellyfin's.</summary>
public class JellyfinHousehold(IUserManager users, IDisplayPreferencesManager preferences, IDbContextFactory<JellyfinDbContext> database) : IHousehold
{
    private const string Client = "raven";

    /// <inheritdoc />
    public IReadOnlyList<(Guid Id, string Name)> People() => users.GetUsers().Select(u => (u.Id, u.Username)).ToList();

    /// <inheritdoc />
    public IReadOnlyList<KeptSetting> Settings()
    {
        using var db = database.CreateDbContext();
        return db.CustomItemDisplayPreferences.AsNoTracking().Where(p => p.Client == Client && p.Value != null)
            .Select(p => new { p.UserId, p.ItemId, p.Key, p.Value }).AsEnumerable()
            .Select(p => new KeptSetting(p.UserId, p.ItemId, p.Key, p.Value!)).ToList();
    }

    /// <inheritdoc />
    public void Save(IReadOnlyList<KeptSetting> settings)
    {
        foreach (var place in settings.GroupBy(s => (s.Person, s.Place)))
        {
            var all = preferences.ListCustomItemDisplayPreferences(place.Key.Person, place.Key.Place, Client);
            foreach (var setting in place)
            {
                all[setting.Key] = setting.Value;
            }

            preferences.SetCustomItemDisplayPreferences(place.Key.Person, place.Key.Place, Client, all);
        }
    }
}
