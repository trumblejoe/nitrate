package dev.raven.core.effects

import dev.raven.core.words.Words
import dev.raven.core.words.words
import kotlinx.serialization.Serializable

/** What a card does when it's clicked, before its page opens. */
@Serializable
enum class ClickEffect(val label: Words) {
    NONE(words("fx_none")),
    SPIN(words("fx_spin")),
    BOUNCE(words("fx_bounce")),
    WOBBLE(words("fx_wobble")),
    POP(words("fx_pop")),
    FLIP(words("fx_flip")),
    JELLY(words("fx_jelly")),
}

/** Something that now and then happens to a card in a row while browsing. */
@Serializable
enum class CardSpark(val label: Words) {
    NONE(words("fx_none")),
    LIGHTNING(words("fx_lightning_strikes")),
    FIREWORKS(words("fx_fireworks")),
    SPARKLES(words("fx_sparkles")),
    EMBERS(words("fx_embers")),
    SHIMMER(words("fx_shimmer")),
}

/** How often a row's [CardSpark] goes off. */
@Serializable
enum class SparkRate(val label: Words, val everyMs: Long) {
    RARE(words("fx_rarely"), 22_000),
    SOMETIMES(words("fx_sometimes"), 10_000),
    OFTEN(words("fx_often"), 4_500),
}

/** A page's animated background. Every design is drawn in code and original. */
@Serializable
enum class PageTheme(val label: Words, val detail: Words) {
    NONE(words("fx_none"), words("fx_no_theme")),
    THUNDERSTORM(words("fx_thunderstorm"), words("fx_rain_rolling_clouds_lightning")),
    SAFARI(words("fx_wild_safari"), words("fx_dusk_savanna_animals_crossing")),
    DEEP_SPACE(words("fx_deep_space"), words("fx_drifting_stars_planets_passing")),
    UNDERWATER(words("fx_underwater"), words("fx_light_rays_bubbles_fish")),
    HAUNTED(words("fx_haunted"), words("fx_fog_full_moon_bats")),
    DESERT(words("fx_desert"), words("fx_heat_haze_dunes_tumbleweed")),
    SNOWY_FOREST(words("fx_snowy_forest"), words("fx_pines_falling_snow")),
    SUPERHERO_CITY(words("fx_superhero_city"), words("fx_comic_book_skyline_halftone")),
    ALIEN_AGENTS(words("fx_alien_agents"), words("fx_black_suits_sunglasses_glint")),
    NEON_ARCADE(words("fx_neon_arcade"), words("fx_glowing_grid_running_horizon")),
    ROSES(words("fx_roses_thorns"), words("fx_climbing_briars_bloom_petals")),
    FLOWERS(words("fx_flower_garden"), words("fx_meadow_blossoms_swaying_petals")),
    POETRY(words("fx_poetry"), words("fx_old_japanese_verses_fading")),
    LIGHTNING_RUN(words("fx_lightning_run"), words("fx_streak_lightning_racing_down")),
    NIGHT_WATCH(words("fx_night_watch"), words("fx_rain_rooftops_searchlights_sweeping")),
    COSMIC_RIFT(words("fx_cosmic_rift"), words("fx_ring_sparks_torn_open")),
    ARENA_DUSK(words("fx_arena_dusk"), words("fx_forest_smoke_under_burning")),
    HIGH_KINGDOM(words("fx_high_kingdom"), words("fx_castle_above_mist_sunrise")),
    SPELLBOUND(words("fx_spellbound"), words("fx_floating_candles_under_starry")),
    ;

    companion object {
        /** The themes offered first wherever one is chosen, the calmer ones; the rest are under More themes. */
        val RECOMMENDED = listOf(NONE, DEEP_SPACE, UNDERWATER, SNOWY_FOREST, THUNDERSTORM, FLOWERS)
    }
}

/** How much of each effect there is. */
@Serializable
enum class EffectIntensity(val label: Words, val scale: Float) {
    LIGHT(words("fx_light"), 0.5f),
    NORMAL(words("fx_normal"), 1f),
    FULL(words("fx_full"), 1.6f),
}

