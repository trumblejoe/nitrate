using Nitrate.Companion.Storage;
using Xunit;

namespace Nitrate.Companion.Tests;

public class RetiredClipsTests
{
    [Fact]
    public void TheRetiredClipsFilesModelsAndRecordsGoAndEverythingElseStays()
    {
        var folder = Path.Combine(Path.GetTempPath(), "nitrate-retired-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(Path.Combine(folder, "openings"));
        Directory.CreateDirectory(Path.Combine(folder, "moments", "later"));
        Directory.CreateDirectory(Path.Combine(folder, "models"));
        File.WriteAllBytes(Path.Combine(folder, "openings", "a.mp4"), new byte[100]);
        File.WriteAllBytes(Path.Combine(folder, "moments", "later", "b.mp4"), new byte[50]);
        File.WriteAllBytes(Path.Combine(folder, "models", "birefnet-lite.onnx"), new byte[10]);
        File.WriteAllBytes(Path.Combine(folder, "models", "ggml-tiny.bin"), new byte[10]);
        using var db = new CompanionDb(":memory:");
        var title = Guid.NewGuid();
        db.PutResult("openings", title, new { Status = "ready" });
        db.PutResult("intros", title, new { Start = 1 });
        db.PutPair("clipsoff", title.ToString("N"), "1");
        db.PutPair("settings", "overnight", "{}");
        db.PutPair("settings", "chat", "{}");
        try
        {
            Assert.Equal(160, RetiredClips.Forget(db, folder));
            Assert.False(Directory.Exists(Path.Combine(folder, "openings")));
            Assert.False(Directory.Exists(Path.Combine(folder, "moments")));
            Assert.False(File.Exists(Path.Combine(folder, "models", "birefnet-lite.onnx")));
            Assert.True(File.Exists(Path.Combine(folder, "models", "ggml-tiny.bin")));
            Assert.Empty(db.Results<object>("openings"));
            Assert.Single(db.Results<object>("intros"));
            Assert.Null(db.Pair("clipsoff", title.ToString("N")));
            Assert.Null(db.Pair("settings", "overnight"));
            Assert.Equal("{}", db.Pair("settings", "chat"));

            // Nothing left the second time.
            Assert.Equal(0, RetiredClips.Forget(db, folder));
        }
        finally
        {
            Directory.Delete(folder, true);
        }
    }
}
