package dev.nitrate.android.words

import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.NSDateComponents
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeZoneForSecondsFromGMT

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

actual fun dateText(epochDay: Long, short: Boolean): String {
    // Noon UTC, written in UTC: the day itself wherever the device is.
    val date = NSDate.dateWithTimeIntervalSince1970(epochDay * 86_400.0 + 43_200.0)
    val utc = NSTimeZone.timeZoneForSecondsFromGMT(0)
    fun year(d: NSDate) = NSCalendar.currentCalendar.apply { timeZone = utc }.component(NSCalendarUnitYear, fromDate = d)
    val template = (if (short) "EEEdMMM" else "EEEEdMMMM") + if (year(date) == year(NSDate())) "" else "yyyy"
    return NSDateFormatter().apply { timeZone = utc; setLocalizedDateFormatFromTemplate(template) }.stringFromDate(date)
}
