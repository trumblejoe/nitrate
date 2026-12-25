using Nitrate.Companion.Channels;

namespace Nitrate.Companion.Partners;

/// <summary>The household's channels as Group Watch Sessions use them.</summary>
public class SessionChannels : ISessionChannels
{
    /// <summary>How many programs a group tunes in to, as many as someone tuning in on their own gets.</summary>
    private const int Count = 20;

    private readonly ChannelHub _channels;
    private readonly Func<Guid, bool> _admin;

    /// <summary>Initializes a new instance of the <see cref="SessionChannels"/> class.</summary>
    public SessionChannels(ChannelHub channels, Func<Guid, bool> admin)
    {
        _channels = channels;
        _admin = admin;
    }

    /// <inheritdoc />
    public SessionChannel Tune(Guid channel, Guid user)
    {
        try
        {
            var c = _channels.Get(channel, user, _admin(user));
            if (c.StartYear is not null)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_channel_has_group", "A channel at broadcast pace is followed with a watch group of its own."));
            }

            return new SessionChannel(c.Id, c.Name, _channels.Tune(channel, user, _admin(user), Count).Select(p => new SessionProgram(p.ItemId, p.Title, p.Start, p.End)).ToList());
        }
        catch (ChannelException e)
        {
            throw new PartnerException(PartnerError.NotFound, e.Said);
        }
    }

    /// <inheritdoc />
    public bool CanWatch(Guid channel, Guid user) => _channels.Granted(channel, user, _admin(user));

    /// <inheritdoc />
    public bool CanSee(Guid itemId, Guid user) => _channels.CanSee(itemId, user);
}
