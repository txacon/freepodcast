package com.freepodcast.ui.components

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.freepodcast.R
import com.freepodcast.core.settings.BufferProfile
import com.freepodcast.core.system.OemVendor
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class CompactDateBucket {
    NONE,
    TODAY,
    YESTERDAY,
    SAME_YEAR,
    OTHER_YEAR,
}

data class GridSwapResult(
    val targetIndex: Int,
    val colStep: Int,
    val rowStep: Int,
)

fun classifyCompactDateBucket(
    timestampMs: Long,
    nowMs: Long,
    timeZone: TimeZone = TimeZone.getDefault(),
): CompactDateBucket {
    if (timestampMs <= 0L) return CompactDateBucket.NONE
    val nowCal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMs }
    val targetCal = Calendar.getInstance(timeZone).apply { timeInMillis = timestampMs }
    val sameYear = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR)
    if (sameYear && nowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)) {
        return CompactDateBucket.TODAY
    }
    val yesterdayCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    val isYesterday = yesterdayCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
        yesterdayCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)
    return when {
        isYesterday -> CompactDateBucket.YESTERDAY
        sameYear -> CompactDateBucket.SAME_YEAR
        else -> CompactDateBucket.OTHER_YEAR
    }
}

@Composable
fun formatCompactEpisodeDate(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    val context = LocalContext.current
    val todayLabel = stringResource(R.string.date_today)
    val yesterdayLabel = stringResource(R.string.date_yesterday)
    return remember(timestampMs, todayLabel, yesterdayLabel, context) {
        when (classifyCompactDateBucket(timestampMs, System.currentTimeMillis())) {
            CompactDateBucket.NONE -> ""
            CompactDateBucket.TODAY -> todayLabel
            CompactDateBucket.YESTERDAY -> yesterdayLabel
            CompactDateBucket.SAME_YEAR -> DateUtils.formatDateTime(
                context,
                timestampMs,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH,
            )
            CompactDateBucket.OTHER_YEAR -> DateUtils.formatDateTime(
                context,
                timestampMs,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH,
            )
        }
    }
}

@StringRes
fun OemVendor.batteryGuidanceRes(): Int = when (this) {
    OemVendor.HONOR_HUAWEI -> R.string.oem_battery_banner_body_honor
    OemVendor.XIAOMI -> R.string.oem_battery_banner_body_xiaomi
    OemVendor.SAMSUNG -> R.string.oem_battery_banner_body_samsung
    OemVendor.OPPO_REALME_ONEPLUS -> R.string.oem_battery_banner_body_oppo
    OemVendor.VIVO, OemVendor.OTHER -> R.string.oem_battery_banner_body_generic
}

@StringRes
fun BufferProfile.labelRes(): Int = when (this) {
    BufferProfile.BATTERY_SAVER -> R.string.settings_buffer_battery
    BufferProfile.LOW_COVERAGE -> R.string.settings_buffer_low_coverage
    BufferProfile.LOW_DATA -> R.string.settings_buffer_low_data
}

fun formatBytesMb(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}

fun formatCompactStorageSize(bytes: Long): String = when {
    bytes <= 0L -> "0 KB"
    bytes < 1024L * 1024L -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

fun formatSpeedBytesPerSec(bytesPerSecond: Long): String {
    if (bytesPerSecond <= 0L) return "0 KB"
    if (bytesPerSecond >= 1024L * 1024L) {
        return String.format(Locale.US, "%.1f MB", bytesPerSecond / (1024.0 * 1024.0))
    }
    val kb = (bytesPerSecond / 1024L).coerceAtLeast(1L)
    return "$kb KB"
}

fun computeDownloadPercent(bytesDownloaded: Long, bytesTotal: Long): Int? {
    if (bytesTotal <= 0L) return null
    if (bytesDownloaded <= 0L) return 0
    if (bytesDownloaded >= bytesTotal) return 100
    return ((bytesDownloaded * 100L) / bytesTotal).toInt().coerceIn(0, 100)
}

fun formatCompactHoursMinutes(totalMinutes: Long): String {
    val clamped = totalMinutes.coerceAtLeast(0L)
    val hours = clamped / 60L
    val mins = clamped % 60L
    return when {
        hours > 0L && mins > 0L -> "${hours}h ${mins}m"
        hours > 0L -> "${hours}h"
        else -> "${mins}m"
    }
}

fun <T> moveListItem(items: List<T>, fromIndex: Int, toIndex: Int): List<T> {
    if (items.isEmpty()) return items
    if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) return items
    val mutable = items.toMutableList()
    val moved = mutable.removeAt(fromIndex)
    mutable.add(toIndex, moved)
    return mutable
}

fun computeGridSwap(
    currentIndex: Int,
    itemCount: Int,
    columns: Int,
    colDelta: Int,
    rowDelta: Int,
): GridSwapResult? {
    if (itemCount <= 1 || columns <= 0 || currentIndex !in 0 until itemCount) return null
    if (colDelta == 0 && rowDelta == 0) return null

    val curCol = currentIndex % columns
    val curRow = currentIndex / columns
    val maxRow = (itemCount - 1) / columns
    val targetCol = (curCol + colDelta).coerceIn(0, columns - 1)
    val targetRow = (curRow + rowDelta).coerceIn(0, maxRow)
    val targetIndex = (targetRow * columns + targetCol).coerceIn(0, itemCount - 1)
    if (targetIndex == currentIndex) return null

    val newCol = targetIndex % columns
    val newRow = targetIndex / columns
    return GridSwapResult(
        targetIndex = targetIndex,
        colStep = newCol - curCol,
        rowStep = newRow - curRow,
    )
}
