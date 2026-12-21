package dev.nitrate.core.playback

import dev.nitrate.core.receiver.NetworkDevice
import dev.nitrate.core.receiver.NetworkDevices
import dev.nitrate.core.receiver.ReceiverBrand

/**
 * The receiver or soundbar on each sound output, and the TV: a brand (chosen from a short list, or
 * found from the HDMI name, the networked receiver or the model) and, optionally, a model for
 * reports. The brand is what the wiring guide names its menus by. Nothing is recorded about what a
 * model can do: the HDMI report, the Checkup and real plays say that of the actual setup.
 */
object Equipment {
    /** Stored for a brand that isn't listed: the guide then stays general instead of guessing. */
    const val OTHER = "Other"

    /** The longest model kept. */
    const val MAX_LENGTH = 60

    val RECEIVERS = listOf(
        "Denon", "Marantz", "Yamaha", "Onkyo", "Pioneer", "Integra", "Sony", "Samsung", "LG", "Sonos", "Bose",
        "Anthem", "Arcam", "NAD", "JBL", "Polk", "Vizio",
    )
    val TVS = listOf("LG", "Samsung", "Sony", "TCL", "Hisense", "Toshiba", "Insignia", "Philips", "Panasonic", "Sharp", "Vizio")

    /** How each maker numbers its models, for a model given without its brand. */
    private val RECEIVER_NUMBERS = listOf(
        "Denon" to "AVR-?[SXA]\\d|AVC-|DHT-",
        "Marantz" to "SR[5-8]\\d{3}|NR1\\d{3}|CINEMA \\d",
        "Yamaha" to "RX-[VAS]|TSR-|YAS-|SR-[BCX]\\d",
        "Onkyo" to "TX-(NR|RZ|SR)",
        "Pioneer" to "VS[XA]-",
        "Integra" to "(DRX|DTR)-",
        "Sony" to "STR-|HT-[A-Z]",
        "Samsung" to "HW-",
    ).map { (brand, start) -> brand to Regex("(^|[^A-Z0-9])($start)") }
    private val TV_NUMBERS = listOf(
        // Before LG: "55OLED806" is Philips', "OLED55C3" LG's.
        "Philips" to "(\\d{2})?OLED\\d{3}",
        "LG" to "OLED ?\\d{0,2}[A-Z][\\dX]|(\\d{2})?(NANO|QNED)",
        "Samsung" to "(QN|UN|QE|UE)\\d{2}",
        "Sony" to "BRAVIA|(XR|KD|XBR)-\\d{2}",
        "Toshiba" to "\\d{2}LF\\d",
        "Insignia" to "NS-\\d{2}",
        "Hisense" to "VIDAA",
    ).map { (brand, start) -> brand to Regex("(^|[^A-Z0-9])($start)") }

    /** The brand [words] name ("DENON-AVR", "LG TV SSCR2") or number a model like ("AVR-S540BT", "OLED65C3PUA"); null when they don't say. */
    fun brandOf(words: String?, tv: Boolean): String? {
        val w = words?.trim()?.uppercase().orEmpty()
        if (w.isEmpty()) return null
        return NetworkDevices.brandOf(w)?.takeIf { it in if (tv) TVS else RECEIVERS }
            ?: (if (tv) TV_NUMBERS else RECEIVER_NUMBERS).firstOrNull { it.second.containsMatchIn(w) }?.first
    }

    /** Whether an HDMI [name] is the receiver's or soundbar's rather than the TV's. */
    private fun receivers(name: String, settings: PlaybackSettings) =
        WiringDetect.receiverName(name) || settings.wiringNow?.wiring == Wiring.RECEIVER_THEN_TV

    /**
     * The receiver's brand without the user's choice: from its model, the receiver linked on the
     * network, or the HDMI name of the output when it's a receiver's (never a TV's).
     */
    fun foundReceiver(settings: PlaybackSettings, output: SoundOutput): String? = foundReceiver(settings, output.key, output.name)

    private fun foundReceiver(settings: PlaybackSettings, key: String?, name: String?): String? =
        brandOf(settings.receiverModels[key], tv = false)
            ?: settings.receiver?.let { link ->
                brandOf("${link.model} ${link.name}", tv = false) ?: when (link.brand) {
                    ReceiverBrand.DENON -> "Denon"
                    ReceiverBrand.YAMAHA -> "Yamaha"
                    ReceiverBrand.ONKYO -> "Onkyo"
                }
            }
            ?: name?.takeIf { receivers(it, settings) }?.let { brandOf(it, tv = false) }

