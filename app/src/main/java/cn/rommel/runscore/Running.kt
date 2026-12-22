package cn.rommel.runscore

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Entity(tableName = "runs")
data class Run(
    @PrimaryKey val id: String,
    val day: Long,
    val start: Long,
    val seconds: Long,
    val meters: Double?,
    val treadmill: Boolean,
    val imported: Boolean = false,
    val correction: Double? = null,
    val keepOverlap: Boolean = false,
    val clock: String = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("HH:mm"))
) {
    val distance get() = meters ?: correction
    fun overlaps(other: Run) = id != other.id &&
        start < other.start + other.seconds * 1000 && other.start < start + seconds * 1000
}

@Entity(tableName = "checked_days")
data class CheckedDay(@PrimaryKey val day: Long, val manual: Boolean)

fun points(meters: Double) = when {
    meters >= 5000 -> 1.0
    meters >= 3500 -> 0.5
    meters >= 2000 -> 0.0
    else -> -1.0
}

fun scoreText(value: Double?): String = when (value) {
    null -> "—"
    0.0 -> "0"
    else -> (if (value > 0) "+" else "") + value.toString().removeSuffix(".0")
}

fun km(meters: Double) = String.format(Locale.ROOT, "%.3f", meters / 1000).let {
    if (it.endsWith('0')) it.dropLast(1) else it
}

fun duration(seconds: Long) = if (seconds % 60 == 0L) "${seconds / 60} 分钟"
    else "${seconds / 60} 分 ${seconds % 60} 秒"

fun nextGoal(meters: Double): String {
    val target = listOf(2000, 3500, 5000).firstOrNull { meters < it } ?: return "今日已得满分"
    val gap = kotlin.math.ceil(target - meters)
    return "距 ${scoreText(points(target.toDouble()))} 分还差 " +
        if (gap < 1000) "${gap.toInt()} 米" else "${km(gap)} km"
}

data class Summary(
    val date: LocalDate,
    val runs: List<Run>,
    val conflicts: Set<String>,
    val confirmed: Boolean,
    val pending: Boolean
) {
    val meters = runs.sumOf { it.distance ?: 0.0 }
    val seconds = runs.sumOf { it.seconds }
    val status = when {
        conflicts.isNotEmpty() -> "时段重叠，待确认"
        runs.any { it.distance == null } -> "待补全距离"
        pending -> "待同步"
        runs.isEmpty() && confirmed -> "已确认未跑"
        runs.isEmpty() -> "暂无跑步记录"
        else -> null
    }
    val score = if (status == null || (runs.isEmpty() && confirmed && !pending)) points(meters) else null
}

fun summaries(
    today: LocalDate, runs: List<Run>, checks: List<CheckedDay>, syncPending: Boolean
): Map<LocalDate, Summary> {
    val byDate = runs.groupBy { LocalDate.ofEpochDay(it.day) }
    val checked = checks.associateBy { LocalDate.ofEpochDay(it.day) }
    val conflicts = mutableSetOf<String>()
    val ordered = runs.sortedBy { it.start }
    for ((i, run) in ordered.withIndex()) {
        for (j in i + 1 until ordered.size) {
            val other = ordered[j]
            if (other.start >= run.start + run.seconds * 1000) break
            if (!run.keepOverlap && !other.keepOverlap && run.overlaps(other)) {
                conflicts.add(run.id)
                conflicts.add(other.id)
            }
        }
    }
    val dates = (0L..29L).map { today.minusDays(it) } + byDate.keys + checked.keys
    return dates.distinct().sortedDescending().associateWith { date ->
        val items = byDate[date].orEmpty()
        val confirmed = date < today && date in checked
        Summary(date, items, items.map { it.id }.filter { it in conflicts }.toSet(), confirmed,
            syncPending && !date.isBefore(today.minusDays(SYNC_DAYS - 1)) &&
                checked[date]?.manual != true && (items.isEmpty() || items.any { it.imported }))
    }
}