/** The kinds of holiday, as Settings lists them; each can be switched off whole. */
@Serializable
enum class OccasionGroup(val label: Words) {
    TRADITIONAL(words("fx_group_traditional")),
    MILITARY(words("fx_group_military")),
    NON_TRADITIONAL(words("fx_group_non_traditional")),
    DUDEISM(words("fx_group_dudeism")),
    ;

    /** Its holidays as they come round in the year, those with no one day of the year (every month's, a season's) last. */
    val occasions: List<Occasion> get() = Occasion.entries.filter { it.group == this }
        .sortedBy { o -> Occasions.usualSpan(o, 2027).let { if (o == Occasion.WINTER || it.size > 2) Long.MAX_VALUE else it.first().first } }
}

/**
 * Days and seasons with an effect of their own. Holidays that share a day take turns ([Occasions.today]);
 * [onByDefault]: whether it plays until switched off.
 */
@Serializable
enum class Occasion(val label: Words, val usual: Words, val look: Words, val group: OccasionGroup = OccasionGroup.TRADITIONAL, val onByDefault: Boolean = true) {
    FESTIVUS(words("fx_festivus"), words("fx_december_bare_pole_airing_when"), words("fx_december_bare_pole_airing_look"), OccasionGroup.NON_TRADITIONAL),
    NEW_YEAR(words("fx_new_year"), words("fx_december_january_confetti_countdown_when"), words("fx_december_january_confetti_countdown_look")),
    VALENTINES(words("fx_valentine_s_day"), words("fx_february_drifting_hearts_when"), words("fx_february_drifting_hearts_look")),
    ST_PATRICKS(words("fx_st_patrick_s_day"), words("fx_march_shamrocks_when"), words("fx_march_shamrocks_look")),
    ARMY_BIRTHDAY(words("fx_army_birthday"), words("fx_june_tanks_rolling_past_when"), words("fx_june_tanks_rolling_past_look"), OccasionGroup.MILITARY),
    INDEPENDENCE_DAY(words("fx_independence_day"), words("fx_july_fireworks_over_stars_when"), words("fx_july_fireworks_over_stars_look")),
    AIR_FORCE_BIRTHDAY(words("fx_air_force_birthday"), words("fx_september_bombers_crossing_bombs_when"), words("fx_september_bombers_crossing_bombs_look"), OccasionGroup.MILITARY),
    NAVY_BIRTHDAY(words("fx_navy_birthday"), words("fx_october_battleships_cannon_smoke_when"), words("fx_october_battleships_cannon_smoke_look"), OccasionGroup.MILITARY),
    MARINE_CORPS_BIRTHDAY(words("fx_marine_corps_birthday"), words("fx_november_down_range_view_when"), words("fx_november_down_range_view_look"), OccasionGroup.MILITARY),
    VETERANS_DAY(words("fx_veterans_day"), words("fx_november_waving_flags_stars_when"), words("fx_november_waving_flags_stars_look"), OccasionGroup.MILITARY),
    THANKSGIVING(words("fx_thanksgiving"), words("fx_fourth_thursday_november_day_when"), words("fx_fourth_thursday_november_day_look")),
    LABOR_DAY(words("fx_labor_day"), words("fx_first_monday_september_weekend_when"), words("fx_first_monday_september_weekend_look")),
    EASTER(words("fx_easter"), words("fx_good_friday_easter_monday_when"), words("fx_good_friday_easter_monday_look")),
    HALLOWEEN(words("fx_halloween"), words("fx_october_bats_pumpkins_fog_when"), words("fx_october_bats_pumpkins_fog_look")),
    CHRISTMAS(words("fx_christmas"), words("fx_december_snow_lights_sleigh_when"), words("fx_december_snow_lights_sleigh_look")),
    // The Dudeist year (dudeism.com/holidays).
    DUDE_YEAR(words("fx_dude_dude_year"), words("fx_dude_dude_year_when"), words("fx_dude_dude_year_look"), OccasionGroup.DUDEISM),
    PAL_O_MINE(words("fx_dude_pal_o_mine"), words("fx_dude_pal_o_mine_when"), words("fx_dude_pal_o_mine_look"), OccasionGroup.DUDEISM),
    MAJOR_DUDER(words("fx_dude_major_duder"), words("fx_dude_major_duder_when"), words("fx_dude_major_duder_look"), OccasionGroup.DUDEISM),
    HANGOVER(words("fx_dude_hangover"), words("fx_dude_hangover_when"), words("fx_dude_hangover_look"), OccasionGroup.DUDEISM),
    DAY_OF_THE_DUDE(words("fx_dude_day_of_the_dude"), words("fx_dude_day_of_the_dude_when"), words("fx_dude_day_of_the_dude_look"), OccasionGroup.DUDEISM),
    EASYSTER(words("fx_dude_easyster"), words("fx_dude_easyster_when"), words("fx_dude_easyster_look"), OccasionGroup.DUDEISM),
    APRIL_DUDE(words("fx_dude_april_dude"), words("fx_dude_april_dude_when"), words("fx_dude_april_dude_look"), OccasionGroup.DUDEISM),
    LIMBER_DAY(words("fx_dude_limber_day"), words("fx_dude_limber_day_when"), words("fx_dude_limber_day_look"), OccasionGroup.DUDEISM),
    SUMMER_SHABBOS(words("fx_dude_summer_shabbos"), words("fx_dude_summer_shabbos_when"), words("fx_dude_summer_shabbos_look"), OccasionGroup.DUDEISM),
    SUMMER_SLOWSTICE(words("fx_dude_summer_slowstice"), words("fx_dude_summer_slowstice_when"), words("fx_dude_summer_slowstice_look"), OccasionGroup.DUDEISM),
    INDUDEPENDENCE_DAY(words("fx_dude_indudependence_day"), words("fx_dude_indudependence_day_when"), words("fx_dude_indudependence_day_look"), OccasionGroup.DUDEISM),
    CUSH_HOSANNA(words("fx_dude_cush_hosanna"), words("fx_dude_cush_hosanna_when"), words("fx_dude_cush_hosanna_look"), OccasionGroup.DUDEISM),
    MELLOWEEN(words("fx_dude_melloween"), words("fx_dude_melloween_when"), words("fx_dude_melloween_look"), OccasionGroup.DUDEISM),
    THANKIESGIVING(words("fx_dude_thankiesgiving"), words("fx_dude_thankiesgiving_when"), words("fx_dude_thankiesgiving_look"), OccasionGroup.DUDEISM),
    MAUDERS_DAY(words("fx_dude_mauders_day"), words("fx_dude_mauders_day_when"), words("fx_dude_mauders_day_look"), OccasionGroup.DUDEISM),
    SLACKERNALIA(words("fx_dude_slackernalia"), words("fx_dude_slackernalia_when"), words("fx_dude_slackernalia_look"), OccasionGroup.DUDEISM),
    KERABOTSMAS(words("fx_dude_kerabotsmas"), words("fx_dude_kerabotsmas_when"), words("fx_dude_kerabotsmas_look"), OccasionGroup.DUDEISM),
    WINTER_SLOWSTICE(words("fx_dude_winter_slowstice"), words("fx_dude_winter_slowstice_when"), words("fx_dude_winter_slowstice_look"), OccasionGroup.DUDEISM),
    DUDEISTMAS(words("fx_dude_dudeistmas"), words("fx_dude_dudeistmas_when"), words("fx_dude_dudeistmas_look"), OccasionGroup.DUDEISM),
    ST_MARTYS(words("fx_dude_st_martys"), words("fx_dude_st_martys_when"), words("fx_dude_st_martys_look"), OccasionGroup.DUDEISM),
    WINTER(words("fx_winter_snow"), words("fx_december_february_falling_snow_when"), words("fx_december_february_falling_snow_look"), OccasionGroup.NON_TRADITIONAL),
    ;

