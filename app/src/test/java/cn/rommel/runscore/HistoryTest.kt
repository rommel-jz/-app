package cn.rommel.runscore

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class HistoryTest {
    private val today = LocalDate.of(2026, 1, 2)
    private fun run(date: LocalDate, meters: Double?) = Run(
        date.toString(), date.toEpochDay(), date.toEpochDay() * 86400000L, 1800, meters, false
    )

    @Test fun inclusivePeriodSkipsUnconfirmedAndIncompleteDays() {
        val data = summaries(today, listOf(
            run(today.minusDays(5), 1600.0),
            run(today.minusDays(4), 3500.0),
            run(today.minusDays(2), null),
            run(today, 5000.0)
        ), listOf(CheckedDay(today.minusDays(1).toEpochDay(), true)), false)
        val period = historyStats(data, today.minusDays(4), today)
        assertEquals(0.5, period.score, 0.0)
        assertEquals(8500.0, period.meters, 0.0)
        assertEquals(3600L, period.seconds)
        assertEquals(2, period.unscored)
        assertEquals(listOf(0.5, -1.0, 1.0), period.points.map { it.daily })
        assertEquals(listOf(0.5, -0.5, 0.5), period.points.map { it.runningTotal })
        assertEquals(-1.0, historyStats(data, today.minusDays(1), today.minusDays(1)).score, 0.0)
    }

    @Test fun emptyPeriodDoesNotInventNegativeScores() {
        val stats = historyStats(emptyMap(), today.minusDays(89), today)
        assertEquals(90, stats.unscored)
        assertTrue(stats.points.isEmpty())
        assertEquals(0.0, stats.score, 0.0)
    }

    @Test fun calendarUsesMondayFirstAndIncludesLeapDayAndSixthRow() {
        val leap = calendarWeeks(YearMonth.of(2024, 2))
        assertEquals(LocalDate.of(2024, 2, 1), leap.first()[3])
        assertEquals(29, leap.flatten().filterNotNull().size)
        assertEquals(LocalDate.of(2024, 2, 29), leap.last()[3])
        val six = calendarWeeks(YearMonth.of(2025, 3))
        assertEquals(6, six.size)
        assertEquals(LocalDate.of(2025, 3, 31), six.last()[0])
        assertNull(six.last()[1])
    }
}
