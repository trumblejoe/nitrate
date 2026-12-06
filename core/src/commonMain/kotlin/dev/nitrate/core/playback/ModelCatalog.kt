package dev.nitrate.core.playback

/**
 * The receiver, soundbar and TV models Nitrate offers to choose from (Picture & Sound → Receiver
 * model and TV model), built in so the pickers work on every app with or without the Companion.
 * Not complete: any model can be typed in, and new ones go here. Each brand lists the words its
 * HDMI devices put in their names ("DENON", "[TV] SAMSUNG"), so the brand a device names comes
 * first.
 */
object ModelCatalog {
    /** A brand, the words its HDMI devices' names carry, and its models. */
    private class Brand(val name: String, val hdmi: List<String>, val models: List<String>)

    /**
     * The models to choose from: receivers and soundbars, or with [tvs] TVs. The brands whose HDMI
     * words appear in [hdmiName] come first, flagged [ModelBrand.matches]; the rest keep their order.
     */
    fun brands(hdmiName: String, tvs: Boolean = false): List<ModelBrand> {
        val upper = hdmiName.trim().uppercase()
        return (if (tvs) TVS else RECEIVERS)
            .map { b -> ModelBrand(b.name, b.models, upper.isNotEmpty() && b.hdmi.any { it.isNotEmpty() && it.uppercase() in upper }) }
            .sortedByDescending { it.matches }
    }

