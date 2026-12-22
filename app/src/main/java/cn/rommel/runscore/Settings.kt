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
fun Settings(model: RunModel) {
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
        Panel {
            Heading("应用更新  ·  v${BuildConfig.VERSION_NAME}")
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
            Heading("小米运动健康")
            Text(if (model.connected) "已连接 Health Connect" else "当前为手动记录")
            Note(if (available) "先在小米运动健康中开启 Health Connect 同步。连接后打开应用会读取近 7 天的跑步和距离，请核对第一条记录。"
                else "此设备未启用 Health Connect，可继续手动记录。")
            model.lastSync?.let { Note("上次同步  $it") }
            model.syncError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (available) OutlinedButton(enabled = !model.syncing, onClick = {
                try { permissions.launch(healthPermissions) }
                catch (_: Exception) { model.syncError = "无法打开授权界面，请检查 Health Connect。" }
            }) { Text(if (model.syncing) "同步中…" else if (model.connected) "重新授权并同步" else "授权并同步") }
            if (model.connected) TextButton(onClick = model::disconnect) { Text("停用同步，保留记录") }
            TextButton(onClick = { context.startActivity(Intent(context, PrivacyActivity::class.java)) }) {
                Text("数据与隐私")
            }
        }
        Spacer(Modifier.height(8.dp))
    }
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
                        Text("每日跑步记分只在你授权后读取 Health Connect 的运动与距离，用于筛选小米跑步、计算跑量和得分。不会读取心率或定位轨迹。")
                        Text("明细保存在本机。停用同步后保留已有记录，可在系统健康数据共享设置中撤销权限。清除应用数据或卸载会删除本地记录。")
                        Text("检查版本和下载应用会访问 GitHub，不发送跑步数据。提醒由手机本地发出。")
                        Button(onClick = { finish() }) { Text("返回") }
                    }
                }
            }
        }
    }
}
