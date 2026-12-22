package cn.rommel.runscore

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class MiSource(val prefix: String, val label: String) {
    DETAIL("detail:", "小米详情"), NOTICE("notice:", "小米通知")
}

val Run.miSource: MiSource?
    get() = MiSource.entries.firstOrNull { id.startsWith(it.prefix) }

private val running = Regex("户外跑步?|室内跑步?|跑步机|室外跑步?")
private val notAResult = Regex("运动中|跑步中|已暂停|进行中|累计|总里程|今日汇总|周报|月报|目标达成|骑行|步行|健走|徒步|游泳")
private val distanceKm = Regex("""(?<![\d./:])(\d{1,3}(?:\.\d{1,3})?)\s*(?:公里|千米|km)(?!\s*(?:/|每小时|h))""", RegexOption.IGNORE_CASE)
private val dateTime = Regex("""(20\d{2})[年./-](\d{1,2})[月./-](\d{1,2})日?[，,\s]+(\d{1,2}):([0-5]\d)(?!:)""")
private val elapsed = Regex("""(?<![\d:])(\d{1,2}):([0-5]\d):([0-5]\d)(?!\d)""")
private val chineseElapsed = Regex("""(?:时长|用时|耗时)[:：]?(?:(\d{1,2})小时)?(\d{1,3})分(?:钟)?(?:(\d{1,2})秒)?""")

// The clock on the device and the notification posting time can differ from the
// start of a watch workout, especially when a watch reconnects the next day.
fun parseMiRun(
    fields: List<String>, source: MiSource, now: Instant, zone: ZoneId = ZoneId.systemDefault()
): Run? {
    val text = fields.joinToString(" ").replace('：', ':').replace(Regex("""\s+"""), " ")
    val compact = text.replace(" ", "")
    if (notAResult.containsMatchIn(compact)) return null
    val type = running.findAll(compact).map { it.value }.distinct().singleOrNull() ?: return null
    if (source == MiSource.DETAIL && "运动时长" !in compact && "跑步时长" !in compact) return null
    if (source == MiSource.NOTICE && listOf("完成", "已结束", "运动结束", "跑步结束", "运动记录")
            .none { it in compact }) return null

    val meters = distanceKm.findAll(text).map {
        it.groupValues[1].toBigDecimal().movePointRight(3).toDouble()
    }.distinct().singleOrNull()?.takeIf { it in 1.0..999999.0 } ?: return null
    val stamp = dateTime.findAll(text).map { it.groupValues }.distinct().singleOrNull() ?: return null
    val date = runCatching { LocalDate.of(stamp[1].toInt(), stamp[2].toInt(), stamp[3].toInt()) }
        .getOrNull() ?: return null
    val clock = runCatching { LocalTime.of(stamp[4].toInt(), stamp[5].toInt()) }.getOrNull() ?: return null
    val start = date.atTime(clock).atZone(zone).toInstant()
    if (start > now) return null
    val durations = elapsed.findAll(text).map { (it.groupValues[1].toLong() * 60 +
        it.groupValues[2].toLong()) * 60 + it.groupValues[3].toLong() }.toList()
    val seconds = if (durations.isNotEmpty()) durations.distinct().singleOrNull() else {
        chineseElapsed.findAll(compact).map { match ->
            val (hours, minutes, secs) = match.destructured
            (hours.toLongOrNull() ?: 0L) * 3600 + minutes.toLong() * 60 + (secs.toLongOrNull() ?: 0L)
        }.distinct().singleOrNull()
    } ?: return null
    if (seconds !in 1L..86400L) return null
    return Run(
        id = source.prefix + start.epochSecond / 60, day = date.toEpochDay(),
        start = start.toEpochMilli(), seconds = seconds, meters = meters,
        treadmill = type.startsWith("室内") || type == "跑步机",
        clock = clock.format(DateTimeFormatter.ofPattern("HH:mm"))
    )
}

enum class ImportOutcome { SAVED, EXISTS, CONFLICT }

fun checkIncoming(run: Run, existing: List<Run>): ImportOutcome {
    if (existing.any { it.id == run.id || it.start / 60000 == run.start / 60000 }) return ImportOutcome.EXISTS
    return if (existing.any { it.overlaps(run) }) ImportOutcome.CONFLICT else ImportOutcome.SAVED
}
