package site.code4j.liteqr.ui.util

import android.content.Context
import android.text.format.DateFormat
import androidx.annotation.StringRes
import site.code4j.liteqr.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class HistoryDateBucket(@get:StringRes val titleRes: Int) {
    TODAY(R.string.history_bucket_today),
    YESTERDAY(R.string.history_bucket_yesterday),
    LAST_7_DAYS(R.string.history_bucket_last_7_days),
    OLDER(R.string.history_bucket_older),
}

object TimeFormatters {

    fun bucketFor(timestampMillis: Long, nowMillis: Long = System.currentTimeMillis()): HistoryDateBucket {
        val todayStart = startOfDayMillis(nowMillis)
        val yesterdayStart = addDaysMillis(todayStart, -1)
        val sevenDaysAgoStart = addDaysMillis(todayStart, -6)

        return when {
            timestampMillis >= todayStart -> HistoryDateBucket.TODAY
            timestampMillis >= yesterdayStart -> HistoryDateBucket.YESTERDAY
            timestampMillis >= sevenDaysAgoStart -> HistoryDateBucket.LAST_7_DAYS
            else -> HistoryDateBucket.OLDER
        }
    }

    fun formatListItemTime(
        context: Context,
        timestampMillis: Long,
        bucket: HistoryDateBucket,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val locale = Locale.getDefault()
        val timePattern = timePatternFor(context, locale)
        val date = Date(timestampMillis)

        return when (bucket) {
            HistoryDateBucket.TODAY,
            HistoryDateBucket.YESTERDAY -> SimpleDateFormat(timePattern, locale).format(date)
            HistoryDateBucket.LAST_7_DAYS -> {
                val weekday = SimpleDateFormat("EEE", locale).format(date)
                "$weekday ${SimpleDateFormat(timePattern, locale).format(date)}"
            }
            HistoryDateBucket.OLDER -> formatOlderDate(timestampMillis, nowMillis, locale)
        }
    }

    fun formatDetailTimestamp(
        context: Context,
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val bucket = bucketFor(timestampMillis, nowMillis)
        val locale = Locale.getDefault()
        val date = Date(timestampMillis)
        val timeStr = SimpleDateFormat(timePatternFor(context, locale), locale).format(date)

        return when (bucket) {
            HistoryDateBucket.TODAY -> context.getString(R.string.time_today_at, timeStr)
            HistoryDateBucket.YESTERDAY -> context.getString(R.string.time_yesterday_at, timeStr)
            HistoryDateBucket.LAST_7_DAYS -> "${SimpleDateFormat("EEE", locale).format(date)} $timeStr"
            HistoryDateBucket.OLDER -> "${formatOlderDate(timestampMillis, nowMillis, locale)} $timeStr"
        }
    }

    fun formatRelativeAge(
        context: Context,
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val diffSec = ((nowMillis - timestampMillis).coerceAtLeast(0L)) / 1000L
        return when {
            diffSec < 60L -> context.getString(R.string.time_just_now)
            diffSec < 3600L -> {
                val mins = (diffSec / 60L).toInt()
                context.resources.getQuantityString(R.plurals.time_minutes_ago, mins, mins)
            }
            diffSec < 86400L -> {
                val hrs = (diffSec / 3600L).toInt()
                context.resources.getQuantityString(R.plurals.time_hours_ago, hrs, hrs)
            }
            else -> {
                val days = (diffSec / 86400L).toInt()
                context.resources.getQuantityString(R.plurals.time_days_ago, days, days)
            }
        }
    }

    private fun timePatternFor(context: Context, locale: Locale): String {
        return if (DateFormat.is24HourFormat(context)) {
            "HH:mm"
        } else {
            DateFormat.getBestDateTimePattern(locale, "hm")
        }
    }

    private fun formatOlderDate(timestampMillis: Long, nowMillis: Long, locale: Locale): String {
        val itemCal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val skeleton = if (itemCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR)) "MMMd" else "yMMMd"
        val pattern = DateFormat.getBestDateTimePattern(locale, skeleton)
        return SimpleDateFormat(pattern, locale).format(Date(timestampMillis))
    }

    private fun startOfDayMillis(timeMillis: Long): Long {
        return Calendar.getInstance().apply {
            timeInMillis = timeMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun addDaysMillis(baseStartOfDay: Long, days: Int): Long {
        return Calendar.getInstance().apply {
            timeInMillis = baseStartOfDay
            add(Calendar.DAY_OF_YEAR, days)
        }.timeInMillis
    }
}