    /** When it usually falls and what it shows ("18–26 December: snow, lights and a sleigh"). */
    val detail: Words get() = words("fx_occasion_detail", usual, look)
}

/** A day of the year, without the year: for dates that come round every year. */
@Serializable
data class MonthDay(val month: Int, val day: Int) {
    /** This day in [year] (29 February is the 28th in other years). */
    fun inYear(year: Int): Day = Day(year, month, day.coerceAtMost(Day.monthLength(year, month)))

    /** The day [days] on (or back), going round the year. */
    fun plus(days: Int): MonthDay = Day(2001, month, day.coerceAtMost(Day.monthLength(2001, month))).plus(days).let { MonthDay(it.month, it.day) }

    /** The same day [months] on (or back), kept within the month. */
    fun plusMonths(months: Int): MonthDay {
        val m = ((month - 1 + months) % 12 + 12) % 12 + 1
        return MonthDay(m, day.coerceAtMost(Day.monthLength(2001, m)))
    }
}

/**
 * The user's dates for an occasion (per display profile, with the other effect settings): either
 * their own, [from] to [to] every year (to before from runs on into the next year: 28 December to
 * 2 January), or the usual ones started [earlier] days sooner and ended [later] days after.
 */
@Serializable
data class OccasionDates(
    val from: MonthDay? = null,
    val to: MonthDay? = null,
    val earlier: Int = 0,
    val later: Int = 0,
) {
    val own: Boolean get() = from != null && to != null
    val usual: Boolean get() = !own && earlier == 0 && later == 0

    companion object {
        /** The most a span may be moved or stretched, so a slip of the remote doesn't take over the year. */
        const val MAX_SHIFT = 60
    }
}

