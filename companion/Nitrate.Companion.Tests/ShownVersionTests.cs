using Nitrate.Companion.Updates;
using Xunit;

namespace Nitrate.Companion.Tests;

public class ShownVersionTests
{
    private static readonly Version Shell = new(0, 1, 0, 380);
    private static readonly Version Logic = new(0, 1, 0, 412);

    [Fact]
    public void TheLogicsVersionIsShownOnceItIsThePluginsOrNewer()
    {
        Assert.Equal(Logic, ShownVersion.For(Shell, Logic, false));
        Assert.Equal(Shell, ShownVersion.For(Shell, Shell, false));
        Assert.Equal(Logic, ShownVersion.For(Logic, Shell, false)); // older logic: the plugin's
        Assert.Equal(Shell, ShownVersion.For(Shell, null, false)); // no logic running
        Assert.Equal(Shell, ShownVersion.For(Shell, Logic, true)); // a newer plugin waits for a restart
    }

    [Fact]
    public void TheDescriptionSaysBothVersionsAndTheLastCheck()
    {
        Assert.Equal("Chat. Running now: plugin 0.1.0.380, logic 0.1.0.412.", ShownVersion.Describe("Chat.", Shell, "0.1.0.412", null, null));
        Assert.Contains("with no logic", ShownVersion.Describe("Chat.", Shell, null, null, null));
        Assert.EndsWith("server time): Up to date.", ShownVersion.Describe("Chat.", Shell, "0.1.0.412", DateTimeOffset.UtcNow, "Up to date."));
    }

    [Fact]
    public void RequestsAboutTheShownVersionReachThePlugin()
    {
        var id = Plugin.PluginId;
        string? Real(string path, params Version[] installed) => ShownVersion.RealPath(path, Shell, Logic, installed.Length == 0 ? [Shell] : installed);

        Assert.Equal($"/Plugins/{id:N}/0.1.0.380/Disable", Real($"/Plugins/{id:N}/0.1.0.412/Disable"));
        Assert.Equal($"/jellyfin/plugins/{id}/0.1.0.380", Real($"/jellyfin/plugins/{id}/0.1.0.412"));
        Assert.Null(Real($"/Plugins/{id}/0.1.0.380/Disable")); // already the plugin's own
        Assert.Null(Real($"/Plugins/{id}/0.1.0.412", Shell, Logic)); // a copy really has that version
        Assert.Null(Real($"/Plugins/{Guid.NewGuid()}/0.1.0.412/Disable")); // another plugin
        Assert.Null(Real($"/Plugins/{id}/Configuration"));
        Assert.Null(Real($"/Plugins/{id}"));
    }
}
