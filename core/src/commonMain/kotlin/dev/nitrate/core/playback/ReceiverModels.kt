package dev.nitrate.core.playback

import kotlinx.serialization.Serializable

/** A brand's models to choose from, and whether the receiver's HDMI name says it's this brand (listed first). */
@Serializable
data class ModelBrand(val brand: String, val models: List<String> = emptyList(), val matches: Boolean = false)

/** One model to choose, with its brand. */
data class ModelChoice(val brand: String, val model: String, val matches: Boolean)

/**
 * The receiver or soundbar model per sound output ([PlaybackSettings.receiverModels]): chosen
 * from Nitrate's shared list (the Companion fetches it, [dev.nitrate.core.MediaServer.receiverModels])
 * or typed. Models are told apart by their letters and digits only, so "avr s540bt" and
 * "AVR-S540BT" are one.
 */
object ReceiverModels {
    /** The longest model kept (tools/receivers.py's limit). */
    const val MAX_LENGTH = 60

    /** Most choices shown at once. */
    const val MAX_SHOWN = 40

    fun key(model: String): String = model.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    /** A typed model tidied: spaces evened, at most [MAX_LENGTH]. */
    fun tidy(model: String): String = model.trim().split(Regex("\\s+")).joinToString(" ").take(MAX_LENGTH)

    /**
     * The choices for [query]: every model whose letters and digits contain the query's (all when
     * it's empty), the brands the HDMI name names first, at most [MAX_SHOWN].
     */
    fun choices(brands: List<ModelBrand>, query: String): List<ModelChoice> {
        val q = key(query)
        return brands.sortedByDescending { it.matches }
            .flatMap { b -> b.models.map { ModelChoice(b.brand, it, b.matches) } }
            .filter { q.isEmpty() || q in key(it.model) || q in key(it.brand + it.model) }
            .take(MAX_SHOWN)
    }

    /** Whether [query] is exactly one of [choices] (no need to offer it as typed). */
    fun listed(choices: List<ModelChoice>, query: String): Boolean = choices.any { key(it.model) == key(query) }

    /** [settings] with [model] as [outputKey]'s (blank: none). */
    fun withModel(settings: PlaybackSettings, outputKey: String, model: String): PlaybackSettings {
        val tidy = tidy(model)
        return settings.copy(receiverModels = if (tidy.isEmpty()) settings.receiverModels - outputKey else settings.receiverModels + (outputKey to tidy))
    }
}
