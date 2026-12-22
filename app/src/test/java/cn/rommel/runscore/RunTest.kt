package cn.rommel.runscore

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class RunTest {
    private val today = LocalDate.of(2026, 12, 22)
    private val epoch = today.toEpochDay()
    private fun sample(id: String, meters: Double?, start: Long = 0) =
        Run(id, epoch, start, 600, meters, false)

    @Test fun boundaries() {
        val examples = mapOf(1999 to -1.0, 2000 to 0.0, 2001 to 0.0, 3499 to 0.0,
            3500 to 0.5, 3501 to 0.5, 4999 to 0.5, 5000 to 1.0, 5001 to 1.0)
        examples.forEach { (meters, score) -> assertEquals(score, points(meters.toDouble()), 0.0) }
        assertEquals("距 +1 分还差 1 米", nextGoal(4999.99))
        assertEquals("今日已得满分", nextGoal(5000.0))
    }

    @Test fun sumBeforeScoring() {
        val records = listOf(sample("a", 1800.0), sample("b", 2100.0, 600000).copy(treadmill = true))
        val day = summaries(today, records, emptyList(), false).getValue(today)
        assertEquals(3900.0, day.meters, 0.0)
        assertEquals(1200L, day.seconds)
        assertEquals(0.5, day.score)
    }

    @Test fun midnightStaysOnStartDate() {
        val start = today.atStartOfDay(ZoneOffset.UTC).minusMinutes(10).toInstant().toEpochMilli()
        val run = sample("a", 5000.0, start).copy(seconds = 1800, day = epoch - 1)
        val days = summaries(today, listOf(run), emptyList(), false)
        assertEquals(1.0, days.getValue(today.minusDays(1)).score)
        assertNull(days.getValue(today).score)
    }

    @Test fun noRunNeedsConfirmation() {
        val days = summaries(today, emptyList(), listOf(CheckedDay(epoch - 1, true), CheckedDay(epoch, true)), false)
        assertNull(days.getValue(today).score)
        assertEquals(-1.0, days.getValue(today.minusDays(1)).score)
        assertNull(days.getValue(today.minusDays(2)).score)
    }

    @Test fun unverifiedDataIsNotScored() {
        val run = sample("a", 5000.0)
        assertNull(summaries(today, listOf(run.copy(imported = true)), emptyList(), true).getValue(today).score)
        assertNull(summaries(today, listOf(run.copy(meters = null)), emptyList(), false).getValue(today).score)
    }

    @Test fun failedHealthReadDoesNotCancelManualScores() {
        val manual = sample("a", 5000.0)
        assertEquals(1.0, summaries(today, listOf(manual), emptyList(), true).getValue(today).score)
    }

    @Test fun overlappingImportsNeedAChoice() {
        val manual = sample("a", 2000.0)
        val imported = sample("b", 3000.0).copy(imported = true)
        fun total(run: Run) = summaries(today, listOf(run, imported), emptyList(), false).getValue(today)
        assertNull(total(manual).score)
        assertEquals(1.0, total(manual.copy(keepOverlap = true)).score)
    }

    @Test fun rejectDailyDistanceAndDuplicateSegments() {
        val start = Instant.EPOCH
        val end = start.plusSeconds(60)
        val segment = Segment(start, end, 123.456)
        assertNull(reliableDistance(start, end, emptyList()))
        assertNull(reliableDistance(start, end, listOf(segment, segment)))
        assertNull(reliableDistance(start, end, listOf(segment.copy(start = start.minusSeconds(1)))))
        assertEquals(123.456, reliableDistance(start, end, listOf(segment)))
    }

    @Test fun reminderRollsOverAtLocalTime() {
        val now = ZonedDateTime.parse("2026-12-22T20:00:00+08:00")
        assertEquals(now.plusDays(1), nextReminder(now, 1200))
        assertEquals(now.plusMinutes(1), nextReminder(now, 1201))
    }

    private fun release(version: String) = """{
        "tag_name":"v$version","draft":false,"prerelease":false,"body":"说明",
        "assets":[{"browser_download_url":"$RELEASES/download/v$version/RunScore-v$version.apk","size":123}]
    }"""

    @Test fun updateUsesNumericVersion() {
        assertEquals("1.10.0", parseRelease(release("1.10.0"), "1.9.9")?.version)
        assertNull(parseRelease(release("1.0.0"), "1.0.0"))
        assertNull(parseRelease(release("1.0.0"), "2.0.0"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectExternalApk() {
        parseRelease(release("1.1.0").replace(RELEASES, "https://example.org"), "1.0.0")
    }
}
