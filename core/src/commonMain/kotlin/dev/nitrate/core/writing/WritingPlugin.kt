package dev.nitrate.core.writing

import dev.nitrate.core.plugins.NitratePlugin
import kotlinx.serialization.Serializable

@Serializable
data class WritingSettings(val backupToServer: Boolean = true)

/** A Fountain screenplay editor for a keyboard; each app provides the editor screens. */
object WritingPlugin : NitratePlugin {
    override val id = "writing"
    override val name = dev.nitrate.core.words.words("plugin_writing_name")
    override val description = dev.nitrate.core.words.words("plugin_writing_description")
}
