using Raven.Companion.Channels;

namespace Raven.Companion.Partners;

/// <summary>The household's channels as Live Group Sessions use them.</summary>
public class SessionChannels : ISessionChannels
{
    /// <summary>How much of the schedule a group takes with it as it tunes in.</summary>
    private const int Count = 60;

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
            if (c.Person is not null)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_channel_personal", "This channel is yours alone. Choose Individual to tune in."));
            }

            return new SessionChannel(c.Id, c.Name, _channels.Upcoming(channel, user, _admin(user)).Take(Count).Select(p => new SessionProgram(p.ItemId, string.Empty, p.Start, p.End, p.Cursor)).ToList());
        }
        catch (ChannelException e)
        {
            throw new PartnerException(PartnerError.NotFound, e.Said);
        }
    }

    /// <inheritdoc />
    public bool CanWatch(Guid channel, Guid user) => _channels.Granted(channel, user, _admin(user));

    /// <inheritdoc />
    public SessionPick? Choose(Guid channel, Guid group, SessionProgram program, IReadOnlyList<Guid> people) =>
        _channels.Choose(channel, program.ItemId, program.Source, people, group) is { } p ? new SessionPick(p.ItemId, p.Label.Title, p.Fresh, p.RuntimeMs) : null;

    /// <inheritdoc />
    public bool CanSee(Guid itemId, Guid user) => _channels.CanSee(itemId, user);

    /// <inheritdoc />
    public void Watched(Guid channel, Guid group, Guid itemId, Guid user) => _channels.Watched(user, new ChannelUse(channel, group), itemId);
}
