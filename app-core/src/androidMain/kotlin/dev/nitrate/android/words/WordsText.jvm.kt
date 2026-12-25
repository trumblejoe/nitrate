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
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(
        locale, (if (short) "EEEdMMM" else "EEEEdMMMM") + if (day.year == java.time.LocalDate.now().year) "" else "yyyy",
    )
    return day.format(DateTimeFormatter.ofPattern(pattern, locale))
}