/** The global effect settings (per display profile, synced). */
@Serializable
data class EffectsPrefs(
    /** Every effect: row, page and seasonal. */
    val on: Boolean = true,
    /** No movement that isn't asked for: themes hold still, cards don't spin. */
    val reduceMotion: Boolean = false,
    val intensity: EffectIntensity = EffectIntensity.NORMAL,
    /** The calendar's effects. */
    val seasonal: Boolean = true,
    /** Occasions switched against their default. */
    val occasionsOff: Set<Occasion> = emptySet(),
    val occasionsOn: Set<Occasion> = emptySet(),
    /** Whole kinds of holiday switched off; what each holiday in them is set to is kept. */
    val groupsOff: Set<OccasionGroup> = emptySet(),
    /** Occasions on dates of the user's own (missing: the usual dates). */
    val occasionDates: Map<Occasion, OccasionDates> = emptyMap(),
) {
    fun datesOf(o: Occasion): OccasionDates? = occasionDates[o]?.takeIf { !it.usual }

    /** [o] on [dates], or back on its usual dates (null, or nothing changed). */
    fun withDates(o: Occasion, dates: OccasionDates?): EffectsPrefs =
        copy(occasionDates = if (dates == null || dates.usual) occasionDates - o else occasionDates + (o to dates))

    fun isOn(o: Occasion) = if (o.onByDefault) o !in occasionsOff else o in occasionsOn

    /** Whether [o] plays on its days: switched on, and its kind too. */
    fun plays(o: Occasion) = o.group !in groupsOff && isOn(o)

    fun with(group: OccasionGroup, on: Boolean) = copy(groupsOff = if (on) groupsOff - group else groupsOff + group)

    fun with(o: Occasion, on: Boolean) = if (o.onByDefault) {
        copy(occasionsOff = if (on) occasionsOff - o else occasionsOff + o)
    } else {
        copy(occasionsOn = if (on) occasionsOn + o else occasionsOn - o)
    }
}

/** A date without a time or zone: what the calendar works in. */
data class Day(val year: Int, val month: Int, val day: Int) : Comparable<Day> {
    override fun compareTo(other: Day) = compareValuesBy(this, other, Day::year, Day::month, Day::day)

    /** Days since 1970-01-01 (proleptic Gregorian). */
    val epochDay: Long get() {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468
    }

    fun plus(days: Int): Day = fromEpochDay(epochDay + days)

    /** As a day of the year, without the year. */
    val monthDay: MonthDay get() = MonthDay(month, day)

    /** 1 = Monday … 7 = Sunday. */
    val dayOfWeek: Int get() = (((epochDay + 3) % 7 + 7) % 7 + 1).toInt()

    companion object {
        fun isLeap(year: Int) = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)

        fun monthLength(year: Int, month: Int) = when (month) {
            2 -> if (isLeap(year)) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }

        fun fromEpochDay(epoch: Long): Day {
            val z = epoch + 719468
            val era = (if (z >= 0) z else z - 146096) / 146097
            val doe = z - era * 146097
            val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
            val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
            val y = (yoe + era * 400 + if (m <= 2) 1 else 0).toInt()
            return Day(y, m, d)
        }
    }
}

object Occasions {
    /** Easter Sunday (Western), by the anonymous Gregorian computus. */
    fun easter(year: Int): Day {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return Day(year, month, day)
    }

