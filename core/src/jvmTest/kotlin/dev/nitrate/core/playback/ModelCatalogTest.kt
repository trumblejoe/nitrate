package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelCatalogTest {
    @Test
    fun theBrandTheHdmiNameNamesComesFirst() {
        val brands = ModelCatalog.brands("DENON-AVR")
        assertEquals("Denon", brands.first().brand)
        assertTrue(brands.first().matches)
        assertTrue(brands.drop(1).none { it.matches })
        assertTrue("AVR-S540BT" in brands.first().models)
        // However it's spelled, and by a model prefix the name carries ("TX-" is Onkyo's).
        assertEquals("Denon", ModelCatalog.brands(" denon-avr ").first().brand)
        assertEquals("Onkyo", ModelCatalog.brands("TX-NR696").first().brand)
        assertEquals("Samsung", ModelCatalog.brands("[AV] Samsung Soundbar").first().brand)
    }

    @Test
    fun withoutAMatchTheListKeepsItsOrder() {
        val none = ModelCatalog.brands("")
        assertTrue(none.none { it.matches })
        assertEquals("Denon", none.first().brand)
        assertEquals(none.map { it.brand }, ModelCatalog.brands("NO SUCH DEVICE").map { it.brand })
        assertTrue(none.all { it.models.isNotEmpty() })
        // A match moves its brand up; the others keep their order behind it.
        assertEquals(listOf("Sony") + none.map { it.brand }.filter { it != "Sony" }, ModelCatalog.brands("SONY AVR").map { it.brand })
    }

    @Test
    fun tvsAreTheirOwnList() {
        val tvs = ModelCatalog.brands("LG TV SSCR2", tvs = true)
        assertEquals("LG", tvs.first().brand)
        assertTrue(tvs.first().matches)
        assertTrue("OLED C3" in tvs.first().models)
        assertEquals("Samsung", ModelCatalog.brands("[TV] Samsung", tvs = true).first().brand)
        assertFalse(ModelCatalog.brands("LG TV SSCR2").any { "OLED C3" in it.models })
        // A TV found on the network, by its full model number, lands on its series here.
        assertEquals("OLED C3", ReceiverModels.seriesOf("OLED65C3PUA", ModelCatalog.brands("", tvs = true), "LG")?.model)
    }
}
