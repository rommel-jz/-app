package cn.rommel.runscore

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class ScreenshotTest {
    @Test fun detailKeepsSecondsAndIgnoresPhoneTimeAndOtherMetrics() {
        val draft = parseScreenshot("""
            09:10 87%
            小米运动健康 | 户外跑步
            3.65 公里
            1234567890
            2025/03/04 07:15
            00:21:32   195 kcal
            运动时长
            5'54" 4000
        """.trimIndent())!!
        assertEquals(LocalDate.of(2025, 3, 4), draft.date)
        assertEquals(LocalTime.of(7, 15), draft.clock)
        assertEquals("3.65", draft.kilometers)
        assertEquals(1292, draft.seconds)
        assertFalse(draft.treadmill)
    }

    @Test fun separatedFieldsAndFullWidthPunctuation() {
        val draft = parseScreenshot("室内跑步\n5.01\n公里\n2025年4月1日\n20：15\n00：29：39")!!
        assertTrue(draft.treadmill)
        assertEquals("5.01", draft.kilometers)
        assertEquals(LocalTime.of(20, 15), draft.clock)
        assertEquals(1779, draft.seconds)
    }

    @Test fun unrelatedOrNonRunningScreensAreRejected() {
        assertNull(parseScreenshot("户外骑行 10.0公里 00:30:10"))
        assertNull(parseScreenshot("跑步提醒\n每日提醒\n通知设置"))
    }

    @Test fun unknownTimestampIsNotGuessed() {
        val draft = parseScreenshot("10:22\n户外跑步\n3.50km\n00:20:43")!!
        assertNull(draft.clock)
        assertNull(draft.date)
    }

    @Test fun numberBesideUnitMayContainTrailingPunctuation() {
        val draft = parseScreenshot("户外跑步\n4.25.\n公里\n00:21:00")!!
        assertEquals("4.25", draft.kilometers)
    }
}
