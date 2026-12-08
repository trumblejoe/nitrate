package dev.nitrate.core.setup

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.playback.PhoneWatch
import dev.nitrate.core.remote.RemotePrompt
import kotlinx.serialization.Serializable

/**
 * One sitting of "Check with your phone" (the phone's page, core [PhoneCheck]): which parts the phone
 * runs for a TV, one after the other with no second start: the TV & receiver check watched by the
 * phone ([tvCheck], only the clips not answered yet with [onlyNew]), then the audio sync check
 * ([audioSync]). The TV's Checkup sends it in its question to the household's phones
 * ([RemotePrompt.check]), so the phone runs what's due there.
 */
@Serializable
data class PhoneCheckPlan(
    val tvCheck: Boolean = true,
    val onlyNew: Boolean = false,
    val audioSync: Boolean = true,
) {
    /** The parts in the order they run. */
    val parts: List<PhonePart> get() = listOfNotNull(PhonePart.TV_CHECK.takeIf { tvCheck }, PhonePart.AUDIO_SYNC.takeIf { audioSync })
    val isEmpty: Boolean get() = !tvCheck && !audioSync
}

/** A part of the phone's sitting, as its page names it. */
enum class PhonePart(val title: Words, val checkup: CheckupPart) {
    TV_CHECK(words("phone_part_tv_check"), CheckupPart.TV_CHECK),
    AUDIO_SYNC(words("phone_part_audio_sync"), CheckupPart.AUDIO_SYNC),
}

/**
 * "Check with your phone": the checks a phone's camera and microphone can do for a TV (the TV &
 * receiver check, answered by the phone, and the audio sync check, timed by it), in one sitting.
 * What the Checkup says about them, the plan a TV asks its phones to run, and the words for where
 * the sitting is. Nothing here runs a check or changes a setting.
 */
object PhoneCheck {
    val TITLE: Words = words("phone_check_title")

    /** The TV's question's choices ([RemotePrompt.Kind.CHECK_WITH_PHONE]). */
    const val CHOICE_OPEN = "open"
    const val CHOICE_LATER = "later"

    /** Why the TV ends a phone's New ones only at once ([dev.nitrate.core.remote.RemoteSync.onlyNew]): everything is answered there already, so the phone goes on to its next part. */
    const val NOTHING_NEW = "Nothing new to check"

    /** Why the TV ends a phone's watching at once when it has no clip to check at all (every answer known from its own report). */
    const val NOTHING_HERE = "Nothing to check here"

    /**
     * Whether the sitting goes on to audio sync after the TV ended the TV & receiver check with
     * [why] (its UNWATCH's error): done, or nothing (new) to check, yes; stopped or closed on the
     * TV, or no Companion, no.
     */
    fun goesOn(why: String?): Boolean = why == null || why == NOTHING_NEW || why == NOTHING_HERE

    /** The Checkup's parts a phone can do. */
    val PARTS: Set<CheckupPart> = setOf(CheckupPart.TV_CHECK, CheckupPart.AUDIO_SYNC)

    /**
     * What the Checkup says beside a due part a phone can do: the TV & receiver check asks fewer
     * questions with the phone answering; audio sync is only ever timed by one.
     */
    fun line(item: CheckupItem): Words? = when {
        !item.due -> null
        item.part == CheckupPart.TV_CHECK -> words("phone_check_line_fewer")
        item.part == CheckupPart.AUDIO_SYNC -> words("phone_check_line_times")
        else -> null
    }

    /**
     * What a phone would run for this TV now, from its Checkup ([items], and [facts] for the phone's
     * own questions): the TV & receiver check when it's due (only its new clips when that's all that
     * is), or when it's up to date but a question only a phone answers (film motion) hasn't been
     * measured; audio sync when it's due (and the Companion's clips are there). Null: nothing for a phone.
     */
    fun plan(items: List<CheckupItem>, facts: CheckupFacts? = null): PhoneCheckPlan? {
        val tv = items.firstOrNull { it.part == CheckupPart.TV_CHECK }
        val sync = items.firstOrNull { it.part == CheckupPart.AUDIO_SYNC }
        val phoneOwn = tv?.state == CheckupState.UP_TO_DATE && facts?.clips?.let { clips ->
            Checkup.newTvClips(facts.settings.deviceCheck?.seen.orEmpty().keys, clips, phone = true).any(PhoneWatch::isPhoneOnly)
        } == true
        val tvCheck = tv?.due == true || phoneOwn
        val noCompanion = facts?.clips?.isEmpty() == true
        val audioSync = sync?.due == true && !noCompanion
        if (!tvCheck && !audioSync) return null
        return PhoneCheckPlan(tvCheck = tvCheck, onlyNew = tvCheck && (phoneOwn || tv?.state == CheckupState.NEW_PARTS), audioSync = audioSync)
    }

    /** Where the sitting is: "1 of 2 · TV & receiver check", or the part's name alone when it's the only one. */
    fun step(plan: PhoneCheckPlan, part: PhonePart): Words {
        val parts = plan.parts
        val at = parts.indexOf(part)
        return if (parts.size < 2 || at < 0) part.title else words("phone_check_step", at + 1, parts.size, part.title)
    }

    /** The sitting in a few words: "TV & receiver check (new ones only), then audio sync". */
    fun words(plan: PhoneCheckPlan): Words = when {
        plan.tvCheck && plan.audioSync && plan.onlyNew -> words("phone_check_tv_new_then_audio")
        plan.tvCheck && plan.audioSync -> words("phone_check_tv_then_audio")
        plan.tvCheck && plan.onlyNew -> words("phone_check_tv_new")
        plan.tvCheck -> words("phone_check_tv")
        else -> PhonePart.AUDIO_SYNC.title
    }

    /**
     * The TV's question to the household's phones: open "Check with your phone" for this TV
     * ([deviceId], named [tvName], sent as the prompt's title; each phone words the question itself
     * from [RemotePrompt.check]) and run [plan]. Answered [CHOICE_OPEN] (the page opened, with this
     * TV chosen) or [CHOICE_LATER].
     */
    fun prompt(id: String, deviceId: String, tvName: String, plan: PhoneCheckPlan): RemotePrompt = RemotePrompt(
        id = id,
        kind = RemotePrompt.Kind.CHECK_WITH_PHONE,
        deviceId = deviceId,
        title = tvName,
        choices = listOf(RemotePrompt.Choice(CHOICE_OPEN), RemotePrompt.Choice(CHOICE_LATER)),
        check = plan,
    )
}
