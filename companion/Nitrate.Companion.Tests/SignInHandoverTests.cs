using System.Security.Cryptography;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Handover;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>A sign-in passed from a phone to a TV: only between one person's devices, once, for minutes.</summary>
public sealed class SignInHandoverTests
{
    private static readonly Guid Joe = Guid.NewGuid();
    private static readonly Guid Mom = Guid.NewGuid();
    private static readonly string Key = NewKey();
    private readonly FakeTimeProvider _time = new(DateTimeOffset.FromUnixTimeMilliseconds(1_800_000_000_000));
    private readonly SignInHandover _handover;

    public SignInHandoverTests() => _handover = new(_time);

    private static string NewKey(int bits = 2048)
    {
        using var rsa = RSA.Create(bits);
        return Convert.ToBase64String(rsa.ExportSubjectPublicKeyInfo());
    }

    [Fact]
    public void HandedOverOnce()
    {
        _handover.Ask(Joe, "tv", "Living room", Key);
        Assert.Equal(new HandoverAsk("tv", "Living room", Key), Assert.Single(_handover.Asking(Joe)));
        Assert.Null(_handover.Take(Joe, "tv"));
        Assert.True(_handover.Give(Joe, "tv", "locked"));
        Assert.Empty(_handover.Asking(Joe));
        Assert.False(_handover.Give(Joe, "tv", "another"));
        Assert.Equal("locked", _handover.Take(Joe, "tv"));
        Assert.Null(_handover.Take(Joe, "tv"));
    }

    [Fact]
    public void OnlyBetweenOnePersonsDevices()
    {
        _handover.Ask(Joe, "tv", "Living room", Key);
        Assert.Empty(_handover.Asking(Mom));
        Assert.False(_handover.Give(Mom, "tv", "locked"));
        Assert.True(_handover.Give(Joe, "tv", "locked"));
        Assert.Null(_handover.Take(Mom, "tv"));
        Assert.Null(_handover.Take(Joe, "bedroom"));
    }

    [Fact]
    public void ForgottenAfterMinutesOrWhenStopped()
    {
        _handover.Ask(Joe, "tv", "Living room", Key);
        _handover.Give(Joe, "tv", "locked");
        _time.Advance(SignInHandover.Life);
        Assert.Null(_handover.Take(Joe, "tv"));

        _handover.Ask(Joe, "tv", "Living room", Key);
        _handover.Stop(Joe, "tv");
        Assert.Empty(_handover.Asking(Joe));
    }

    [Fact]
    public void AskingAgainDropsWhatWasSentForTheOldKey()
    {
        _handover.Ask(Joe, "tv", "Living room", Key);
        _handover.Give(Joe, "tv", "locked");
        _handover.Ask(Joe, "tv", "Living room", NewKey());
        Assert.Null(_handover.Take(Joe, "tv"));
    }

    [Fact]
    public void RefusesWhatItCannotCarry()
    {
        foreach (var bad in new[] { string.Empty, "not base64!", Convert.ToBase64String([1, 2, 3]), NewKey(1024), new string('A', 2_000) })
        {
            Assert.Throws<HandoverException>(() => _handover.Ask(Joe, "tv", "Living room", bad));
        }

        _handover.Ask(Joe, "tv", "Living room", Key);
        Assert.Throws<HandoverException>(() => _handover.Give(Joe, "tv", string.Empty));
        Assert.Throws<HandoverException>(() => _handover.Give(Joe, "tv", new string('A', 9_000)));
        for (var i = 1; i < 10; i++)
        {
            _handover.Ask(Joe, "tv" + i, "TV", Key);
        }

        Assert.Throws<HandoverException>(() => _handover.Ask(Joe, "tv10", "TV", Key));
        _handover.Ask(Mom, "tv", "TV", Key);
    }
}