    /**
     * The first day of Rosh Hashanah in [year]: 1 Tishri by the Hebrew calendar's arithmetic (the mean new
     * moon in parts of a day, 1080 to the hour, put off where the calendar's rules ask).
     */
    fun roshHashanah(year: Int): Day {
        fun elapsed(hebrew: Int): Long {
            val months = (235L * hebrew - 234) / 19
            val parts = 12084 + 13753 * months
            val day = 29 * months + parts / 25920
            return if (3 * (day + 1) % 7 < 3) day + 1 else day
        }
        val hebrew = year + 3761
        val (before, now, after) = listOf(elapsed(hebrew - 1), elapsed(hebrew), elapsed(hebrew + 1))
        val late = if (after - now == 356L) 2 else if (now - before == 382L) 1 else 0
        // The Hebrew calendar's day 0 is 2,092,590 days before 1970.
        return Day.fromEpochDay(now + late - 2_092_590)
    }

    /**
     * Magha Puja in [year], as Thailand keeps it: the full moon of its third lunar month, the one that falls
     * from about February 9 to March 10. Worked out from the mean moon with its largest correction, so now and
     * then a day from the calendar printed there.
     */
    fun majorDuder(year: Int): Day {
        val from = Day(year, 2, 9).epochDay
        return generateSequence(0) { it + 1 }.map { fullMoon(year, it) }.first { it.epochDay >= from }
    }

    /** The [n]th full moon counted from the start of [year], by the day in Thailand. */
    private fun fullMoon(year: Int, n: Int): Day {
        // Lunations since the new moon of 2000-01-06 (Julian day 2451550.09766); half on for the full moon.
        val k = kotlin.math.floor((year - 2000) * 12.3685) + n + 0.5
        val rad = kotlin.math.PI / 180
        val sun = (2.5534 + 29.10535670 * k) * rad
        val moon = (201.5643 + 385.81693528 * k) * rad
        val node = (160.7108 + 390.67050284 * k) * rad
        val jd = 2451550.09766 + 29.530588861 * k - 0.40614 * kotlin.math.sin(moon) + 0.17302 * kotlin.math.sin(sun) + 0.01614 * kotlin.math.sin(2 * moon) + 0.01043 * kotlin.math.sin(2 * node)
        return Day.fromEpochDay(kotlin.math.floor(jd - 2440587.5 + 7.0 / 24).toLong())
    }

    /** The [n]th (1-based) [weekday] (1 = Monday) of a month. */
    fun nthWeekday(year: Int, month: Int, weekday: Int, n: Int): Day {
        val first = Day(year, month, 1)
        val offset = (weekday - first.dayOfWeek + 7) % 7
        return first.plus(offset + 7 * (n - 1))
    }

    /**
     * The days [o] covers starting in [year] (inclusive), as epoch days: the usual ones, or [dates]'
     * (own dates running past New Year end in the next year; usual ones moved by their days).
     */
    fun span(o: Occasion, year: Int, dates: OccasionDates? = null): List<LongRange> {
        if (dates != null && dates.own) {
            val from = dates.from!!.inYear(year)
            val toThisYear = dates.to!!.inYear(year)
            val to = if (toThisYear < from) dates.to.inYear(year + 1) else toThisYear
            return listOf(range(from, to))
        }
        val earlier = (dates?.earlier ?: 0).coerceIn(-OccasionDates.MAX_SHIFT, OccasionDates.MAX_SHIFT)
        val later = (dates?.later ?: 0).coerceIn(-OccasionDates.MAX_SHIFT, OccasionDates.MAX_SHIFT)
        return usualSpan(o, year).map { (it.first - earlier)..(it.last + later) }.filter { !it.isEmpty() }
    }

