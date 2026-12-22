package cn.rommel.runscore

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.UUID

@Composable
fun RunEditor(run: Run?, initial: LocalDate, model: RunModel, close: () -> Unit) {
    val context = LocalContext.current
    val imported = run?.imported == true
    var date by remember { mutableStateOf(initial) }
    var time by remember { mutableStateOf(run?.let { LocalTime.parse(it.clock) }
        ?: LocalTime.now().let { if (it.toSecondOfDay() < 1800) LocalTime.MIDNIGHT
            else it.minusMinutes(30).withSecond(0).withNano(0) }) }
    var distance by remember { mutableStateOf(run?.distance?.let { km(it) }.orEmpty()) }
    var minutes by remember { mutableStateOf(run?.let { (it.seconds / 60).toString() }.orEmpty()) }
    var treadmill by remember { mutableStateOf(run?.treadmill ?: false) }
    var error by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    val conflict = run != null && model.days[initial]?.conflicts?.contains(run.id) == true
    val editable = !imported || run?.meters == null

    fun save() {
        val meters = distance.toBigDecimalOrNull()?.movePointRight(3)?.toDouble()
        val duration = minutes.toLongOrNull()
        val start = date.atTime(time).atZone(ZoneId.systemDefault()).toInstant()
        when {
            !editable -> close()
            meters == null || meters !in 1.0..999999.0 || !Regex("""\d+(\.\d{1,3})?""").matches(distance) ->
                error = "距离需为 0.001 至 999.999 km，最多三位小数"
            imported -> { model.save(run!!.copy(correction = meters)); close() }
            duration == null || duration !in 1L..1440L -> error = "请输入 1 至 1440 分钟"
            start > Instant.now() -> error = "开始时间不能晚于现在"
            else -> {
                model.save(Run(run?.id ?: UUID.randomUUID().toString(), date.toEpochDay(),
                    start.toEpochMilli(), duration * 60, meters, treadmill))
                close()
            }
        }
    }

    AlertDialog(onDismissRequest = close,
        title = { Text(if (deleting) "删除这次跑步？" else if (run == null) "记录跑步" else "核对跑步") },
        text = {
            if (deleting) Text("删除后会重新计算当天分数。")
            else Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!imported) {
                    Row {
                        TextButton(onClick = {
                            DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d) },
                                date.year, date.monthValue - 1, date.dayOfMonth).apply {
                                datePicker.maxDate = System.currentTimeMillis()
                            }.show()
                        }) { Text(date.toString()) }
                        TextButton(onClick = {
                            TimePickerDialog(context, { _, h, m -> time = LocalTime.of(h, m) },
                                time.hour, time.minute, true).show()
                        }) { Text("开始 " + time.format(DateTimeFormatter.ofPattern("HH:mm"))) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilterChip(!treadmill, { treadmill = false }, { Text("户外跑步") })
                        FilterChip(treadmill, { treadmill = true }, { Text("跑步机") })
                    }
                } else {
                    Text("$date  ${run!!.clock} · ${duration(run.seconds)}（含暂停）")
                    Note("小米运动健康的记录请在来源中更正。缺少距离时可在此补全。")
                }
                OutlinedTextField(distance, { distance = it.replace(',', '.') },
                    Modifier.fillMaxWidth(), enabled = editable, singleLine = true,
                    label = { Text("距离（km）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                if (!imported) OutlinedTextField(minutes, { minutes = it },
                    Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("时长（分钟）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                if (conflict) {
                    Note("时段重叠，暂停计分。若为同一次跑步，请删除手动记录或在来源中更正。")
                    OutlinedButton(onClick = { model.save(run!!.copy(keepOverlap = true)); close() }) {
                        Text("是不同跑步，保留两次")
                    }
                }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                if (run != null && !imported) TextButton(onClick = { deleting = true }) {
                    Text("删除记录", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = {
            if (deleting) { model.delete(run!!); close() } else save()
        }) { Text(if (deleting) "确认删除" else if (editable) "保存" else "完成") } },
        dismissButton = { TextButton(onClick = close) { Text("取消") } })
}
