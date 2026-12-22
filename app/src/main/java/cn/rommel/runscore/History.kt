package cn.rommel.runscore

import android.app.DatePickerDialog
import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

internal fun Context.pickDate(
    initial: LocalDate,
    min: LocalDate? = null,
    max: LocalDate = LocalDate.now(),
    select: (LocalDate) -> Unit
) {
    fun LocalDate.millis() = atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    DatePickerDialog(this, { _, y, m, d -> select(LocalDate.of(y, m + 1, d)) },
        initial.year, initial.monthValue - 1, initial.dayOfMonth).apply {
        datePicker.maxDate = max.millis()
        if (min != null) datePicker.minDate = min.millis()
    }.show()
}

@Composable
fun History(model: RunModel, select: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val today = model.today
    val days = model.days
    val first = model.scoreFrom ?: days.values.filter { it.score != null }.minOfOrNull { it.date } ?: today
    val stats = remember(days, first, today) { historyStats(days, first.coerceAtMost(today), today) }
    var section by rememberSaveable { mutableIntStateOf(0) }
    var monthKey by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val month = YearMonth.parse(monthKey)
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Surface(color = Pine, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("累计总分", color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable {
                        context.pickDate(stats.first, select = model::setStart)
                    }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.DateRange, null, Modifier.size(17.dp), tint = Lime)
                        Text("  ${stats.first} 起算", color = Lime, fontSize = 14.sp)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(scoreText(stats.score) + " 分", color = Lime, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${km(stats.meters)} km", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("已计 ${stats.points.size} 天 · 待计 ${stats.unscored} 天",
                            color = Color(0xffd5e9e0), fontSize = 12.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Choices(listOf("月历", "趋势", "明细"), section) { section = it }
        Spacer(Modifier.height(12.dp))
        when (section) {
            0 -> Column(Modifier.verticalScroll(rememberScrollState())) {
                MonthCalendar(month, today, days, { monthKey = it.toString() }, select)
                Spacer(Modifier.height(12.dp))
                Note("点日期补录或核对。总分从起算日算到今天，空白和待确认的日期暂不计分。")
                Spacer(Modifier.height(20.dp))
            }
            1 -> Trends(days, stats.first, today, select)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)) {
                items(days.values.toList(), key = { it.date.toEpochDay() }) { day ->
                    Panel(Modifier.clickable { select(day.date) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(day.date.toString(), fontWeight = FontWeight.SemiBold)
                                if (day.runs.isNotEmpty()) Note("${km(day.meters)} km  ·  ${duration(day.seconds)}")
                                day.status?.let { Note(it) }
                            }
                            Text(scoreText(day.score) + " 分", color = Green, fontWeight = FontWeight.Bold)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Muted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Choices(options: List<String>, selected: Int, change: (Int) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(Modifier.fillMaxWidth().background(Color(0xffe7ede5), shape).padding(3.dp)) {
        options.forEachIndexed { index, label ->
            val active = index == selected
            Box(Modifier.weight(1f).clip(shape).background(if (active) Color.White else Color.Transparent)
                .clickable { change(index) }.heightIn(min = 40.dp), contentAlignment = Alignment.Center) {
                Text(label, color = if (active) Green else Muted, fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun MonthCalendar(
    month: YearMonth, today: LocalDate, days: Map<LocalDate, Summary>,
    change: (YearMonth) -> Unit, select: (LocalDate) -> Unit
) {
    val context = LocalContext.current
    val current = YearMonth.from(today)
    val monthStats = historyStats(days, month.atDay(1), month.atEndOfMonth())
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = Color.White) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { change(month.minusMonths(1)) }, enabled = month > YearMonth.of(1900, 1)) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上个月")
                }
                TextButton(onClick = {
                    context.pickDate(month.atDay(1)) { change(YearMonth.from(it)) }
                }) { Text("${month.year} 年 ${month.monthValue} 月", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                IconButton(onClick = { change(month.plusMonths(1)) }, enabled = month < current) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下个月")
                }
                Spacer(Modifier.weight(1f))
                if (month != current) TextButton(onClick = { change(current) }) { Text("本月") }
            }
            Row(Modifier.fillMaxWidth()) {
                "一二三四五六日".forEach {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Note(it.toString()) }
                }
            }
            calendarWeeks(month).forEach { week ->
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (date in week) {
                        if (date == null) Spacer(Modifier.weight(1f))
                        else DayCell(date, today, days[date], Modifier.weight(1f), select)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 5.dp), color = Paper)
            Text("全月  ${km(monthStats.meters)} km  ·  ${monthStats.points.size} 天已计  ·  ${scoreText(monthStats.score)} 分",
                Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = Green, fontSize = 14.sp)
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate, today: LocalDate, summary: Summary?, modifier: Modifier, select: (LocalDate) -> Unit
) {
    val score = summary?.score
    val future = date > today
    val pending = score == null && summary != null && (summary.runs.isNotEmpty() || summary.pending)
    val background = when (score) {
        1.0 -> Pine
        0.5 -> Color(0xffcff1ac)
        0.0 -> Color(0xffd9efe9)
        -1.0 -> Color(0xffffe5dc)
        else -> if (pending) Color(0xffffefca) else Color.Transparent
    }
    val ink = when {
        future -> Color(0xffc9cecb)
        score == 1.0 -> Color.White
        score == -1.0 -> Color(0xff983e25)
        else -> Pine
    }
    val label = when {
        future -> ""
        pending -> "待定"
        else -> scoreText(score)
    }
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.clip(shape).background(background)
        .then(if (date == today) Modifier.border(2.dp, Green, shape) else Modifier)
        .clickable(enabled = !future) { select(date) }
        .clearAndSetSemantics { contentDescription = "$date，${summary?.score?.let { "$it 分" } ?: label}" }
        .heightIn(min = 50.dp).padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(date.dayOfMonth.toString(), color = ink, fontSize = 15.sp, lineHeight = 20.sp,
            fontWeight = if (date == today) FontWeight.Bold else FontWeight.Medium)
        Text(label, color = if (label == "—") Color(0xffaab6af) else ink,
            fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
    }
}
