package dev.nitrate.devicecheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class DeviceCheckLogicTest {
    /** The words looked for on screen are the ones the TV app shows. */
    @Test fun screenWordsAreTheAppsOwn() {
        val shown = File("../tv/src/main/res/values").listFiles { f -> f.name.startsWith("strings") }!!.flatMap { file ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
            (0 until nodes.length).map { nodes.item(it) }.map { it.attributes.getNamedItem("name").nodeValue to it.textContent.replace("\\'", "'") }
        }.toMap()
        ScreenWords.entries.forEach { (name, words) -> assertEquals(name, words, shown[name]) }
    }

    @Test fun theSignInIsNeverKept() {
        assertEquals("Error: http://tv/Videos/1?ApiKey=…&x=1", clean("Error: http://tv/Videos/1?ApiKey=secret123&x=1"))
        assertEquals("Token=\"…\"", clean("Token=\"secret123\""))
    }

    @Test fun aLibraryIsFoundInItsMenuGroup() {
        assertEquals("Anime", MenuNames.closedGroup("Anime  ▸"))
        assertEquals("Anime", MenuNames.openGroup("Anime  ▾"))
        assertEquals(null, MenuNames.closedGroup("Movies"))
        assertEquals(true, MenuNames.isStop("Movies", "Anime Movies", "Anime"))
        assertEquals(true, MenuNames.isStop("Studio Ghibli", "Studio Ghibli", "Anime"))
        assertEquals(false, MenuNames.isStop("Movies", "Anime Movies", null))
        assertEquals(false, MenuNames.isStop("Movies", "Anime Movies", "Kids"))
        // A group isn't the library it shares its name with.
        assertEquals(false, MenuNames.isStop("Anime  ▸", "Anime", null))
    }

    @Test fun aVersionWithoutTheDoorSaysSo() {
        val e = assertThrows(IllegalStateException::class.java) { Door("a") { "[ERROR] Could not find provider: a.devicecheck" }.ask("about") }
        assertEquals(true, "newest version" in e.message!!)
        assertEquals("1", Door("a") { """{"version":"1"}""" }.ask("about").getString("version"))
    }
}
