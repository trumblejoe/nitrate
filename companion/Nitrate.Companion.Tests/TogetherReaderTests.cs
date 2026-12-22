using System.Diagnostics;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.IO;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.MediaEncoding;
using MediaBrowser.Controller.MediaSegments;
using MediaBrowser.Model.Entities;
using MediaBrowser.Model.IO;
using Microsoft.Extensions.Logging.Abstractions;
using Nitrate.Companion.Credits;
using Nitrate.Companion.Intros;
using Nitrate.Companion.Lines;
using Nitrate.Companion.Mix;
using Nitrate.Companion.Scanning;
using Nitrate.Companion.Storage;
using Nitrate.Companion.TrackFixes;
using Nitrate.Companion.Tracks;
using Xunit;

namespace Nitrate.Companion.Tests;

/// <summary>A file read once for everything gives what reading it for each part gives.</summary>
public sealed class TogetherReaderTests : IDisposable
{
    private readonly string _folder = Directory.CreateTempSubdirectory("together").FullName;

    public void Dispose() => Directory.Delete(_folder, recursive: true);

    [Fact]
    public void ThePacketListIsReadInItsOwnUnits()
    {
        var packets = TogetherReader.PacketList(
            new[] { "#software: x", "#tb 0: 1/1000", "#tb 1: 1/90000", "0,       1000,       1000,     2000,       12, 0x01", "1,      90000,     180000,        0,       34, 0x02", "nonsense" },
            new[] { 3, 5 });
        Assert.Equal(new LineIndexJob.SubtitlePacket(3, 1000, 2000, 12), Assert.Single(packets[3]));
        Assert.Equal(new LineIndexJob.SubtitlePacket(5, 2000, null, 34), Assert.Single(packets[5]));
    }

    [Fact]
    public void OnlyWhatIsWantedIsAskedOfFfmpeg()
    {
        var mixOnly = TogetherReader.Arguments("/f.mkv", new(Array.Empty<(int, string, string, string)>(), Array.Empty<(int, int)>(), 6, false, false), "/t");
        Assert.DoesNotContain("-filter_complex", mixOnly);
        Assert.Equal(1, mixOnly.Count(a => a == "-map"));
        Assert.Equal(("sup", "copy", "sup"), TogetherReader.CopyOf("PGSSUB"));
        Assert.Equal(("srt", "srt", "srt"), TogetherReader.CopyOf("mov_text"));
        Assert.Equal(("mks", "copy", "matroska"), TogetherReader.CopyOf("dvdsub"));
    }

