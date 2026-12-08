package dev.nitrate.android.words

import platform.Foundation.NSCalendar
import platform.Foundation.NSDateComponents
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle

actual fun clockText(hour: Int, minute: Int): String {
    val parts = NSDateComponents().apply { setHour(hour.toLong()); setMinute(minute.toLong()) }
    val date = NSCalendar.currentCalendar.dateFromComponents(parts) ?: return "$hour:${minute.toString().padStart(2, '0')}"
    return NSDateFormatter().apply { dateStyle = NSDateFormatterNoStyle; timeStyle = NSDateFormatterShortStyle }.stringFromDate(date)
}

actual fun weekdayText(day: Int, short: Boolean): String {
    val f = NSDateFormatter()
    val names = (if (short) f.shortWeekdaySymbols else f.weekdaySymbols)
    return names.getOrNull(day.mod(7)) as? String ?: ""
}
