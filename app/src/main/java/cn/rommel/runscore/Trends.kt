package cn.rommel.runscore

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

@Composable
fun Trends(days: Map<LocalDate, Summary>, start: LocalDate, today: LocalDate, select: (LocalDate) -> Unit) {
    val context = LocalContext.current
    var preset by rememberSaveable { mutableIntStateOf(0) }
    var customFirst by rememberSaveable { mutableLongStateOf(today.minusDays(29).toEpochDay()) }
    var customLast by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var metric by rememberSaveable { mutableIntStateOf(0) }
    val last = if (preset == 3) LocalDate.ofEpochDay(customLast).coerceAtMost(today) else today
    val first = when (preset) {
        0 -> today.minusDays(6)
        1 -> today.minusDays(29)
        2 -> start
        else -> LocalDate.ofEpochDay(customFirst)
    }.coerceAtMost(last)
    val stats = remember(days, first, last) { historyStats(days, first, last) }

    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel {
            Choices(listOf("近7天", "近30天", "起算至今", "自选"), preset) { preset = it }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = {
                    context.pickDate(first, max = last) {
                        customFirst = it.toEpochDay()
                        customLast = last.toEpochDay()
                        preset = 3
                    }
                }) { Text(first.toString()) }
                Note("至")
                TextButton(onClick = {
                    context.pickDate(last, min = first) {
                        customFirst = first.toEpochDay()
                        customLast = it.toEpochDay()
                        preset = 3
                    }
                }) { Text(last.toString()) }
            }
            Text("区间合计    ${scoreText(stats.score)} 分   ·   ${km(stats.meters)} km",
                color = Pine, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Note("${duration(stats.seconds)}   ·   已计 ${stats.points.size} 天   ·   待计 ${stats.unscored} 天")
            Spacer(Modifier.height(4.dp))
            Choices(listOf("累计分", "每日分", "公里", "分钟"), metric) { metric = it }
            if (stats.points.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
                    Note("这段时间还没有已计分的记录")
                }
            } else {
                key(stats) { TrendPlot(stats, metric, select) }
            }
        }
        Note("点图查看当天数值，点日期查看明细。累计分从所选区间的第一天开始算。虚线跨过未计分的日期。")
        Spacer(Modifier.height(12.dp))
    }
}

private fun DailyPoint.value(metric: Int) = when (metric) {
    0 -> runningTotal
    1 -> daily
    2 -> meters / 1000
    else -> seconds / 60.0
}

@Composable
private fun TrendPlot(stats: HistoryStats, metric: Int, select: (LocalDate) -> Unit) {
    val points = stats.points
    var focus by remember { mutableIntStateOf(points.lastIndex) }
    val selected = points[focus]
    val max = ceil(points.maxOf { it.value(metric) }).coerceAtLeast(0.0)
    val min = floor(points.minOf { it.value(metric) }).coerceAtMost(0.0)
    val top = if (max == min) max + 1 else max
    val span = stats.last.toEpochDay() - stats.first.toEpochDay()
    fun fraction(point: DailyPoint) = if (span == 0L) 0.5f
        else (point.date.toEpochDay() - stats.first.toEpochDay()).toFloat() / span
    val format = DateTimeFormatter.ofPattern(if (stats.first.year == stats.last.year) "M/d" else "yy/M/d")
    val label = when (metric) {
        2 -> km(selected.meters) + " km"
        3 -> duration(selected.seconds)
        else -> scoreText(selected.value(metric)) + " 分"
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { select(selected.date) }) { Text("${selected.date}  ›") }
        Spacer(Modifier.weight(1f))
        Text(label, color = Green, fontWeight = FontWeight.Bold)
    }
    Row(Modifier.fillMaxWidth().height(166.dp)) {
        Column(Modifier.fillMaxHeight().padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End) {
            for (i in 0..4) {
                val value = top - (top - min) * i / 4
                Text(String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.'),
                    color = Muted, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }
        Canvas(Modifier.weight(1f).fillMaxHeight().padding(8.dp)
            .pointerInput(stats) {
                detectTapGestures { pos ->
                    focus = points.indices.minBy { abs(fraction(points[it]) * size.width - pos.x) }
                }
            }) {
            fun y(value: Double) = ((top - value) / (top - min)).toFloat() * size.height
            fun xy(point: DailyPoint) = Offset(size.width * fraction(point), y(point.value(metric)))
            repeat(5) {
                val height = size.height * it / 4
                drawLine(Color(0xffe3eae4), Offset(0f, height), Offset(size.width, height), 1.dp.toPx())
            }
            drawLine(Color(0xffadc1b7), Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 1.dp.toPx())
            val x = xy(selected).x
            drawLine(Green.copy(alpha = .28f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
            val dashed = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx()))
            points.forEachIndexed { i, point ->
                if (i > 0) {
                    val previous = points[i - 1]
                    val gap = previous.date.plusDays(1) != point.date
                    drawLine(if (gap) Green.copy(alpha = .52f) else Green, xy(previous), xy(point),
                        2.dp.toPx(), StrokeCap.Round, if (gap) dashed else null)
                }
                drawCircle(Green, if (points.size > 40) 1.6.dp.toPx() else 3.3.dp.toPx(), xy(point))
            }
            drawCircle(Pine, 6.dp.toPx(), xy(selected))
            drawCircle(Lime, 3.5.dp.toPx(), xy(selected))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Note(stats.first.format(format))
        if (span > 1) Note(stats.first.plusDays(span / 2).format(format))
        if (span > 0) Note(stats.last.format(format))
    }
}