    /// <summary>One server: its records, jobs and an ffmpeg that notes each run.</summary>
    private sealed class Server
    {
        public Server(string folder, string name, IReadOnlyList<Episode> episodes, IReadOnlyList<MediaStream> streams, bool together, string encoder = "ffmpeg")
        {
            Folder = Directory.CreateDirectory(Path.Combine(folder, name)).FullName;
            Runs = Path.Combine(Folder, "runs");
            var ffmpeg = Tool(encoder);
            var ffprobe = Tool("ffprobe");
            var library = SmartCollectionTriggerTests.Fake.Of<ILibraryManager>(f =>
            {
                f.Answers["GetItemById"] = args => episodes.FirstOrDefault(e => e.Id == (Guid)args![0]!);
                f.Answers["GetItemList"] = _ => episodes.Cast<BaseItem>().ToList();
                f.Answers["GetLibraryOptions"] = _ => new MediaBrowser.Model.Configuration.LibraryOptions();
            });
            var sources = SmartCollectionTriggerTests.Fake.Of<IMediaSourceManager>(f => f.Answers["GetMediaStreams"] = _ => streams);
            var media = SmartCollectionTriggerTests.Fake.Of<IMediaEncoder>(f =>
            {
                f.Answers["EncoderPath"] = _ => ffmpeg;
                f.Answers["ProbePath"] = _ => ffprobe;
            });
            var paths = SmartCollectionTriggerTests.Fake.Of<IPathManager>(f => f.Answers["GetSubtitlePath"] = args => Copy((string)args![0]!, (int)args[1]!, (string)args[2]!));
            // Jellyfin's own extraction: a read of the file, its copy left out here.
            var text = SmartCollectionTriggerTests.Fake.Of<ISubtitleEncoder>(f => f.Answers["GetSubtitles"] = _ =>
            {
                File.AppendAllText(Runs, "jellyfin\n");
                return Task.FromResult<Stream>(new MemoryStream(File.ReadAllBytes(Path.Combine(folder, "s.srt"))));
            });
            var files = SmartCollectionTriggerTests.Fake.Of<IFileSystem>(f => f.Answers["GetFileInfo"] = args =>
            {
                var info = new FileInfo((string)args![0]!);
                return new FileSystemMetadata { Exists = info.Exists, Length = info.Length, LastWriteTimeUtc = info.LastWriteTimeUtc };
            });
            var index = new LineIndex(Path.Combine(Folder, "lines.db"));
            Lines = new LineIndexJob(index, library, sources, text, NullLogger<LineIndexJob>.Instance, Db, paths, Facts = new TrackFactsStore(Db), media);
            var segments = SmartCollectionTriggerTests.Fake.Of<IMediaSegmentManager>(f => f.Answers["RunSegmentPluginProviders"] = _ => Task.CompletedTask);
            Intros = new IntroScanJob(Prints = new IntroStore(Db), library, media, segments, NullLogger<IntroScanJob>.Instance, Db);
            Credits = new CreditScanJob(new CreditStore(Db), library, media, segments, index, NullLogger<CreditScanJob>.Instance, Db, new Nitrate.Companion.Bars.BarStore(Db), Mix = new MixStore(Db));
            Pictures = new PictureLines(Db, library, sources, Lines, TimeProvider.System, NullLogger<PictureLines>.Instance, media);
            foreach (var e in episodes)
            {
                Pictures.Arrived(e.Id);
            }

            if (together)
            {
                var folders = SmartCollectionTriggerTests.Fake.Of<IApplicationPaths>(f => f.Answers["CachePath"] = _ => Path.Combine(Folder, "cache"));
                Together = new TogetherReader(library, sources, media, paths, files, folders, Lines, Intros, Credits, Pictures, Db, NullLogger<TogetherReader>.Instance);
            }
        }

        public string Folder { get; }

        public string Runs { get; }

        public CompanionDb Db { get; } = new(":memory:");

        public LineIndexJob Lines { get; }

        public IntroScanJob Intros { get; }

        public CreditScanJob Credits { get; }

        public PictureLines Pictures { get; }

        public TrackFactsStore Facts { get; }

        public IntroStore Prints { get; }

        public MixStore Mix { get; }

        public TogetherReader? Together { get; }

        public int Reads => File.Exists(Runs) ? File.ReadAllLines(Runs).Length : 0;

        public string Copy(string id, int stream, string extension) => Path.Combine(Folder, "subtitles", id, stream + extension);

        private string Tool(string name)
        {
            var path = Path.Combine(Folder, name + ".sh");
            File.WriteAllText(path, $"#!/bin/sh\necho {name} >> '{Runs}'\nexec {name} \"$@\"\n");
            if (!OperatingSystem.IsWindows())
            {
                File.SetUnixFileMode(path, UnixFileMode.UserRead | UnixFileMode.UserWrite | UnixFileMode.UserExecute);
            }

            return path;
        }
    }

    private static bool Ffmpeg(params string[] args)
    {
        try
        {
            using var p = Process.Start(new ProcessStartInfo("ffmpeg", new[] { "-v", "error", "-nostdin", "-y" }.Concat(args)))!;
            p.WaitForExit();
            return p.ExitCode == 0;
        }
        catch (System.ComponentModel.Win32Exception)
        {
            return false;
        }
    }