    /** Receivers and soundbars. */
    private val RECEIVERS = listOf(
        Brand(
            "Denon", listOf("DENON"),
            listOf(
                "AVR-S540BT", "AVR-S550BT", "AVR-S640H", "AVR-S650H", "AVR-S660H", "AVR-S740H", "AVR-S750H",
                "AVR-S760H", "AVR-S940H", "AVR-S950H", "AVR-S960H", "AVR-S970H", "AVR-X1500H", "AVR-X1600H",
                "AVR-X1700H", "AVR-X1800H", "AVR-X2500H", "AVR-X2600H", "AVR-X2700H", "AVR-X2800H", "AVR-X3500H",
                "AVR-X3600H", "AVR-X3700H", "AVR-X3800H", "AVR-X4500H", "AVR-X4700H", "AVR-X4800H", "AVR-X6500H",
                "AVR-X6700H", "AVR-X8500H", "AVR-X8500HA", "AVR-A1H", "AVR-A10H", "AVC-X3800H", "AVC-X4800H",
                "AVC-X6800H", "AVC-A1H", "AVC-A10H", "DHT-S216", "DHT-S217", "DHT-S416", "DHT-S517",
                "Home Sound Bar 550",
            ),
        ),
        Brand(
            "Marantz", listOf("MARANTZ"),
            listOf(
                "NR1510", "NR1608", "NR1609", "NR1710", "NR1711", "SR5013", "SR5014", "SR5015", "SR6013", "SR6014",
                "SR6015", "SR7013", "SR7015", "SR8015", "Cinema 30", "Cinema 40", "Cinema 50", "Cinema 60",
                "Cinema 70s", "AV 10", "AV7706", "AV8805A",
            ),
        ),
        Brand(
            "Yamaha", listOf("YAMAHA", "RX-", "TSR-"),
            listOf(
                "RX-V385", "RX-V485", "RX-V585", "RX-V685", "RX-V785", "RX-V4A", "RX-V6A", "RX-A2A", "RX-A4A",
                "RX-A6A", "RX-A8A", "RX-A1080", "RX-A2080", "RX-A3080", "TSR-400", "TSR-700", "CX-A5200", "SR-B20A",
                "SR-B30A", "SR-B40A", "SR-X40A", "SR-X50A", "YAS-209", "YAS-109",
            ),
        ),
        Brand(
            "Onkyo", listOf("ONKYO", "TX-"),
            listOf(
                "TX-SR393", "TX-SR494", "TX-NR595", "TX-NR696", "TX-NR6100", "TX-NR7100", "TX-RZ50", "TX-RZ70",
                "TX-RZ740", "TX-RZ840", "TX-RZ1100",
            ),
        ),
        Brand(
            "Pioneer", listOf("PIONEER", "VSX"),
            listOf(
                "VSX-534", "VSX-834", "VSX-934", "VSX-935", "VSX-LX104", "VSX-LX304", "VSX-LX305", "VSX-LX505",
                "VSA-LX805",
            ),
        ),
        Brand(
            "Integra", listOf("INTEGRA", "DRX-"),
            listOf(
                "DRX-3.4", "DRX-5.4", "DRX-7.4", "DRX-8.4", "DTR-40.7", "DTR-50.7", "DTR-60.7", "DTR-70.7",
            ),
        ),
        Brand(
            "Sony", listOf("SONY", "STR-", "HT-"),
            listOf(
                "STR-DH190", "STR-DH590", "STR-DH790", "STR-DN1080", "STR-AN1000", "STR-AZ1000ES", "STR-AZ3000ES",
                "STR-AZ5000ES", "HT-A3000", "HT-A5000", "HT-A7000", "HT-A9", "HT-S2000", "HT-S400",
                "Bravia Theater Bar 8", "Bravia Theater Bar 9", "Bravia Theater Quad",
            ),
        ),
        Brand(
            "Anthem", listOf("ANTHEM"),
            listOf(
                "MRX 520", "MRX 540", "MRX 720", "MRX 740", "MRX 1120", "MRX 1140", "AVM 70", "AVM 90",
            ),
        ),
        Brand(
            "Arcam", listOf("ARCAM"),
            listOf(
                "AVR5", "AVR10", "AVR11", "AVR20", "AVR21", "AVR30", "AVR31", "AV40", "AV41",
            ),
        ),
        Brand(
            "NAD", listOf("NAD"),
            listOf(
                "T 758 V3", "T 778", "T 777 V3",
            ),
        ),
        Brand(
            "Sonos", listOf("SONOS"),
            listOf(
                "Arc", "Arc Ultra", "Beam", "Beam (Gen 2)", "Ray", "Playbar", "Playbase", "Amp",
            ),
        ),
        Brand(
            "Samsung", listOf("SAMSUNG", "HW-", "[AV] SAMSUNG"),
            listOf(
                "HW-Q600A", "HW-Q600B", "HW-Q600C", "HW-Q700A", "HW-Q700B", "HW-Q700C", "HW-Q800A", "HW-Q800B",
                "HW-Q800C", "HW-Q800D", "HW-Q900A", "HW-Q910B", "HW-Q930B", "HW-Q930C", "HW-Q930D", "HW-Q950A",
                "HW-Q990B", "HW-Q990C", "HW-Q990D", "HW-Q990F", "HW-S60B", "HW-S800B", "HW-S800D",
            ),
        ),
        Brand(
            "LG", listOf("LG"),
            listOf(
                "SN4", "SN5Y", "SN6Y", "SN7Y", "SN8YG", "SN10YG", "SN11RG", "SP8YA", "SP9YA", "SP11RA", "S80QY",
                "S90QY", "S95QR", "S75Q", "SC9S", "S95TR", "S90TY", "S70TY", "S77S",
            ),
        ),
        Brand(
            "Vizio", listOf("VIZIO"),
            listOf(
                "Elevate P514a-H6", "Elevate P514a-J6", "M-Series M512a-H6", "M-Series M51ax-J6", "V-Series V51-H6",
                "SB46514-F6",
            ),
        ),
        Brand(
            "Bose", listOf("BOSE"),
            listOf(
                "Smart Soundbar 300", "Smart Soundbar 600", "Smart Soundbar 700", "Smart Soundbar 900",
                "Smart Ultra Soundbar", "Smart Soundbar", "TV Speaker",
            ),
        ),
        Brand(
            "Polk", listOf("POLK"),
            listOf(
                "MagniFi 2", "MagniFi Max", "MagniFi Max AX", "MagniFi Max AX SR", "React", "Signa S4",
            ),
        ),
        Brand(
            "JBL", listOf("JBL"),
            listOf(
                "Bar 5.1", "Bar 9.1", "Bar 1000", "Bar 1300", "Bar 800", "Bar 500",
            ),
        ),
        Brand(
            "Sennheiser", listOf("SENNHEISER", "AMBEO"),
            listOf(
                "AMBEO Soundbar Max", "AMBEO Soundbar Plus", "AMBEO Soundbar Mini",
            ),
        ),
        Brand(
            "Nakamichi", listOf("NAKAMICHI"),
            listOf(
                "Shockwafe Ultra 9.2.4", "Shockwafe Elite 7.2.4", "Dragon 11.4.6",
            ),
        ),
    )

