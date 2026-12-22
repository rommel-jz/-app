package cn.rommel.runscore

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.reflect.KClass

internal val miPackages = setOf("com.mi.health", "com.xiaomi.wearable")
const val SYNC_DAYS = 30L
val healthPermissions = setOf(
    HealthPermission.getReadPermission(ExerciseSessionRecord::class),
    HealthPermission.getReadPermission(DistanceRecord::class)
)

private suspend fun <T : Record> HealthConnectClient.readXiaomi(
    type: KClass<T>, from: Instant, to: Instant, sources: Set<String> = miPackages
): List<T> {
    val items = mutableListOf<T>()
    var token: String? = null
    do {
        val page = readRecords(ReadRecordsRequest(
            recordType = type,
            timeRangeFilter = TimeRangeFilter.between(from, to),
            dataOriginFilter = sources.map { DataOrigin(it) }.toSet(),
            pageToken = token
        ))
        items.addAll(page.records.filter { it.metadata.dataOrigin.packageName in sources })
        token = page.pageToken
    } while (token != null)
    return items
}

data class Segment(val start: Instant, val end: Instant, val meters: Double)

fun reliableDistance(start: Instant, end: Instant, segments: List<Segment>): Double? {
    var cursor = start
    var total = 0.0
    for (segment in segments.sortedBy { it.start }) {
        if (segment.end <= start || segment.start >= end) continue
        if (segment.start < cursor || segment.end > end || segment.end <= segment.start) return null
        total += segment.meters
        cursor = segment.end
    }
    return total.takeIf { it.isFinite() && it > 0 }
}

data class HealthResult(val runs: List<Run>, val sessions: Int)

suspend fun readHealth(context: Context, first: LocalDate, today: LocalDate): HealthResult {
    val client = HealthConnectClient.getOrCreate(context)
    if (!client.permissionController.getGrantedPermissions().containsAll(healthPermissions)) {
        throw SecurityException()
    }
    val zone = ZoneId.systemDefault()
    val from = first.atStartOfDay(zone).toInstant()
    val sessions = client.readXiaomi(ExerciseSessionRecord::class, from, Instant.now())
    val runs = sessions.mapNotNull { session ->
        val treadmill = session.exerciseType == ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL
        if (!treadmill && session.exerciseType != ExerciseSessionRecord.EXERCISE_TYPE_RUNNING) {
            return@mapNotNull null
        }
        val start = session.startTime
        val end = session.endTime
        val local = start.atZone(session.startZoneOffset ?: zone)
        if (local.toLocalDate() !in first..today) return@mapNotNull null
        val source = session.metadata.dataOrigin.packageName
        val parts = client.readXiaomi(DistanceRecord::class, start, end, setOf(source)).map {
            Segment(it.startTime, it.endTime, it.distance.inMeters)
        }
        Run(
            id = "$source:${session.metadata.id}",
            day = local.toLocalDate().toEpochDay(),
            start = start.toEpochMilli(),
            seconds = Duration.between(start, end).seconds,
            meters = reliableDistance(start, end, parts),
            treadmill = treadmill,
            imported = true,
            clock = local.format(DateTimeFormatter.ofPattern("HH:mm"))
        )
    }
    return HealthResult(runs.sortedBy { it.meters == null }.distinctBy { it.start / 60000 }, sessions.size)
}
