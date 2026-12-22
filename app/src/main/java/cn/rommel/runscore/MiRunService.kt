package cn.rommel.runscore

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import kotlinx.coroutines.*
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

fun Context.openMiFitness() {
    val intent = miPackages.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
    if (intent == null || runCatching { startActivity(intent) }.isFailure) {
        Toast.makeText(this, "无法启动小米运动健康，请从桌面打开", Toast.LENGTH_SHORT).show()
    }
}

fun Context.miServiceEnabled(): Boolean = getSystemService(AccessibilityManager::class.java)
    .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
    .any { it.resolveInfo.serviceInfo.name == MiRunService::class.java.name &&
        it.resolveInfo.serviceInfo.packageName == packageName }

const val MI_STATUS = "miStatus"
const val MI_LAST = "miLastSaved"

class MiRunService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var inspect: Job? = null
    private var lastDetail: Run? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in miPackages) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (inspect?.isActive == true) return
        inspect = scope.launch {
            delay(350)
            val run = readDetail(pkg)
            if (run == null) {
                lastDetail = null
                return@launch
            }
            if (lastDetail == run) return@launch
            // Require a stable result while the user changes pages.
            delay(400)
            if (run == readDetail(pkg) && storeMiRun(run)) lastDetail = run
        }
    }

    private fun readDetail(pkg: String): Run? {
        val root = rootInActiveWindow ?: return null
        if (root.packageName?.toString() != pkg) return null
        val fields = mutableListOf<String>()
        var budget = 280
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (--budget < 0 || depth > 32 || node.isPassword || node.isEditable ||
                node.packageName?.toString() != pkg) return
            if (node.isVisibleToUser) {
                val text = (node.text ?: node.contentDescription)?.toString()?.trim()
                if (text != null && text.length in 1..500 && relevant.containsMatchIn(text)) fields.add(text)
            }
            for (index in 0 until node.childCount) {
                if (budget <= 0) break
                val child = node.getChild(index) ?: continue
                visit(child, depth + 1)
            }
        }
        visit(root, 0)
        if (fields.none { "跑" in it } || fields.none { "时长" in it }) return null
        val run = parseMiRun(fields, MiSource.DETAIL, Instant.now())
        if (run == null) status("跑步详情字段不全，未记分")
        return run
    }

    override fun onInterrupt() {
        inspect?.cancel()
        lastDetail = null
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private val relevant = Regex("跑|时长|用时|公里|千米|km|^[0-9.:： /年月日-]+$|20[0-9]{2}[./年-]|累计|总里程|运动中|暂停|步行|骑行")
    }
}

internal suspend fun Context.storeMiRun(run: Run): Boolean {
    val outcome = try {
        RunDatabase.open(applicationContext).dao().importMiRun(run)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        status("写入失败，请重新打开跑步详情")
        return false
    }
    when (outcome) {
        ImportOutcome.SAVED -> {
            val label = "${run.miSource?.label} · 已记入 ${km(requireNotNull(run.meters))} km"
            preferences.edit().putString(MI_LAST, timed(label)).remove(MI_STATUS).apply()
        }
        ImportOutcome.EXISTS -> status("同一时间已有记录，未重复记入")
        ImportOutcome.CONFLICT -> status("与已有记录时段重叠，未记入，请在历史页核对")
    }
    return true
}

private fun timed(message: String) = LocalDateTime.now()
    .format(DateTimeFormatter.ofPattern("MM-dd HH:mm")) + "  " + message

internal fun Context.status(message: String) {
    val value = timed(message)
    if (preferences.getString(MI_STATUS, null) != value) {
        preferences.edit().putString(MI_STATUS, value).apply()
    }
}