    /** The brand of the receiver on the output named [outputName], for the wiring guide: chosen, else found; another output's when this one has none. */
    fun receiverBrand(settings: PlaybackSettings, outputName: String?): String? {
        val keys = (settings.receiverBrands.keys + settings.receiverModels.keys)
            .sortedByDescending { !outputName.isNullOrBlank() && it.endsWith(":${outputName.trim()}") }
        return keys.firstNotNullOfOrNull { settings.receiverBrands[it] ?: brandOf(settings.receiverModels[it], tv = false) }
            ?: foundReceiver(settings, null, outputName)
    }

    /** The TV's brand without the user's choice: from its model, or an HDMI name that is the TV's (never the receiver's in front of it). */
    fun foundTv(settings: PlaybackSettings, outputName: String?): String? =
        brandOf(settings.tvModel, tv = true)
            ?: listOfNotNull(settings.wiringFound?.name, outputName, settings.hdmi?.label)
                .filterNot { receivers(it, settings) }.firstNotNullOfOrNull { brandOf(it, tv = true) }

    /** The TV's brand, chosen, else found. */
    fun tvBrand(settings: PlaybackSettings, outputName: String?): String? = settings.tvBrand.ifBlank { null } ?: foundTv(settings, outputName)

    /** A typed model tidied: spaces evened, at most [MAX_LENGTH]. */
    fun tidy(model: String): String = model.trim().split(Regex("\\s+")).joinToString(" ").take(MAX_LENGTH)

    /** "Denon AVR-X3800H", from whichever of the two is known; empty when neither is. */
    fun label(brand: String?, model: String?): String {
        val b = brand?.takeIf { it != OTHER }.orEmpty()
        val m = model.orEmpty()
        return if (m.startsWith(b, ignoreCase = true)) m else "$b $m".trim()
    }

    /** The receiver chosen for output [key], in one line for reports; empty when nothing was said. */
    fun receiverLabel(settings: PlaybackSettings, key: String): String = label(settings.receiverBrands[key], settings.receiverModels[key])

    /** The TV chosen, in one line for reports; empty when nothing was said. */
    fun tvLabel(settings: PlaybackSettings): String = label(settings.tvBrand, settings.tvModel)

    /** Whether a model is plainly another brand's than [brand]. */
    private fun clash(brand: String?, model: String?, tv: Boolean): Boolean =
        !brand.isNullOrBlank() && brandOf(model, tv).let { it != null && it != brand }

    /** [settings] with [brand] chosen for output [key] (null: as found); a model that is another brand's goes. */
    fun withReceiverBrand(settings: PlaybackSettings, key: String, brand: String?): PlaybackSettings = settings.copy(
        receiverBrands = if (brand.isNullOrBlank()) settings.receiverBrands - key else settings.receiverBrands + (key to brand),
        receiverModels = if (clash(brand, settings.receiverModels[key], tv = false)) settings.receiverModels - key else settings.receiverModels,
    )

    /** [settings] with [model] for output [key] (blank: none); a chosen brand the model plainly isn't goes back to found. */
    fun withReceiverModel(settings: PlaybackSettings, key: String, model: String): PlaybackSettings {
        val tidy = tidy(model)
        return settings.copy(
            receiverModels = if (tidy.isEmpty()) settings.receiverModels - key else settings.receiverModels + (key to tidy),
            receiverBrands = if (clash(settings.receiverBrands[key], tidy, tv = false)) settings.receiverBrands - key else settings.receiverBrands,
        )
    }

    /** [settings] with the receiver or soundbar found on the network as output [key]'s: its brand and full model number. */
    fun withReceiver(settings: PlaybackSettings, key: String, device: NetworkDevice): PlaybackSettings = settings.copy(
        receiverBrands = settings.receiverBrands + (key to device.brand),
        receiverModels = settings.receiverModels + (key to tidy(device.model)),
    )

    /** [settings] with the TV's [brand] (null: as found); a model that is another brand's goes. */
    fun withTvBrand(settings: PlaybackSettings, brand: String?): PlaybackSettings = settings.copy(
        tvBrand = brand.orEmpty(),
        tvModel = if (clash(brand, settings.tvModel, tv = true)) "" else settings.tvModel,
    )

    /** [settings] with the TV's [model] (blank: none); a chosen brand the model plainly isn't goes back to found. */
    fun withTvModel(settings: PlaybackSettings, model: String): PlaybackSettings {
        val tidy = tidy(model)
        return settings.copy(tvModel = tidy, tvBrand = if (clash(settings.tvBrand, tidy, tv = true)) "" else settings.tvBrand)
    }

    /** [settings] with the TV found on the network: its brand and full model number. */
    fun withTv(settings: PlaybackSettings, device: NetworkDevice): PlaybackSettings = settings.copy(tvBrand = device.brand, tvModel = tidy(device.model))
}
