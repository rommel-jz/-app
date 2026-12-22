package cn.rommel.runscore

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

data class DailyPoint(
    val date: LocalDate,
    val daily: Double,
    val runningTotal: Double,
    val meters: Double,
    val seconds: Long
)

data class HistoryStats(val first: LocalDate, val last: LocalDate, val points: List<DailyPoint>) {
    val score = points.lastOrNull()?.runningTotal ?: 0.0
    val meters = points.sumOf { it.meters }
    val seconds = points.sumOf { it.seconds }
    val unscored = ChronoUnit.DAYS.between(first, last).toInt() + 1 - points.size
}

// Sum only settled days, in date order. Unknown days never contribute a negative point.
fun historyStats(days: Map<LocalDate, Summary>, first: LocalDate, last: LocalDate): HistoryStats {
    require(first <= last)
    var total = 0.0
    val points = days.values.filter { it.date in first..last && it.score != null }
        .sortedBy { it.date }.map { day ->
            val score = checkNotNull(day.score)
            total += score
            DailyPoint(day.date, score, total, day.meters, day.seconds)
        }
    return HistoryStats(first, last, points)
}

fun calendarWeeks(month: YearMonth): List<List<LocalDate?>> {
    val offset = month.atDay(1).dayOfWeek.value - 1
    val size = ((month.lengthOfMonth() + offset + 6) / 7) * 7
    return List(size) { index ->
        val day = index + 1 - offset
        if (day in 1..month.lengthOfMonth()) month.atDay(day) else null
    }.chunked(7)
}
