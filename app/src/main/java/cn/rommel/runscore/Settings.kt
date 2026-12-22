package cn.rommel.runscore

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import java.util.Locale

@Composable
private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, change)
    }
}

@Composable
fun Settings(model: RunModel, importImage: () -> Unit) {
    val context = LocalContext.current
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        model.allowed = Reminders.allowed(context)
        model.setAlarm(it && model.allowed)
    }
    val permissions = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) {
        if (it.containsAll(healthPermissions)) model.sync()
        else model.syncError = "需要运动和距离两项授权，仍可手动记录。"
    }
    val available = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        MiAutoPanel(model)
        Panel {
            Heading("逐风记  ·  已安装 v${BuildConfig.VERSION_NAME}")
            Toggle("每天打开时自动检查", model.autoUpdate, model::automatic)
            if (model.updateStatus.isNotBlank()) Note(model.updateStatus)
            Row {
                OutlinedButton(onClick = model::checkUpdate, enabled = !model.checking) {
                    Text(if (model.checking) "检查中…" else "检查更新")
                }
                TextButton(onClick = { context.openLink(RELEASES) }) { Text("GitHub 发布页") }
            }
        }
        Panel {
            Heading("跑步提醒")
            Toggle("每日提醒", model.reminder) { enabled ->
                if (enabled && Build.VERSION.SDK_INT >= 33 && !Reminders.allowed(context)) {
                    notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else model.setAlarm(enabled)
            }
            if (!model.allowed) {
                Note("系统通知未开启，可在系统设置中允许提醒。")
                TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("通知设置") }
            }
            if (model.reminder) {
                Row {
                    OutlinedButton(onClick = {
                        TimePickerDialog(context, { _, h, m -> model.setAlarm(true, h * 60 + m) },
                            model.minutes / 60, model.minutes % 60, true).show()
                    }) { Text(String.format(Locale.ROOT, "每天 %02d:%02d", model.minutes / 60, model.minutes % 60)) }
                    TextButton(onClick = { Reminders.show(context) }, enabled = model.allowed) { Text("测试通知") }
                }
                Note("使用本地时间，系统省电可能使提醒延后。")
            }
        }
        Panel {
            Heading("其他数据来源")
            Text(if (model.connected) "已连接 Health Connect" else "可选 · Health Connect 自动同步")
            Note(if (available) "仅适用于小米「三方数据管理」中有 Health Connect 的版本。启用共享后，打开逐风记时读取近 30 天的跑步。"
                else "此设备未启用 Health Connect。")
            model.lastSync?.let { Note("上次同步  $it") }
            model.syncError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (available) OutlinedButton(enabled = !model.syncing, onClick = {
                try { permissions.launch(healthPermissions) }
                catch (_: Exception) { model.syncError = "无法打开授权界面，请检查 Health Connect。" }
            }) { Text(if (model.syncing) "同步中…" else if (model.connected) "重新授权并同步" else "授权并同步") }
            if (model.connected) TextButton(onClick = model::disconnect) { Text("停用同步，保留记录") }
            HorizontalDivider()
            TextButton(onClick = importImage, enabled = !model.reading) { Text("手动导入截图") }
            TextButton(onClick = { context.startActivity(Intent(context, PrivacyActivity::class.java)) }) {
                Text("数据与隐私")
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun MiAutoPanel(model: RunModel) {
    val context = LocalContext.current
    var showHelp by remember { mutableStateOf(false) }
    var showNoticeHelp by remember { mutableStateOf(false) }
    fun openSettings(notice: Boolean = false) {
        try {
            context.startActivity(Intent(if (notice) Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
                else Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: android.content.ActivityNotFoundException) {
            val name = if (notice) "通知使用权" else "无障碍"
            android.widget.Toast.makeText(context, "请在手机设置中搜索「$name」", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    Panel {
        Heading("小米跑步自动记入")
        Text(if (model.noticesEnabled) "后台通知记入 · 已开启" else "后台通知记入 · 未开启", color = Green)
        Note("仅当手机收到包含日期、开始时间、跑步类型、距离和时长的单次完成通知时，才可直接记入。若手表只上传记录，请用下方的详情记入。")
        OutlinedButton(onClick = {
            if (model.noticesEnabled) openSettings(true) else showNoticeHelp = true
        }) { Text(if (model.noticesEnabled) "管理通知使用权" else "开启通知记入") }
        HorizontalDivider()
        Text(if (model.miEnabled) "详情页自动记入 · 已开启" else "详情页自动记入 · 未开启", color = Green)
        Note("手表同步后，打开小米运动健康的单次跑步详情并停留约 2 秒。需页面提供可读取的开始时间、距离和时长。")
        Note("无需打开逐风记。此方式不能直接查询小米云端或批量补齐历史。")
        model.miLast?.let { Note(it) }
        model.miStatus?.let { Note(it) }
        Row {
            Button(onClick = { if (model.miEnabled) openSettings() else showHelp = true }) {
                Text(if (model.miEnabled) "管理或关闭" else "开启详情记入")
            }
            TextButton(onClick = { context.openMiFitness() }) { Text("打开小米") }
        }
    }
    if (showNoticeHelp) AlertDialog(
        onDismissRequest = { showNoticeHelp = false },
        title = { Text("允许处理跑步完成通知？") },
        text = {
            Text("系统授予的通知使用权范围包含其他应用。逐风记先检查发送方，只解析小米运动健康的跑步结果，在本机保存跑步摘要，不保存或上传通知原文。可随时在系统设置中关闭。不授权也可使用详情记入。")
        },
        confirmButton = { TextButton(onClick = { showNoticeHelp = false; openSettings(true) }) { Text("同意并去设置") } },
        dismissButton = { TextButton(onClick = { showNoticeHelp = false }) { Text("取消") } }
    )
    if (showHelp) AlertDialog(
        onDismissRequest = { showHelp = false },
        title = { Text("允许读取小米跑步结果？") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("开启后，逐风记使用系统无障碍服务读取小米运动健康前台页面的可见文字来识别跑步详情。")
                Text("只在本机保存跑步时间、类型、距离和时长。不保存原文，不截屏、不代点、不上传页面。")
                Text("在系统无障碍设置里选择「逐风记 · 小米跑步自动记入」。可随时回到这里关闭。")
            }
        },
        confirmButton = { TextButton(onClick = { showHelp = false; openSettings() }) { Text("同意并去设置") } },
        dismissButton = { TextButton(onClick = { showHelp = false }) { Text("取消") } }
    )
}

class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        Heading("数据与隐私")
                        Text("后台通知记入默认关闭。系统通知使用权覆盖多个应用，逐风记先按包名筛选，仅处理小米运动健康的跑步结果。通知原文不保存、不上传。可在系统的通知使用权中关闭。")
                        Text("小米详情记入默认关闭。开启后通过无障碍服务在本机处理小米运动健康的前台页面文字。只保存跑步摘要和最近处理状态，不保存原始页面，不操作手机。可在系统无障碍设置中关闭。")
                        Text("可选的 Health Connect 授权只读取运动与距离，不申请心率或定位权限。")
                        Text("截图识别使用内置的 Google ML Kit。图片与识别结果在本机处理，仅保存核对后的跑步数据，不保存图片。SDK 可能向 Google 发送设备、应用和性能等诊断信息。")
                        Text("明细保存在本机。停用同步后保留已有记录，可在系统健康数据共享设置中撤销权限。清除应用数据或卸载会删除本地记录。")
                        Text("检查版本和下载应用会访问 GitHub，不发送跑步数据。提醒由手机本地发出。")
                        Button(onClick = { finish() }) { Text("返回") }
                    }
                }
            }
        }
    }
}
