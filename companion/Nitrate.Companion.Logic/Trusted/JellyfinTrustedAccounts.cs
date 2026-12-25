using System.Security.Cryptography;
using System.Text;
using Jellyfin.Data;
using Jellyfin.Data.Queries;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Controller.Devices;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Session;
using Nitrate.Companion.Sso;

namespace Nitrate.Companion.Trusted;

/// <summary>Jellyfin's users and devices, for trusted devices (signing in as single sign-on does).</summary>
public class JellyfinTrustedAccounts : ITrustedAccounts
{
    private readonly IUserManager _users;
    private readonly IDeviceManager _devices;
    private readonly ISessionManager _sessions;
    private readonly JellyfinSsoAccounts _signIn;

    /// <summary>Initializes a new instance of the <see cref="JellyfinTrustedAccounts"/> class.</summary>
    public JellyfinTrustedAccounts(IUserManager users, IDeviceManager devices, ISessionManager sessions)
    {
        _users = users;
        _devices = devices;
        _sessions = sessions;
        _signIn = new JellyfinSsoAccounts(users, devices, sessions);
    }

    /// <inheritdoc />
    public TrustedAccount? Find(Guid userId, string deviceId)
    {
        if (userId == Guid.Empty || _users.GetUserById(userId) is not { } user)
        {
            return null;
        }

        return new TrustedAccount(
            user.Username,
            user.HasPermission(PermissionKind.IsAdministrator),
            !user.HasPermission(PermissionKind.IsDisabled) && _devices.CanAccessDevice(user, deviceId),
            Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(userId.ToString("N") + "\n" + user.Password))));
    }

    /// <inheritdoc />
    public Task<string> SignIn(Guid userId, SsoDevice device) => _signIn.SignIn(userId, device);

    /// <inheritdoc />
    public async Task SignOut(Guid userId, string deviceId)
    {
        foreach (var device in _devices.GetDevices(new DeviceQuery { DeviceId = deviceId, UserId = userId }).Items)
        {
            await _sessions.Logout(device.AccessToken).ConfigureAwait(false);
        }
    }

    /// <inheritdoc />
    public IReadOnlyList<Guid> Admins() => _users.GetUsers().Where(u => u.HasPermission(PermissionKind.IsAdministrator)).Select(u => u.Id).ToList();
}