    /** The days [o] usually covers in [year] (inclusive), as epoch days. */
    fun usualSpan(o: Occasion, year: Int): List<LongRange> = when (o) {
        Occasion.FESTIVUS -> listOf(range(Day(year, 12, 23), Day(year, 12, 23)))
        Occasion.NEW_YEAR -> listOf(range(Day(year, 1, 1), Day(year, 1, 1)), range(Day(year, 12, 31), Day(year, 12, 31)))
        Occasion.VALENTINES -> listOf(range(Day(year, 2, 14), Day(year, 2, 14)))
        Occasion.ST_PATRICKS -> listOf(range(Day(year, 3, 17), Day(year, 3, 17)))
        Occasion.ARMY_BIRTHDAY -> listOf(range(Day(year, 6, 14), Day(year, 6, 14)))
        Occasion.INDEPENDENCE_DAY -> listOf(range(Day(year, 7, 3), Day(year, 7, 5)))
        Occasion.AIR_FORCE_BIRTHDAY -> listOf(range(Day(year, 9, 18), Day(year, 9, 18)))
        Occasion.NAVY_BIRTHDAY -> listOf(range(Day(year, 10, 13), Day(year, 10, 13)))
        Occasion.MARINE_CORPS_BIRTHDAY -> listOf(range(Day(year, 11, 10), Day(year, 11, 10)))
        Occasion.VETERANS_DAY -> listOf(range(Day(year, 11, 11), Day(year, 11, 11)))
        Occasion.THANKSGIVING -> nthWeekday(year, 11, 4, 4).let { listOf(range(it, it.plus(1))) }
        // The long weekend: Saturday to the Monday itself.
        Occasion.LABOR_DAY -> nthWeekday(year, 9, 1, 1).let { listOf(range(it.plus(-2), it)) }
        Occasion.EASTER -> easter(year).let { listOf(range(it.plus(-2), it.plus(1))) }
        Occasion.HALLOWEEN -> listOf(range(Day(year, 10, 25), Day(year, 10, 31)))
        Occasion.CHRISTMAS -> listOf(range(Day(year, 12, 18), Day(year, 12, 26)))
        Occasion.DUDE_YEAR -> listOf(range(Day(year, 1, 1), Day(year, 1, 1)))
        Occasion.PAL_O_MINE -> listOf(range(Day(year, 2, 13), Day(year, 2, 13)))
        Occasion.MAJOR_DUDER -> majorDuder(year).let { listOf(range(it, it)) }
        Occasion.HANGOVER -> listOf(range(Day(year, 2, 27), Day(year, 3, 5)))
        Occasion.DAY_OF_THE_DUDE -> listOf(range(Day(year, 3, 6), Day(year, 3, 6)))
        Occasion.EASYSTER -> easter(year).let { listOf(range(it, it)) }
        Occasion.APRIL_DUDE -> listOf(range(Day(year, 4, 1), Day(year, 4, 1)))
        Occasion.LIMBER_DAY -> listOf(range(Day(year, 4, 20), Day(year, 4, 20)))
        Occasion.SUMMER_SHABBOS -> listOf(range(Day(year, 6, 20), Day(year, 6, 20)))
        Occasion.SUMMER_SLOWSTICE -> listOf(range(Day(year, 6, 21), Day(year, 6, 21)))
        Occasion.INDUDEPENDENCE_DAY -> listOf(range(Day(year, 7, 4), Day(year, 7, 4)))
        Occasion.CUSH_HOSANNA -> roshHashanah(year).let { listOf(range(it, it)) }
        Occasion.MELLOWEEN -> listOf(range(Day(year, 10, 31), Day(year, 10, 31)))
        Occasion.THANKIESGIVING -> nthWeekday(year, 11, 4, 4).let { listOf(range(it, it)) }
        Occasion.MAUDERS_DAY -> listOf(range(Day(year, 12, 3), Day(year, 12, 3)))
        Occasion.SLACKERNALIA -> listOf(range(Day(year, 12, 4), Day(year, 12, 4)))
        Occasion.KERABOTSMAS -> listOf(range(Day(year, 12, 13), Day(year, 12, 13)))
        Occasion.WINTER_SLOWSTICE -> listOf(range(Day(year, 12, 21), Day(year, 12, 21)))
        Occasion.DUDEISTMAS -> listOf(range(Day(year, 12, 25), Day(year, 12, 25)))
        Occasion.ST_MARTYS -> (1..12).map { range(Day(year, it, 9), Day(year, it, 9)) }
        Occasion.WINTER -> listOf(range(Day(year, 1, 1), Day(year, 3, 1).plus(-1)), range(Day(year, 12, 1), Day(year, 12, 31)))
    }

    private fun range(from: Day, to: Day) = from.epochDay..to.epochDay

