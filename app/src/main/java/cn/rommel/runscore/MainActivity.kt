package cn.rommel.runscore

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val Pine = Color(0xff12473d)
internal val Lime = Color(0xffcefa77)
internal val Green = Color(0xff146955)
internal val Muted = Color(0xff62736d)
internal val Paper = Color(0xfff4f6f1)
internal val dateFormat = DateTimeFormatter.ofPattern("M 月 d 日   EEEE", Locale.CHINA)

class MainActivity : ComponentActivity() {
    private val model: RunModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receiveImage(intent)
        window.statusBarColor = android.graphics.Color.rgb(244, 246, 241)
        window.navigationBarColor = android.graphics.Color.WHITE
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        setContent {
            MaterialTheme(lightColorScheme(primary = Green, background = Paper,
                onBackground = Color(0xff162d27), surface = Color.White,
                secondaryContainer = Color(0xffdef4ce), onSecondaryContainer = Pine)) {
                Dashboard(model)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveImage(intent)
    }

    private fun receiveImage(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?.takeIf { it.scheme == "content" }?.let(model::scan)
        }
    }

    override fun onResume() {
        super.onResume()
        model.resume()
    }
}

fun Context.openLink(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: android.content.ActivityNotFoundException) {
        Toast.makeText(this, "未找到可用浏览器", Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun Dashboard(model: RunModel) {
    val historyState = rememberSaveableStateHolder()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    var edit by remember { mutableStateOf<Run?>(null) }
    var adding by remember { mutableStateOf<LocalDate?>(null) }
    val images = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let(model::scan)
    }
    val importImage = { images.launch("image/*") }
    val context = LocalContext.current
    val day = selected?.let { LocalDate.ofEpochDay(it) } ?: model.today
    val current = model.days[day] ?: Summary(day, emptyList(), emptySet(), false, false)
    val pages = listOf("今日", "历史", "设置")
    val icons = listOf(Icons.Default.Home, Icons.Default.DateRange, Icons.Default.Settings)
    LaunchedEffect(model) {
        while (true) {
            delay(30_000)
            if (LocalDate.now() != model.today) model.resume()
        }
    }
    BackHandler(tab != 0) {
        if (selected != null) selected = null else tab = 0
    }
    Scaffold(bottomBar = {
        NavigationBar(containerColor = Color.White) {
            pages.forEachIndexed { index, label ->
                NavigationBarItem(selected = tab == index, onClick = { tab = index; selected = null },
                    icon = { Icon(icons[index], null) }, label = { Text(label) })
            }
        }
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (selected != null) {
                    IconButton(onClick = { selected = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                } else {
                    Image(painterResource(R.drawable.runner), null,
                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)))
                    Spacer(Modifier.width(10.dp))
                }
                Text(when {
                    selected != null -> "跑步明细"
                    tab == 0 -> stringResource(R.string.app_name)
                    tab == 1 -> "跑步历史"
                    else -> "设置"
                }, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                if (tab == 0) TextButton(onClick = {
                    if (model.connected) model.sync() else tab = 2
                }, enabled = !model.syncing) {
                    Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                    Text(if (model.connected) " 重新同步" else " 自动记入")
                }
                if (tab == 1 && selected == null) {
                    TextButton(onClick = { adding = model.today }) { Text("补录") }
                }
            }
            when {
                tab == 2 -> Settings(model, importImage)
                tab == 1 && selected == null -> historyState.SaveableStateProvider("history") {
                    History(model) { selected = it.toEpochDay() }
                }
                else -> key(day) {
                    LazyColumn(contentPadding = PaddingValues(18.dp, 0.dp, 18.dp, 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item { Hero(current, day == model.today) }
                        if ((model.miEnabled || model.noticesEnabled) && day == model.today) item {
                            Note(model.miStatus ?: model.miLast ?: "已开启自动记入，等待小米跑步结果")
                        }
                        if (model.connected && day == model.today) item {
                            Note(if (model.syncing) "正在同步…" else model.syncError ?: "上次同步  ${model.lastSync}")
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = { adding = day }, Modifier.weight(1f).height(50.dp),
                                    shape = RoundedCornerShape(16.dp)) {
                                    Icon(Icons.Default.Add, null)
                                    Text(" 记录跑步")
                                }
                                OutlinedButton(onClick = { context.openMiFitness() }, Modifier.weight(1f).height(50.dp),
                                    shape = RoundedCornerShape(16.dp)) {
                                    Text("小米运动健康")
                                }
                            }
                        }
                        item { Heading("跑步明细") }
                        if (current.runs.isEmpty()) item {
                            Panel {
                                Text(current.status ?: "暂无跑步记录", fontWeight = FontWeight.SemiBold)
                                Note(when {
                                    day == model.today && model.miEnabled -> "手表同步后，如果跑步未记入，请打开小米运动健康的单次跑步详情，停留约 2 秒。"
                                    day == model.today && model.noticesEnabled -> "正在等待完整的跑步结果通知。如果手机没有此类通知，可在设置中开启详情记入。"
                                    day == model.today && model.connected -> "等待小米将跑步共享到 Health Connect 后再刷新。"
                                    day == model.today -> "可在设置中开启小米跑步自动记入，或点「记录跑步」补录。"
                                    current.confirmed -> "当天按 0 km 计分，补录后自动重算。"
                                    else -> "确认没跑后，当天按 0 km 计 −1 分。"
                                })
                                if (day < model.today) TextButton(onClick = {
                                    model.confirm(day, !current.confirmed)
                                }) { Text(if (current.confirmed) "撤销确认" else "确认当天没跑") }
                            }
                        }
                        items(current.runs, key = { it.id }) { run ->
                            Panel(Modifier.clickable { edit = run }) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(run.clock + if (run.treadmill) "   跑步机" else "   户外跑步",
                                            fontWeight = FontWeight.SemiBold)
                                        val origin = run.miSource?.label ?: if (run.imported) "小米（含暂停）" else "手动"
                                        Note(duration(run.seconds) + " · " + origin)
                                    }
                                    Text(run.distance?.let { km(it) + " km" } ?: "补录距离",
                                        fontWeight = FontWeight.Bold, color = Green)
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Muted)
                                }
                                if (run.id in current.conflicts) Text("时段重叠，点此核对", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        item { Note("每日累计满 2 / 3.5 / 5 km 得 0 / +0.5 / +1 分，未满 2 km 得 −1 分。") }
                    }
                }
            }
        }
    }
    if (model.reading) {
        AlertDialog(onDismissRequest = {}, title = { Text("正在本机识别截图…") },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) }, confirmButton = {})
    } else if (model.importError != null) {
        AlertDialog(onDismissRequest = { model.importError = null }, title = { Text("截图未导入") },
            text = { Text(model.importError.orEmpty()) },
            confirmButton = { TextButton(onClick = { model.importError = null; importImage() }) { Text("重新选择") } },
            dismissButton = { TextButton(onClick = { model.importError = null }) { Text("取消") } })
    } else if (model.draft != null) {
        RunEditor(null, model.today, model, model.draft, onImported = {
            tab = if (it == model.today) 0 else 1
            selected = it.takeIf { date -> date != model.today }?.toEpochDay()
            adding = null
            edit = null
        }) { model.draft = null }
    } else if (adding != null || edit != null) {
        RunEditor(edit, adding ?: day, model) { edit = null; adding = null }
    }
    val release = model.update
    if (model.showUpdate && release != null) AlertDialog(
        onDismissRequest = { model.showUpdate = false },
        title = { Text("发现新版 v${release.version}") },
        text = { Text(release.notes, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = {
            model.showUpdate = false
            context.openLink(release.apk)
        }) { Text("下载 APK") } },
        dismissButton = { TextButton(onClick = { model.showUpdate = false }) { Text("稍后") } })
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = Color.White) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp), content = content)
    }
}

