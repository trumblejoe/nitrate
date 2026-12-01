package dev.nitrate.core.receiver

/** What a device on the home network is, for the model pickers. */
enum class DeviceKind(val label: String) {
    TV("TV"),
    RECEIVER("Receiver"),
    SOUNDBAR("Soundbar"),
}

/**
 * A TV, receiver or soundbar found on the home network, from the description it announces there
 * (UPnP): its brand ("LG"), its model number as the maker gives it ("OLED65C3PUA", "AVR-X3800H"),
 * the name it shows on the network, and where it is. Read only on the home network; nothing about
 * it leaves the house.
 */
data class NetworkDevice(val kind: DeviceKind, val brand: String, val model: String, val name: String, val host: String) {
    /** "LG OLED65C3PUA". */
    val label: String get() = if (model.startsWith(brand, ignoreCase = true)) model else "$brand $model"
}

/**
 * Finding TVs, receivers and soundbars on the home network: an SSDP search for media renderers
 * and DIAL screens (what TVs and receivers answer), then each one's description (maker, model name
 * and number, friendly name), sorted into TVs, receivers and soundbars by maker and model. Pure, so
 * every maker's description is tested.
 */
object NetworkDevices {
    /** What's searched for: media renderers (receivers, soundbars, most TVs) and DIAL screens (TVs). */
    val SEARCHES = listOf("urn:schemas-upnp-org:device:MediaRenderer:1", "urn:dial-multiscreen-org:service:dial:1")

    fun search(target: String): String = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\n\r\n"

    private val BRANDS = listOf(
        "Denon", "Marantz", "Yamaha", "Onkyo", "Pioneer", "Integra", "Anthem", "Arcam", "NAD", "Sonos",
        "Samsung", "LG", "Sony", "Vizio", "TCL", "Hisense", "Philips", "Panasonic", "Toshiba", "Sharp", "Insignia", "Bose", "Polk", "JBL",
    )
    private val GENERIC = setOf("SMART TV", "MEDIA RENDERER", "MEDIARENDERER", "WEBOS TV", "DIGITAL MEDIA RENDERER")
    private val RECEIVER_BRANDS = setOf("Denon", "Marantz", "Yamaha", "Onkyo", "Pioneer", "Integra", "Anthem", "Arcam", "NAD")
    private val TV_BRANDS = setOf("TCL", "Hisense", "Philips", "Panasonic", "Toshiba", "Sharp", "Insignia")
    private val SOUNDBAR_BRANDS = setOf("Bose", "Polk", "JBL")

    /** A device from its UPnP description at [host]; null when it isn't a TV, receiver or soundbar. */
    fun described(xml: String, host: String): NetworkDevice? {
        fun tag(name: String) = Regex("<$name>([^<]*)</$name>", RegexOption.IGNORE_CASE).find(xml)?.groupValues?.get(1)?.trim().orEmpty()
        val maker = tag("manufacturer")
        val modelName = tag("modelName")
        val modelNumber = tag("modelNumber")
        val friendly = tag("friendlyName")
        val brand = brandOf("$maker $modelName $friendly") ?: return null
        val model = modelOf(brand, modelName, modelNumber, friendly) ?: return null
        val kind = kindOf(brand, model) ?: return null
        return NetworkDevice(kind, brand, model, friendly.ifBlank { "$brand $model" }, host)
    }

    /** The brand named in a maker's words ("LG Electronics", "D&M Holdings" with a Denon model…). */
    fun brandOf(words: String): String? {
        val w = words.uppercase()
        if ("D&M" in w || "SOUND UNITED" in w) return if ("MARANTZ" in w) "Marantz" else "Denon"
        if ("TP VISION" in w) return "Philips"
        return BRANDS.firstOrNull { b -> Regex("(^|[^A-Z])${Regex.escape(b.uppercase())}([^A-Z]|$)").containsMatchIn(w) }
    }

    /**
     * The model to keep: the model name, unless it only names the kind ("LG TV", "Samsung TV",
     * "Media Renderer"), then the model number, then the model-like word in the friendly name
     * ("[LG] webOS TV OLED65C3PUA" → "OLED65C3PUA"); the brand taken off the front.
     */
    fun modelOf(brand: String, modelName: String, modelNumber: String, friendly: String): String? {
        fun modelLike(s: String) = s.length >= 4 && s.any { it.isDigit() } && s.any { it.isLetter() } && ' ' !in s.trim()
        fun bare(s: String) = s.trim().removePrefix(brand).removePrefix(brand.uppercase()).trim(' ', '-', '_')
        val name = bare(modelName)
        val number = bare(modelNumber)
        val generic = name.isEmpty() || name.uppercase().let { it in GENERIC || it.endsWith(" TV") || it == "TV" }
        return when {
            name.isNotEmpty() && name.split(' ').any(::modelLike) -> name.split(' ').first(::modelLike)
            number.isNotEmpty() && modelLike(number) -> number
            else -> friendly.split(' ', '[', ']', '(', ')').map { it.trim() }.lastOrNull(::modelLike) ?: name.takeIf { !generic }
        }
    }

    /** TV, receiver or soundbar, by brand and the maker's model numbering; null for anything else (a speaker, a stick). */
    fun kindOf(brand: String, model: String): DeviceKind? {
        val m = model.uppercase()
        return when {
            brand in RECEIVER_BRANDS -> if (m.startsWith("DHT") || m.startsWith("YAS") || m.startsWith("SR-B") || m.startsWith("HOME SOUND")) DeviceKind.SOUNDBAR else DeviceKind.RECEIVER
            brand in TV_BRANDS -> DeviceKind.TV
            brand in SOUNDBAR_BRANDS -> DeviceKind.SOUNDBAR
            brand == "Sonos" -> if (listOf("ARC", "BEAM", "RAY", "PLAYBAR", "PLAYBASE").any { it in m }) DeviceKind.SOUNDBAR else null
            brand == "Samsung" -> if (m.startsWith("HW-")) DeviceKind.SOUNDBAR else DeviceKind.TV
            brand == "LG" -> if (Regex("^S[A-Z]{0,2}\\d").containsMatchIn(m)) DeviceKind.SOUNDBAR else DeviceKind.TV
            brand == "Sony" -> when {
                m.startsWith("STR") -> DeviceKind.RECEIVER
                m.startsWith("HT-") || m.startsWith("HT") -> DeviceKind.SOUNDBAR
                else -> DeviceKind.TV
            }
            brand == "Vizio" -> if (m.startsWith("SB") || m.startsWith("SV")) DeviceKind.SOUNDBAR else DeviceKind.TV
            else -> null
        }
    }
}
