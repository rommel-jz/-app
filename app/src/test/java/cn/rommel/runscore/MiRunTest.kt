package cn.rommel.runscore

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class MiRunTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = Instant.parse("2026-01-05T00:00:00Z")
    private val detail = listOf("小米运动健康 | 户外跑步", "3.67", "公里", "2026/1/3", "23:55", "00:24:36", "运动时长")
    private val notice = listOf("户外跑步已完成", "2026/01/03 23:55  距离 3.67 km，用时24分36秒")
    private fun parse(fields: List<String>, source: MiSource = MiSource.DETAIL) =
        parseMiRun(fields, source, now, zone)

    @Test fun watchUsesActualStartEvenAfterDelayedSync() {
        val run = parse(notice, MiSource.NOTICE)!!
        assertEquals(LocalDate.of(2026, 1, 3).toEpochDay(), run.day)
        assertEquals("23:55", run.clock)
        assertEquals(1476L, run.seconds)
        assertEquals(3670.0, run.meters)
        assertFalse(run.treadmill)
    }

    @Test fun detailAndNotificationAreOneRun() {
        val result = parse(detail)!!
        val background = parse(notice, MiSource.NOTICE)!!
        assertEquals(ImportOutcome.SAVED, checkIncoming(result, emptyList()))
        assertEquals(ImportOutcome.EXISTS, checkIncoming(result, listOf(background)))
        assertEquals(ImportOutcome.EXISTS, checkIncoming(background, listOf(result)))
        assertEquals(ImportOutcome.EXISTS, checkIncoming(result, listOf(result)))
        assertEquals(ImportOutcome.EXISTS, checkIncoming(result, listOf(result.copy(id = "manual"))))
        assertEquals(ImportOutcome.CONFLICT, checkIncoming(result, listOf(result.copy(id = "other", start = result.start + 120000))))
    }

    @Test fun genericNotificationsCannotBecomeWorkouts() {
        for (text in listOf("同步完成 12345 步", "户外跑步进行中", "今日累计户外跑步完成", "已完成户外骑行")) {
            assertNull(parse(listOf(text, notice[1]), MiSource.NOTICE))
        }
        assertNull(parse(listOf("跑步已完成 3.67 公里 用时24分钟"), MiSource.NOTICE))
        assertNull(parse(listOf("户外跑步已完成 3.67 公里 用时24分钟"), MiSource.NOTICE))
    }

    @Test fun rejectIncompleteOrAmbiguousPages() {
        assertNull(parse(detail.dropLast(1)))
        assertNull(parse(detail + "5.1公里"))
        assertNull(parse(detail + "2026-01-01 11:20"))
        assertNull(parse(detail + "12:00:00"))
        assertNull(parse(detail.map { it.replace("2026/1/3", "2026/2/30") }))
        assertNull(parse(detail.map { it.replace("2026/1/3", "2026/8/8") }))
    }

    @Test fun indoorWorkoutAndSecondPrecision() {
        val run = parse(listOf("室内跑步", "2026年1月2日 09：10", "5.00 千米", "运动时长", "00:30:19"))!!
        assertTrue(run.treadmill)
        assertEquals(1819L, run.seconds)
        assertEquals(1.0, points(run.distance!!), 0.0)
    }
}