    /**
     * The holidays that take turns on [today] given [prefs]: every one that's on, except that Festivus has
     * its day to itself. Winter snow is a season, not a holiday: only on days with none.
     */
    fun today(today: Day, prefs: EffectsPrefs): List<Occasion> {
        if (!prefs.on || !prefs.seasonal) return emptyList()
        val all = Occasion.entries.filter { o -> prefs.plays(o) && on(o, today, prefs.datesOf(o)) }
        return if (Occasion.FESTIVUS in all) listOf(Occasion.FESTIVUS) else (all - Occasion.WINTER).ifEmpty { all }
    }

    /** The one showing on [today] on the [turn]th page opened, if any: those sharing the day follow one another. */
    fun active(today: Day, prefs: EffectsPrefs, turn: Int = 0): Occasion? = today(today, prefs).let { if (it.isEmpty()) null else it[turn.mod(it.size)] }

    /** Whether [o] is on [today] (a span started last year can still be running). */
    fun on(o: Occasion, today: Day, dates: OccasionDates? = null): Boolean =
        (today.year - 1..today.year).any { y -> span(o, y, dates).any { today.epochDay in it } }

    /** The span of [o] running on [today], else the next one: its first and last day. */
    fun current(o: Occasion, today: Day, dates: OccasionDates? = null): Pair<Day, Day> {
        // Spans that meet (winter's December and the January after it) read as one.
        val spans = (today.year - 1..today.year + 1).flatMap { span(o, it, dates) }.sortedBy { it.first }
            .fold(mutableListOf<LongRange>()) { acc, r ->
                val last = acc.lastOrNull()
                if (last != null && r.first <= last.last + 1) acc[acc.lastIndex] = last.first..maxOf(last.last, r.last) else acc += r
                acc
            }
        val r = spans.firstOrNull { it.last >= today.epochDay } ?: spans.last()
        return Day.fromEpochDay(r.first) to Day.fromEpochDay(r.last)
    }

    /** When [o] next starts, from [today] (today itself if it's on now). */
    fun next(o: Occasion, today: Day, dates: OccasionDates? = null): Day {
        val (first, _) = current(o, today, dates)
        return if (first < today) today else first
    }
}

object PageThemes {
    /** The page a menu stop shows, whose theme ([DisplayPrefs.pageThemes]) it draws; null for stops that aren't pages. */
    fun pageKeyFor(stop: String): String? = when {
        stop == dev.raven.core.pages.MenuStops.HOME -> dev.raven.core.pages.PageKeys.HOME
        stop.startsWith("library:") -> dev.raven.core.pages.PageKeys.library(stop.removePrefix("library:"))
        stop.startsWith("page:") -> dev.raven.core.pages.PageKeys.custom(stop.removePrefix("page:"))
        else -> null
    }
}

/**
 * Scenes built around real subjects (animals, aircraft, ships, people) play a short looping film
 * clip along the bottom of the screen instead of a drawing, when the app ships one: `fx/<name>.mp4`
 * in the TV app's assets, made by `tools/build-effect-clips.py` from freely licensed footage (each
 * clip's credit in `fx/credits.json`, shown on the licences page). [band] is the share of the screen
 * height the clip covers, from the bottom; clips are encoded at that shape.
 */
data class EffectClip(val name: String, val band: Float)

object EffectClips {
    /** A theme shown with the app's own photos (when shipped, and no film clip is): the set's name. */
    fun photosForTheme(theme: PageTheme): String? = if (theme == PageTheme.SAFARI) "animals" else null

    fun forTheme(theme: PageTheme): EffectClip? = when (theme) {
        PageTheme.SAFARI -> EffectClip("safari", 0.42f)
        else -> null
    }

    fun forOccasion(o: Occasion): EffectClip? = when (o) {
        Occasion.ARMY_BIRTHDAY -> EffectClip("army", 0.42f)
        Occasion.AIR_FORCE_BIRTHDAY -> EffectClip("air-force", 0.42f)
        Occasion.NAVY_BIRTHDAY -> EffectClip("navy", 0.42f)
        Occasion.MARINE_CORPS_BIRTHDAY -> EffectClip("marines", 0.42f)
        Occasion.VETERANS_DAY -> EffectClip("veterans", 0.42f)
        Occasion.EASTER -> EffectClip("easter", 0.36f)
        else -> null
    }
}
