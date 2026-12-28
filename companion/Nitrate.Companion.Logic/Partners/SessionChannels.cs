using Nitrate.Companion.Channels;

namespace Nitrate.Companion.Partners;

/// <summary>The household's channels as Live Group Sessions use them.</summary>
public class SessionChannels : ISessionChannels
{
    /// <summary>How many programs a group tunes in to, as many as someone tuning in on their own gets.</summary>
    private const int Count = 20;

    private readonly ChannelHub _channels;
    private readonly Func<Guid, bool> _admin;
    private readonly TimeProvider _time;

    /// <summary>Initializes a new instance of the <see cref="SessionChannels"/> class.</summary>
    public SessionChannels(ChannelHub channels, Func<Guid, bool> admin, TimeProvider time)
    {
        _time = time;
        _channels = channels;
        _admin = admin;
    }

    /// <inheritdoc />
    public SessionChannel Tune(Guid channel, Guid user, IReadOnlyList<Guid> with)
    {
        try
        {
            var c = _channels.Get(channel, user, _admin(user));
            if (c.Person is not null)
            {
                throw new PartnerException(PartnerError.Invalid, Said.It("partner_channel_personal", "This channel is yours alone. Choose Individual to tune in."));
            }

            var now = _time.GetUtcNow();
            // What isn't the schedule's own has no point it has got to: it starts at its beginning, once they've gathered.
            return new SessionChannel(c.Id, c.Name, _channels.Tune(channel, user, _admin(user), Count, null, with.Where(m => CanWatch(channel, m)).ToList())
                .Select(p => p.Instead && p.Start < now ? new SessionProgram(p.ItemId, p.Title, now, now + (p.End - p.Start)) : new SessionProgram(p.ItemId, p.Title, p.Start, p.End)).ToList());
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

    /// <inheritdoc />
    public void Watched(Guid itemId, Guid user) => _channels.Watched(user, itemId);
}
