package com.example.core.time

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Formats all dates and timestamps across Gemba in Nairobi time (EAT / UTC+3)
 * using DD/MM/YYYY and a 24-hour clock.
 */
object EatDateTime {
    val NAIROBI_TZ: TimeZone = TimeZone.getTimeZone("Africa/Nairobi")

    private fun formatter(pattern: String): SimpleDateFormat {
        return SimpleDateFormat(pattern, Locale.ENGLISH).apply {
            timeZone = NAIROBI_TZ
        }
    }

    fun formatDate(epochMillis: Long): String = formatter("dd/MM/yyyy").format(Date(epochMillis))

    fun formatTime(epochMillis: Long): String = formatter("HH:mm").format(Date(epochMillis))

    fun formatDateTime(epochMillis: Long): String =
        formatter("dd/MM/yyyy HH:mm 'EAT'").format(Date(epochMillis))

    fun formatDateTimeShort(epochMillis: Long): String =
        formatter("dd/MM/yyyy HH:mm").format(Date(epochMillis))

    fun formatFileTimestamp(epochMillis: Long): String =
        formatter("yyyyMMdd_HHmm").format(Date(epochMillis))

    fun startOfDayEat(epochMillis: Long): Long {
        val cal = Calendar.getInstance(NAIROBI_TZ).apply {
            timeInMillis = epochMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun endOfDayEat(epochMillis: Long): Long {
        val cal = Calendar.getInstance(NAIROBI_TZ).apply {
            timeInMillis = epochMillis
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }
        return cal.timeInMillis
    }

    /**
     * Converts a UTC midnight date picker selection (from Material3 DatePicker) into
     * end-of-day EAT or start-of-day EAT preserving the chosen calendar day.
     */
    fun datePickerUtcToEatStart(utcMillis: Long): Long {
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = utcMillis
        }
        return Calendar.getInstance(NAIROBI_TZ).apply {
            set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
            set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun datePickerUtcToEatEnd(utcMillis: Long): Long {
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = utcMillis
        }
        return Calendar.getInstance(NAIROBI_TZ).apply {
            set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
            set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
    }

    fun eatMillisToDatePickerUtc(eatMillis: Long): Long {
        val eatCal = Calendar.getInstance(NAIROBI_TZ).apply { timeInMillis = eatMillis }
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(Calendar.YEAR, eatCal.get(Calendar.YEAR))
            set(Calendar.MONTH, eatCal.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, eatCal.get(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun isPastDue(dueDateMillis: Long, nowMillis: Long = System.currentTimeMillis()): Boolean {
        return endOfDayEat(dueDateMillis) < nowMillis
    }

    fun isPastCalendarDay(dueDateMillis: Long, nowMillis: Long = System.currentTimeMillis()): Boolean {
        return startOfDayEat(dueDateMillis) < startOfDayEat(nowMillis)
    }

    fun parseDateInput(ddMmYyyy: String): Long? {
        val clean = ddMmYyyy.trim()
        val match = Regex("^(\\d{2})/(\\d{2})/(\\d{4})$").matchEntire(clean) ?: return null
        val (d, m, y) = match.destructured
        val day = d.toIntOrNull() ?: return null
        val month = m.toIntOrNull() ?: return null
        val year = y.toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31 || year < 2000 || year > 2100) return null
        return try {
            val sdf = formatter("dd/MM/yyyy").apply { isLenient = false }
            val parsed = sdf.parse(clean) ?: return null
            startOfDayEat(parsed.time)
        } catch (_: Exception) {
            null
        }
    }
}
