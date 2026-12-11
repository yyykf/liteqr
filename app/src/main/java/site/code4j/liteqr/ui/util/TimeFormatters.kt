package site.code4j.liteqr.ui.util

import android.content.Context
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class HistoryDateBucket(val title: String) {
    TODAY("今天"),
    YESTERDAY("昨天"),
    LAST_7_DAYS("近 7 天"),
    OLDER("更早"),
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
        val is24h = DateFormat.is24HourFormat(context)
        val timePattern = if (is24h) "HH:mm" else "a h:mm"
        val date = Date(timestampMillis)
        val locale = Locale.getDefault()

        return when (bucket) {
            HistoryDateBucket.TODAY,
            HistoryDateBucket.YESTERDAY -> SimpleDateFormat(timePattern, locale).format(date)
            HistoryDateBucket.LAST_7_DAYS -> {
                val weekday = weekdayLabel(timestampMillis)
                "$weekday ${SimpleDateFormat(timePattern, locale).format(date)}"
            }
            HistoryDateBucket.OLDER -> {
                val itemCal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
                val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
                val pattern = if (itemCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR)) {
                    "M月d日"
                } else {
                    "yyyy年M月d日"
                }
                SimpleDateFormat(pattern, locale).format(date)
            }
        }
    }

    fun formatDetailTimestamp(
        context: Context,
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val bucket = bucketFor(timestampMillis, nowMillis)
        val is24h = DateFormat.is24HourFormat(context)
        val timeStr = SimpleDateFormat(if (is24h) "HH:mm" else "a h:mm", Locale.getDefault())
            .format(Date(timestampMillis))
        return when (bucket) {
            HistoryDateBucket.TODAY -> "今天 $timeStr"
            HistoryDateBucket.YESTERDAY -> "昨天 $timeStr"
            HistoryDateBucket.LAST_7_DAYS -> "${weekdayLabel(timestampMillis)} $timeStr"
            HistoryDateBucket.OLDER -> {
                val itemCal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
                val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
                val datePart = if (itemCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR)) {
                    SimpleDateFormat("M月d日", Locale.getDefault()).format(Date(timestampMillis))
                } else {
                    SimpleDateFormat("yyyy年M月d日", Locale.getDefault()).format(Date(timestampMillis))
                }
                "$datePart $timeStr"
            }
        }
    }

    fun formatRelativeAge(timestampMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val diffSec = ((nowMillis - timestampMillis).coerceAtLeast(0L)) / 1000L
        return when {
            diffSec < 60L -> "刚刚"
            diffSec < 3600L -> "${diffSec / 60L} 分钟前"
            diffSec < 86400L -> "${diffSec / 3600L} 小时前"
            else -> "${diffSec / 86400L} 天前"
        }
    }

    private fun weekdayLabel(timestampMillis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "周一"
            Calendar.TUESDAY -> "周二"
            Calendar.WEDNESDAY -> "周三"
            Calendar.THURSDAY -> "周四"
            Calendar.FRIDAY -> "周五"
            Calendar.SATURDAY -> "周六"
            else -> "周日"
        }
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