    private (List<Episode> Episodes, List<MediaStream> Streams)? Season(string second = "smptebars")
    {
        var srt = Path.Combine(_folder, "s.srt");
        File.WriteAllText(srt, "1\n00:00:02,000 --> 00:00:05,000\nHello there.\n\n2\n00:00:12,000 --> 00:00:15,000\nGoodbye.\n");
        var file = Path.Combine(_folder, "e.mkv");
        // No ffmpeg here: nothing to try it with.
        if (OperatingSystem.IsWindows() || !Ffmpeg("-version"))
        {
            return null;
        }

        // Two scenes, a second between keyframes, a 5.1 and a stereo track, two subtitle tracks.
        Assert.True(Ffmpeg(
            "-f", "lavfi", "-i", "testsrc2=s=320x180:r=24:d=10", "-f", "lavfi", "-i", second + "=s=320x180:r=24:d=10",
            "-f", "lavfi", "-i", "anoisesrc=d=20:r=48000:seed=5:a=0.3", "-i", srt,
            "-filter_complex", "[0][1]concat=n=2[v]", "-map", "[v]", "-map", "2", "-map", "2", "-map", "3", "-map", "3",
            "-c:v", "mpeg4", "-g", "24", "-c:a", "ac3", "-ac:a:0", "6", "-ac:a:1", "2", "-c:s", "srt", file));
        var streams = new List<MediaStream>
        {
            new() { Type = MediaStreamType.Video, Index = 0, Codec = "mpeg4", Width = 320, Height = 180 },
            new() { Type = MediaStreamType.Audio, Index = 1, Codec = "ac3", Channels = 6 },
            new() { Type = MediaStreamType.Audio, Index = 2, Codec = "ac3", Channels = 2 },
            new() { Type = MediaStreamType.Subtitle, Index = 3, Codec = "subrip", Language = "eng", SupportsExternalStream = true },
            // Measured by its packets as a picture track is (ffmpeg can't make one).
            new() { Type = MediaStreamType.Subtitle, Index = 4, Codec = "dvb_subtitle", Language = "eng" },
        };
        var series = Guid.NewGuid();
        var episodes = Enumerable.Range(1, 2).Select(n => new Episode
        {
            Id = Guid.NewGuid(), Name = "E" + n, SeriesName = "Show", SeriesId = series, ParentIndexNumber = 1, IndexNumber = n, Path = file,
            RunTimeTicks = TimeSpan.FromMinutes(12).Ticks, DateModified = File.GetLastWriteTimeUtc(file),
        }).ToList();
        return (episodes, streams);
    }

    [Fact]
    public async Task OneReadFindsWhatReadingForEachPartFinds()
    {
        if (Season() is not var (episodes, streams))
        {
            return;
        }

        var ids = episodes.Select(e => e.Id).ToList();
        var once = new Server(_folder, "once", episodes, streams, together: true);
        await once.Together!.ReadNewAsync(ids, default);
        Assert.Equal(2, once.Reads);

        var apart = new Server(_folder, "apart", episodes, streams, together: false);
        await apart.Lines.ReadNewAsync(ids, default);
        await apart.Intros.ReadNewAsync(ids, default);
        await apart.Pictures.ReadNewAsync(ids, default);
        foreach (var e in episodes)
        {
            apart.Credits.KeepMix(e, (await MixReader.ReadAsync("ffmpeg", e.Path, 6, default))!);
            var version = IntroScanJob.VersionOf(e);
            Assert.NotNull(once.Prints.Print(e.Id, version));
            Assert.Equal(apart.Prints.Print(e.Id, version), once.Prints.Print(e.Id, version));
            Assert.NotNull(once.Prints.Print(e.Id, version, whole: true));
            Assert.Equal(apart.Mix.Get(e.Id)! with { Checked = default }, once.Mix.Get(e.Id)! with { Checked = default });
            Assert.Equal(2, once.Facts.Get(e.Id)!.Subtitles.Count);
            Assert.Equal(apart.Facts.Get(e.Id)!.Subtitles, once.Facts.Get(e.Id)!.Subtitles);
            var (_, low, cuts) = once.Pictures.Kept(e.Id, 3);
            Assert.Equal(apart.Pictures.Kept(e.Id, 3).Low, low);
            Assert.InRange(Assert.Single(cuts!), 9_990, 10_010);
            Assert.Equal(apart.Pictures.Kept(e.Id, 3).Cuts, cuts);

            // Jellyfin's copy, marked with the file it came from so it is taken for its own.
            var copy = once.Copy(e.Id.ToString("N"), 3, ".srt");
            Assert.Contains("Goodbye.", File.ReadAllText(copy), StringComparison.Ordinal);
            Assert.Equal($"{new FileInfo(e.Path).Length}:{File.GetLastWriteTimeUtc(e.Path).Ticks}", File.ReadAllText(copy + ".meta"));
        }

        Assert.Equal(apart.Prints.Print(ids[0], IntroScanJob.VersionOf(episodes[0]), whole: true), once.Prints.Print(ids[0], IntroScanJob.VersionOf(episodes[0]), whole: true));
        Assert.True(apart.Reads > 8, $"{apart.Reads} reads one by one");

        // The tasks after it find their parts done, and nothing is left in the work folder.
        await once.Lines.ReadNewAsync(ids, default);
        await once.Intros.ReadNewAsync(ids, default);
        await once.Pictures.ReadNewAsync(ids, default);
        Assert.Equal(2, once.Reads);
        Assert.Empty(Directory.GetDirectories(Path.Combine(once.Folder, "cache", "nitrate-companion", "together")));
    }