@Composable
fun Heading(text: String) = Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold)

@Composable
fun Note(text: String) = Text(text, fontSize = 13.sp, lineHeight = 20.sp, color = Muted)

@Composable
private fun Hero(summary: Summary, today: Boolean) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Pine)) {
        Canvas(Modifier.matchParentSize()) {
            repeat(6) {
                drawCircle(Lime.copy(alpha = 0.09f), (94 + it * 11).dp.toPx(),
                    Offset(size.width * 0.94f, 0f), style = Stroke(2.dp.toPx()))
            }
        }
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(summary.date.format(dateFormat), color = Color.White, fontSize = 14.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(km(summary.meters), color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Bold)
                Text(" km", color = Color.White, fontSize = 17.sp)
                Spacer(Modifier.weight(1f))
                Text(scoreText(summary.score) + " 分", color = Pine, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(Lime, RoundedCornerShape(14.dp)).padding(12.dp, 6.dp))
            }
            Text("共 ${summary.runs.size} 次   ·   ${duration(summary.seconds)}", color = Color.White)
            Canvas(Modifier.fillMaxWidth().height(9.dp)) {
                val radius = size.height / 2f
                val start = Offset(radius, radius)
                fun bar(fraction: Float, color: Color) {
                    drawLine(color, start, Offset(radius + (size.width - size.height) * fraction, radius),
                        size.height, androidx.compose.ui.graphics.StrokeCap.Round)
                }
                bar(1f, Color.White.copy(alpha = 0.22f))
                if (summary.meters > 0) bar((summary.meters / 5000).coerceAtMost(1.0).toFloat(), Lime)
                listOf(.4f, .7f, 1f).forEach {
                    drawCircle(Pine, radius * 0.54f, Offset(radius + (size.width - size.height) * it, radius))
                }
            }
            Text(summary.status ?: if (today) nextGoal(summary.meters) else "当日累计得分",
                color = Lime, fontWeight = FontWeight.SemiBold)
        }
    }
}
