using MediaBrowser.Controller.Entities;
using MediaBrowser.Model.Entities;

namespace Nitrate.Companion.Clips;

/// <summary>
/// The one check every clip passes before it's made (openings and moments alike): its frames, every
/// two seconds (<see cref="FrameLooker.LookThroughAsync"/>), then the bracketed cues of its subtitles
/// for the deaf and hard of hearing in its time (<see cref="SdhCues"/>), when it has a text track.
/// </summary>
public static class ClipCheck
{
    /// <summary>Checks [item]'s [path] from [startMs] to [endMs].</summary>
    public static async Task<ClipLook> CheckAsync(FrameLooker looker, BaseItem item, string path, long startMs, long endMs, bool hdr, Func<bool> playing, CancellationToken token)
    {
        var look = await looker.LookThroughAsync(path, startMs, endMs, hdr, playing, token).ConfigureAwait(false);
        if (look.Paused || look.KeptOut || look.Problem != null || looker.Ffmpeg is not { } ffmpeg)
        {
            return look;
        }

        if (CuesOf(item) is { } track)
        {
            string? text;
            using (await Nitrate.Companion.Scanning.FileReading.Gate.EnterAsync(token).ConfigureAwait(false))
            {
                text = await SdhCues.ReadAsync(ffmpeg, SdhCues.Arguments(track.Path ?? path, track.IsExternal ? 0 : track.Index, track.IsExternal, startMs, endMs), token).ConfigureAwait(false);
            }

            if (text != null && SdhCues.FirstCue(text) is { } cue)
            {
                return look with { KeptOut = true, Calm = false, Why = cue };
            }
        }

        return look;
    }

    /// <summary>The text subtitle track whose cues say most: one for the deaf and hard of hearing, else the default, else the first.</summary>
    public static MediaStream? CuesOf(BaseItem item)
    {
        var text = item.GetMediaStreams()
            .Where(s => s.Type == MediaStreamType.Subtitle && s.IsTextSubtitleStream && (!s.IsExternal || File.Exists(s.Path)))
            .ToList();
        return text.FirstOrDefault(s => s.IsHearingImpaired || (s.Title ?? string.Empty).Contains("SDH", StringComparison.OrdinalIgnoreCase))
            ?? text.FirstOrDefault(s => s.IsDefault)
            ?? text.FirstOrDefault();
    }
}
