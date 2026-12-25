package dev.nitrate.android.words

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

actual fun clockText(hour: Int, minute: Int): String =
    LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59)).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault()))

actual fun weekdayText(day: Int, short: Boolean): String =
    DayOfWeek.of(if (day.mod(7) == 0) 7 else day.mod(7)).getDisplayName(if (short) TextStyle.SHORT else TextStyle.FULL, Locale.getDefault())

actual fun dateText(epochDay: Long, short: Boolean): String {
    val day = java.time.LocalDate.ofEpochDay(epochDay)
    val locale = Locale.getDefault()
    val full = java.time.format.DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.FULL, null, java.time.chrono.IsoChronology.INSTANCE, locale)
    // Java has no pattern without the year: it goes, with what joins it on ("EEEE, MMMM d, y", "EEEE d MMMM y", "y年M月d日EEEE").
    val pattern = if (day.year == java.time.LocalDate.now().year) full.replace(YEAR, "").trim() else full
    val written = if (short) pattern.replace("EEEE", "EEE").replace("MMMM", "MMM") else pattern
    return day.format(DateTimeFormatter.ofPattern(written, locale))
}

private val YEAR = Regex("""(,|\s|'de')*\s*[yu]+\s*(年|'г'\.)?""")
