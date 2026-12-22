using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Model.Entities;
using Microsoft.Extensions.Logging.Abstractions;
using Nitrate.Companion.Lines;
using Nitrate.Companion.Storage;
using Nitrate.Companion.TrackFixes;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>A title's pictures are read once, as it is added; the night takes only what was missed, never the older library.</summary>
public class PictureNightTests
{
    private readonly CompanionDb _db = new(":memory:");
    private readonly Dictionary<Guid, BaseItem> _items = new();
    private readonly Dictionary<Guid, List<MediaStream>> _streams = new();
    private readonly List<Guid> _looked = new();

    private Guid Film(string? subtitle, string path = "/not/there.mkv")
    {
        var film = new Movie { Id = Guid.NewGuid(), Name = "Film", Path = path, RunTimeTicks = TimeSpan.FromSeconds(4).Ticks };
        _items[film.Id] = film;
        _streams[film.Id] = new() { new() { Type = MediaStreamType.Video, Index = 0, Codec = "h264", Width = 320, Height = 180 } };
        if (subtitle != null)
        {
            _streams[film.Id].Add(new() { Type = MediaStreamType.Subtitle, Index = 1, Codec = subtitle, Language = "eng" });
        }

        return film.Id;
    }

    private PictureLines Pictures(TimeProvider? time = null)
    {
        var library = SmartCollectionTriggerTests.Fake.Of<ILibraryManager>(f => f.Answers["GetItemById"] = args => _items.GetValueOrDefault((Guid)args![0]!));
        var sources = SmartCollectionTriggerTests.Fake.Of<IMediaSourceManager>(f => f.Answers["GetMediaStreams"] = args =>
        {
            _looked.Add((Guid)args![0]!);
            return _streams[(Guid)args[0]!];
        });
        var text = SmartCollectionTriggerTests.Fake.Of<ISubtitleEncoder>(f => f.Answers["GetSubtitles"] = _ =>
            Task.FromResult<Stream>(new MemoryStream("1\n00:00:01,000 --> 00:00:02,000\nHello there.\n"u8.ToArray())));
        var lines = new LineIndexJob(new LineIndex(Path.Combine(Directory.CreateTempSubdirectory().FullName, "lines.db")), library, sources, text, NullLogger<LineIndexJob>.Instance, _db);
        return new PictureLines(_db, library, sources, lines, time ?? TimeProvider.System, NullLogger<PictureLines>.Instance, SmartCollectionTriggerTests.Fake.Of<IMediaEncoder>(f => f.Answers["EncoderPath"] = _ => "/not/ffmpeg"));
    }

    private int Due => _db.Records(PictureLines.DueKind, "server").Count;

    [Fact]
    public async Task TheNightLooksOnlyAtWhatWasAddedAndNotRead()
    {
        var pictures = Pictures();
        Film("subrip");
        await pictures.NightAsync(default);
        Assert.Empty(_looked);

        // Nothing to style in it, and one gone since: both let go. One whose file is away for now waits.
        var plain = Film(null);
        var gone = Guid.NewGuid();
        var away = Film("subrip");
        foreach (var id in new[] { plain, gone, away })
        {
            pictures.Arrived(id);
        }

        await pictures.NightAsync(default);
        Assert.Equal(away.ToString("N"), Assert.Single(_db.Records(PictureLines.DueKind, "server")).Key);
    }

    [Fact]
    public async Task AFileThatCannotBeReadIsNotTriedEveryNight()
    {
        var path = Path.GetTempFileName();
        var pictures = Pictures();
        var film = Film("subrip", path);
        pictures.Arrived(film);
        await pictures.ReadNewAsync(new[] { film }, default);
        Assert.Equal(0, Due);
        File.Delete(path);
    }

    [Fact]
    public async Task ABatchAddedIsHeldToItsTimeAndTheNightFinishesIt()
    {
        var path = Path.GetTempFileName();
        // Each look at the clock is an hour on: the first title is within the batch's time, the others are not.
        var hours = 0;
        var pictures = Pictures(time: new Clock(() => DateTimeOffset.UnixEpoch.AddHours(hours++)));
        var films = Enumerable.Range(0, 4).Select(_ => Film("subrip", path)).ToList();
        films.ForEach(pictures.Arrived);
        hours = 0;
        await pictures.ReadNewAsync(films, default);
        Assert.Equal(3, Due);
        await pictures.NightAsync(default);
        Assert.Equal(0, Due);
        File.Delete(path);
    }

    private sealed class Clock(Func<DateTimeOffset> now) : TimeProvider
    {
        public override DateTimeOffset GetUtcNow() => now();
    }
}
