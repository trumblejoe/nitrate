using System.Security.Cryptography;
using Microsoft.Extensions.Time.Testing;
using Nitrate.Companion.Sso;
using Nitrate.Companion.Storage;
using Nitrate.Companion.Trusted;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>Devices coming back after losing their sign-in: who is let in, who waits, and what can't be reused.</summary>
public sealed class TrustedDevicesTests : IDisposable
{
    private const string Tv = "tv-1";
    private static readonly Guid Mom = Guid.NewGuid();
    private static readonly Guid Joe = Guid.NewGuid();

    private readonly CompanionDb _db = new(":memory:");
    private readonly FakeTimeProvider _time = new(DateTimeOffset.FromUnixTimeMilliseconds(1_800_000_000_000));
    private readonly FakeAccounts _accounts = new();
    private readonly ECDsa _key = ECDsa.Create(ECCurve.NamedCurves.nistP256);
    private readonly TrustedDevices _trusted;
    private List<Guid> _told = [Joe];
    private int _news;

    public TrustedDevicesTests()
    {
        _trusted = new TrustedDevices(_db, _accounts, _time);
        _trusted.News += to =>
        {
            Assert.Equal(_told, to);
            _news++;
        };
        _trusted.Trust(Mom, Tv, "Living room TV", "Nitrate TV", PublicKey(_key));
    }

    public void Dispose()
    {
        _trusted.Dispose();
        _db.Dispose();
        _key.Dispose();
    }

    private sealed class FakeAccounts : ITrustedAccounts
    {
        public Dictionary<Guid, TrustedAccount> People { get; } = new()
        {
            [Mom] = new("mom", false, true, "p1"),
            [Joe] = new("joe", true, true, "p1"),
        };

        public List<Guid> SignIns { get; } = new();

        public List<string> SignOuts { get; } = new();

        public TrustedAccount? Find(Guid userId, string deviceId) => People.GetValueOrDefault(userId);

        public Task<string> SignIn(Guid userId, SsoDevice device)
        {
            SignIns.Add(userId);
            return Task.FromResult("token-" + SignIns.Count);
        }

        public Task SignOut(Guid userId, string deviceId)
        {
            SignOuts.Add(deviceId);
            return Task.CompletedTask;
        }

        public IReadOnlyList<Guid> Admins() => People.Where(p => p.Value.Admin).Select(p => p.Key).ToList();
    }

    private static string PublicKey(ECDsa key) => Convert.ToBase64String(key.ExportSubjectPublicKeyInfo());

    private static string Sign(ECDsa key, Guid user, string device, string nonce) =>
        Convert.ToBase64String(key.SignData(TrustedDevices.Message(user, device, nonce), HashAlgorithmName.SHA256, DSASignatureFormat.Rfc3279DerSequence));

    private Task<ReturnResult> Ask(ECDsa? key = null, Guid? user = null, string device = Tv)
    {
        var who = user ?? Mom;
        var nonce = _trusted.Nonce(who, device);
        return _trusted.Return(who, device, nonce, Sign(key ?? _key, who, device, nonce), "1.0");
    }

    [Fact]
    public async Task WaitsForAnAdminThenComesBackOnce()
    {
        Assert.Equal(ReturnState.Waiting, (await Ask()).State);
        Assert.Equal(ReturnState.Waiting, (await Ask()).State);
        Assert.Equal(1, _news);
        Assert.NotNull(Assert.Single(_trusted.View()).AskedAt);
        Assert.True(_trusted.Approve(Mom, Tv));
        var back = await Ask();
        Assert.Equal(new ReturnResult(ReturnState.Done, "token-1"), back);
        var seen = Assert.Single(_trusted.View());
        Assert.Null(seen.AskedAt);
        Assert.False(seen.ReturnedAlone);
        Assert.Equal(1, seen.Returns);

        // One approval, one return.
        Assert.Equal(ReturnState.Waiting, (await Ask()).State);
    }

    [Fact]
    public async Task ComesBackByItselfWhereAnAdminSaidSoAndTellsThem()
    {
        Assert.True(_trusted.SetAuto(Mom, Tv, true));
        Assert.Equal(ReturnState.Done, (await Ask()).State);
        Assert.Equal(1, _news);
        Assert.True(Assert.Single(_trusted.View()).ReturnedAlone);
        Assert.True(_trusted.SetAuto(Mom, Tv, false));
        Assert.Equal(ReturnState.Waiting, (await Ask()).State);
    }

    [Fact]
    public async Task ANewPasswordNeedsApprovalAgain()
    {
        _trusted.SetAuto(Mom, Tv, true);
        _accounts.People[Mom] = _accounts.People[Mom] with { PasswordMark = "p2" };
        Assert.Equal(ReturnState.Waiting, (await Ask()).State);

        // The device leaving its key again doesn't get round it.
        _trusted.Trust(Mom, Tv, "Living room TV", "Nitrate TV", PublicKey(_key));
        Assert.Equal(ReturnState.Waiting, (await Ask()).State);
        _trusted.Approve(Mom, Tv);
        Assert.Equal(ReturnState.Done, (await Ask()).State);
        Assert.Equal(ReturnState.Done, (await Ask()).State);
    }

