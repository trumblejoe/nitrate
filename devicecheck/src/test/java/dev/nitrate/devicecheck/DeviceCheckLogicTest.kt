package dev.nitrate.devicecheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class DeviceCheckLogicTest {
    /** The words looked for on screen are the ones the TV app shows. */
    @Test fun screenWordsAreTheAppsOwn() = areTheAppsOwn(ScreenWords.entries, "../tv/src/main/res/values")

    @Test fun phoneWordsAreTheAppsOwn() =
        areTheAppsOwn(PhoneWords.entries, "../mobile-ui/src/commonMain/composeResources/values", "../app-core/src/commonMain/composeResources/values")

    private fun areTheAppsOwn(words: Map<String, String>, vararg folders: String) {
        val shown = folders.flatMap { folder -> File(folder).listFiles { f -> f.name.startsWith("strings") }!!.toList() }.flatMap { file ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
            (0 until nodes.length).map { nodes.item(it) }.map { it.attributes.getNamedItem("name").nodeValue to it.textContent.replace("\\'", "'") }
        }.toMap()
        words.forEach { (name, words) -> assertEquals(name, words, shown[name]) }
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