    [Fact]
    public async Task TheNightReadsOnceTooWhicheverTaskComesFirst()
    {
        if (Season() is not var (episodes, streams))
        {
            return;
        }

        var server = new Server(_folder, "night", episodes, streams, together: true);
        await server.Intros.ExecuteAsync(new Progress<double>(), default);
        await server.Lines.ExecuteAsync(new Progress<double>(), default);
        await server.Pictures.NightAsync(default);
        Assert.Equal(2, server.Reads);
        Assert.All(episodes, e => Assert.False(server.Pictures.IsNew(e.Id)));
        Assert.All(episodes, e => Assert.NotNull(server.Mix.Get(e.Id)));
    }

    [Fact]
    public async Task ATitleWithoutASingleCutIsReadToo()
    {
        if (Season(second: "testsrc2") is not var (episodes, streams))
        {
            return;
        }

        var server = new Server(_folder, "still", episodes, streams, together: true);
        await server.Together!.ReadNewAsync(new[] { episodes[0].Id }, default);
        Assert.Equal(1, server.Reads);
        Assert.Empty(server.Pictures.Kept(episodes[0].Id, 3).Cuts!);
        Assert.NotNull(server.Mix.Get(episodes[0].Id));
    }

    [Fact]
    public async Task WhatCannotBeReadTogetherIsReadPartByPart()
    {
        if (Season() is not var (episodes, streams))
        {
            return;
        }

        // A track the file hasn't got fails the read together.
        streams.Add(new() { Type = MediaStreamType.Subtitle, Index = 5, Codec = "subrip", Language = "deu", SupportsExternalStream = true });
        var ids = episodes.Take(1).Select(e => e.Id).ToList();
        var server = new Server(_folder, "bad", episodes, streams, together: true);
        await server.Together!.ReadNewAsync(ids, default);
        Assert.Equal(1, server.Reads);
        Assert.Null(server.Mix.Get(ids[0]));
        await server.Lines.ReadNewAsync(ids, default);
        await server.Pictures.ReadNewAsync(ids, default);
        Assert.NotNull(server.Facts.Get(ids[0]));
        Assert.Single(server.Pictures.Kept(ids[0], 3).Cuts!);
    }

    [Fact]
    public async Task AReadStoppedForSomeoneWatchingKeepsNothingAndIsNoFailure()
    {
        if (Season() is not var (episodes, streams))
        {
            return;
        }

        var ids = episodes.Take(1).Select(e => e.Id).ToList();
        var server = new Server(_folder, "stopped", episodes, streams, together: true);
        using (var stop = new CancellationTokenSource(30))
        {
            await Assert.ThrowsAnyAsync<Exception>(() => server.Together!.ReadNewAsync(ids, stop.Token));
        }

        Assert.Null(server.Mix.Get(ids[0]));
        Assert.Null(server.Pictures.Kept(ids[0], 3).Cuts);
        await server.Together!.ReadNewAsync(ids, default);
        Assert.NotNull(server.Mix.Get(ids[0]));
    }
}
