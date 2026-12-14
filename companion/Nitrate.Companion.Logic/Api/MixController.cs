using System.Net.Mime;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;
using Nitrate.Companion.Credits;

namespace Nitrate.Companion.Api;

/// <summary>How a title's dialogue sits in its mix (see <see cref="Nitrate.Companion.Mix.MixResult"/>).</summary>
/// <param name="TitleLufs">The whole title, integrated (LUFS).</param>
/// <param name="DialogueLufs">The voice while someone speaks (LUFS).</param>
/// <param name="SpreadDb">Between the quietest and loudest tenth of the conversations (dB).</param>
/// <param name="OthersLouder">Of the time someone speaks, the share when everything else is louder than the voice.</param>
/// <param name="VoiceDb">The voice's usual level while speaking (dB full scale), for Fuller dialogue.</param>
/// <param name="BodyDb">The voice's usual body (dB), for Fuller dialogue.</param>
/// <param name="ThinShare">Of the conversations, the share that is thin.</param>
/// <param name="SpeechFromSubtitles">Speech was found with the subtitle lines.</param>
/// <param name="Channels">The track's channels.</param>
/// <param name="Points">Every 30 seconds: [at ms, dialogue LUFS, others LUFS, body dB], null where too little was spoken.</param>
public record MixOut(double TitleLufs, double DialogueLufs, double SpreadDb, double OthersLouder, double VoiceDb, double BodyDb, double ThinShare, bool SpeechFromSubtitles, int Channels, IReadOnlyList<double?[]> Points);

/// <summary>Titles' mixes, measured once on the server for every device (with "Find scenes in the credits").</summary>
[ApiController]
[Authorize]
[Route("Nitrate/Mix")]
[Produces(MediaTypeNames.Application.Json)]
public class MixController : ControllerBase
{
    private readonly CreditScanJob _scanner;
    private readonly ILibraryManager _library;

    /// <summary>Initializes a new instance of the <see cref="MixController"/> class.</summary>
    public MixController(CreditScanJob scanner, ILibraryManager library)
    {
        _scanner = scanner;
        _library = library;
    }

    /// <summary>The title's mix; 404 when not measured yet for its current file, or too little was spoken to say.</summary>
    [HttpGet("{itemId}")]
    [ProducesResponseType(StatusCodes.Status200OK)]
    [ProducesResponseType(StatusCodes.Status404NotFound)]
    public ActionResult<MixOut> Get([FromRoute] Guid itemId)
    {
        var item = _library.GetItemById(itemId);
        if (item == null || _scanner.MixOf(item) is not { Sure: true } r)
        {
            return NotFound();
        }

        return Ok(new MixOut(r.TitleLufs, r.DialogueLufs, r.SpreadDb, r.OthersLouder, r.VoiceDb, r.BodyDb, r.ThinShare, r.SpeechFromSubtitles, r.Channels, r.Points));
    }
}