    [Fact]
    public async Task AdminsDevicesAlwaysWait()
    {
        _trusted.Trust(Joe, "tv-joe", "Den", "Nitrate TV", PublicKey(_key));
        Assert.Throws<TrustedException>(() => _trusted.SetAuto(Joe, "tv-joe", true));

        // Nor one whose person was made an admin after it was turned on (every admin is told).
        _trusted.SetAuto(Mom, Tv, true);
        _accounts.People[Mom] = _accounts.People[Mom] with { Admin = true };
        _accounts.People[Joe] = _accounts.People[Joe] with { Admin = false };
        _told = [Mom];
        Assert.False(_trusted.View().Single(d => d.UserId == Mom).Auto);
        Assert.Equal(ReturnState.Waiting, (await Ask()).State);
        Assert.Empty(_accounts.SignIns);
    }

    [Fact]
    public async Task OnlyTheKeysHolderIsBelieved()
    {
        _trusted.SetAuto(Mom, Tv, true);
        using var other = ECDsa.Create(ECCurve.NamedCurves.nistP256);
        Assert.Equal(ReturnState.NotTrusted, (await Ask(other)).State);
        Assert.Equal(ReturnState.NotTrusted, (await Ask(device: "tv-unknown")).State);
        var nonce = _trusted.Nonce(Mom, Tv);
        Assert.Equal(ReturnState.NotTrusted, (await _trusted.Return(Mom, Tv, nonce, "not base64!", "1")).State);
        Assert.Empty(_accounts.SignIns);

        // Leaving another key for the same device starts it again, without its admin's leave.
        _trusted.Trust(Mom, Tv, "Living room TV", "Nitrate TV", PublicKey(other));
        Assert.Equal(ReturnState.Waiting, (await Ask(other)).State);
        Assert.Equal(ReturnState.NotTrusted, (await Ask()).State);
    }

    [Fact]
    public async Task AProofWorksOnceBrieflyAndOnlyForItsDevice()
    {
        _trusted.SetAuto(Mom, Tv, true);
        var nonce = _trusted.Nonce(Mom, Tv);
        var proof = Sign(_key, Mom, Tv, nonce);
        Assert.Equal(ReturnState.Done, (await _trusted.Return(Mom, Tv, nonce, proof, "1")).State);
        Assert.Equal(ReturnState.Again, (await _trusted.Return(Mom, Tv, nonce, proof, "1")).State);

        var late = _trusted.Nonce(Mom, Tv);
        _time.Advance(TrustedDevices.NonceLife);
        Assert.Equal(ReturnState.Again, (await _trusted.Return(Mom, Tv, late, Sign(_key, Mom, Tv, late), "1")).State);

        var elsewhere = _trusted.Nonce(Mom, "tv-2");
        Assert.Equal(ReturnState.Again, (await _trusted.Return(Mom, Tv, elsewhere, Sign(_key, Mom, Tv, elsewhere), "1")).State);
        Assert.Equal(ReturnState.Again, (await _trusted.Return(Mom, Tv, "1.2.3", "", "1")).State);
        Assert.Equal(ReturnState.Again, (await _trusted.Return(Mom, Tv, "", "", "1")).State);
        Assert.Single(_accounts.SignIns);
    }

    [Fact]
    public async Task RemovedDisabledOrGoneIsNotTrusted()
    {
        _trusted.SetAuto(Mom, Tv, true);
        _accounts.People[Mom] = _accounts.People[Mom] with { Allowed = false };
        Assert.Equal(ReturnState.NotTrusted, (await Ask()).State);
        _accounts.People[Mom] = _accounts.People[Mom] with { Allowed = true };
        Assert.True(await _trusted.Remove(Mom, Tv, signOut: true));
        Assert.Equal([Tv], _accounts.SignOuts);
        Assert.Equal(ReturnState.NotTrusted, (await Ask()).State);
        Assert.False(await _trusted.Remove(Mom, Tv, signOut: true));
    }

    [Fact]
    public async Task AnApprovalLapsesAndOnlyAnswersAnAsk()
    {
        Assert.False(_trusted.Approve(Mom, Tv));
        await Ask();
        _trusted.Approve(Mom, Tv);
        _time.Advance(TrustedDevices.ApprovalLife);
        Assert.Equal(ReturnState.Waiting, (await Ask()).State);
        _time.Advance(TrustedDevices.AskLife);
        Assert.Null(Assert.Single(_trusted.View()).AskedAt);
    }

    [Fact]
    public void KeysMustBeP256()
    {
        using var big = ECDsa.Create(ECCurve.NamedCurves.nistP384);
        Assert.Throws<TrustedException>(() => _trusted.Trust(Mom, "x", "x", "x", PublicKey(big)));
        Assert.Throws<TrustedException>(() => _trusted.Trust(Mom, "x", "x", "x", "nonsense"));
        Assert.Throws<TrustedException>(() => _trusted.Trust(Mom, "", "x", "x", PublicKey(_key)));
    }
}