    /** TVs, by series (the screen size left out: "OLED C3" for OLED65C3PUA). */
    private val TVS = listOf(
        Brand(
            "LG", listOf("LG"),
            listOf(
                "OLED B1", "OLED B2", "OLED B3", "OLED B4", "OLED C1", "OLED C2", "OLED C3", "OLED C4", "OLED C5",
                "OLED G1", "OLED G2", "OLED G3", "OLED G4", "OLED G5", "OLED CX", "OLED GX", "QNED80", "QNED85",
                "QNED90", "NanoCell 75", "NanoCell 80", "UQ75", "UR80",
            ),
        ),
        Brand(
            "Samsung", listOf("SAMSUNG", "[TV] SAMSUNG"),
            listOf(
                "S90C", "S90D", "S90F", "S95B", "S95C", "S95D", "S95F", "QN85B", "QN85C", "QN90A", "QN90B", "QN90C",
                "QN90D", "QN900C", "QN900D", "Q60C", "Q70C", "Q80C", "CU7000", "CU8000", "The Frame (2023)",
                "The Frame (2024)",
            ),
        ),
        Brand(
            "Sony", listOf("SONY"),
            listOf(
                "Bravia 7", "Bravia 8", "Bravia 9", "Bravia 8 II", "A75L", "A80J", "A80K", "A80L", "A90J", "A90K",
                "A95K", "A95L", "X80K", "X85K", "X90J", "X90K", "X90L", "X93L", "X95J", "X95K",
            ),
        ),
        Brand(
            "TCL", listOf("TCL"),
            listOf(
                "QM7", "QM8", "QM8K", "Q6", "Q7", "QM6K", "C845", "C855", "5-Series", "6-Series (R646)",
                "6-Series (R635)",
            ),
        ),
        Brand(
            "Hisense", listOf("HISENSE"),
            listOf(
                "U6K", "U6N", "U7K", "U7N", "U8K", "U8N", "U9N", "A6", "A7", "UX",
            ),
        ),
        Brand(
            "Vizio", listOf("VIZIO"),
            listOf(
                "M-Series Quantum", "P-Series Quantum", "P-Series Quantum X", "V-Series", "OLED",
            ),
        ),
        Brand(
            "Panasonic", listOf("PANASONIC"),
            listOf(
                "LZ2000", "LZ1500", "MZ2000", "MZ1500", "Z95A", "Z93A",
            ),
        ),
        Brand(
            "Philips", listOf("PHILIPS"),
            listOf(
                "OLED806", "OLED807", "OLED808", "OLED908", "OLED909", "PUS8808", "PML9008",
            ),
        ),
        Brand(
            "Toshiba", listOf("TOSHIBA"),
            listOf(
                "C350", "M550", "Z870",
            ),
        ),
        Brand(
            "Insignia", listOf("INSIGNIA"),
            listOf(
                "F30", "F50", "QF Series",
            ),
        ),
    )
}
