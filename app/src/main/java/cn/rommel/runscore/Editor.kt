package cn.rommel.runscore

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
fun RunEditor(
    run: Run?, initial: LocalDate, model: RunModel,
    draft: RunDraft? = null, onImported: (LocalDate) -> Unit = {}, close: () -> Unit
) {
    val context = LocalContext.current
    val imported = run?.imported == true
    var date by remember { mutableStateOf(draft?.date ?: initial) }
    var hasDate by remember { mutableStateOf(draft == null || draft.date != null) }
    var hasTime by remember { mutableStateOf(draft == null || draft.clock != null) }
    var time by remember { mutableStateOf(draft?.clock ?: run?.let { LocalTime.parse(it.clock) }
        ?: LocalTime.now().let { if (it.toSecondOfDay() < 1800) LocalTime.MIDNIGHT
            else it.minusMinutes(30).withSecond(0).withNano(0) }) }
    var distance by remember { mutableStateOf(draft?.kilometers ?: run?.distance?.let { km(it) }.orEmpty()) }
    val totalSeconds = draft?.seconds?.toLong() ?: run?.seconds
    var minutes by remember { mutableStateOf(totalSeconds?.let { (it / 60).toString() }.orEmpty()) }
    var seconds by remember { mutableStateOf(((totalSeconds ?: 0L) % 60L).toString()) }
    var treadmill by remember { mutableStateOf(draft?.treadmill ?: run?.treadmill ?: false) }
    var error by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    val conflict = run != null && model.days[initial]?.conflicts?.contains(run.id) == true
    val editable = !imported || run?.meters == null

    fun save() {
        val meters = distance.toBigDecimalOrNull()?.movePointRight(3)?.toDouble()
        val mins = minutes.toLongOrNull()
        val secs = seconds.ifBlank { "0" }.toLongOrNull()
        val start = date.atTime(time).atZone(ZoneId.systemDefault()).toInstant()
        when {
            !editable -> close()
            !hasDate || !hasTime -> error = "请补充日期和开始时间"
            meters == null || meters !in 1.0..999999.0 || !Regex("""\d+(\.\d{1,3})?""").matches(distance) ->
                error = "距离需为 0.001 至 999.999 km，最多三位小数"
            imported -> { model.save(run!!.copy(correction = meters)); close() }
            mins == null || mins !in 0L..1440L || secs == null || secs !in 0L..59L ||
                mins * 60 + secs !in 1L..86400L -> error = "时长应在 1 秒到 24 小时之间，秒数为 0 至 59"
            start > Instant.now() -> error = "开始时间不能晚于现在"
            draft != null && model.alreadyRecorded(start.toEpochMilli()) ->
                error = "这个开始时间已有记录，请到历史页核对，避免重复导入。"
            else -> {
                model.save(Run(run?.id ?: UUID.randomUUID().toString(), date.toEpochDay(),
                    start.toEpochMilli(), mins * 60 + secs, meters, treadmill))
                if (draft != null) onImported(date)
                close()
            }
        }
    }

    AlertDialog(onDismissRequest = close,
        title = { Text(when {
            deleting -> "删除这次跑步？"
            draft != null -> "核对截图信息"
            run == null -> "记录跑步"
            else -> "核对跑步"
        }) },
        text = {
            if (deleting) Text("删除后会重新计算当天分数。")
            else Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!imported) {
                    if (draft != null) Note("请核对识别结果，保存后可以修改。不会保存截图。")
                    Row {
                        TextButton(onClick = {
                            context.pickDate(date.coerceAtMost(model.today)) { date = it; hasDate = true }
                        }) { Text(if (hasDate) date.toString() else "选择日期") }
                        TextButton(onClick = {
                            TimePickerDialog(context, { _, h, m -> time = LocalTime.of(h, m); hasTime = true },
                                time.hour, time.minute, true).show()
                        }) { Text(if (hasTime) "开始 " + time.format(DateTimeFormatter.ofPattern("HH:mm")) else "选择时间") }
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
                if (!imported) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(minutes, { minutes = it }, Modifier.weight(1.25f), singleLine = true,
                        label = { Text("时长（分）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(seconds, { seconds = it }, Modifier.weight(1f), singleLine = true,
                        label = { Text("秒") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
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
