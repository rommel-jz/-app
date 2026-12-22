package cn.rommel.runscore

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import java.time.*
import java.time.format.DateTimeFormatter

class RunModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.preferences
    private val dao = RunDatabase.open(app).dao()
    private var runs by mutableStateOf(emptyList<Run>())
    private var checks by mutableStateOf(emptyList<CheckedDay>())
    var today by mutableStateOf(LocalDate.now())
        private set
    var connected by mutableStateOf(prefs.getBoolean("health", false))
        private set
    var lastSync by mutableStateOf(prefs.getString("last", null))
    var syncing by mutableStateOf(false)
    var syncError by mutableStateOf<String?>(null)
    val days by derivedStateOf {
        summaries(today, runs, checks.filter { connected || it.manual },
            connected && (syncError != null || syncing || lastSync == null))
    }
    var reminder by mutableStateOf(prefs.getBoolean("remind", false))
    var minutes by mutableIntStateOf(prefs.getInt("minutes", 1200))
    var allowed by mutableStateOf(Reminders.allowed(app))
    var autoUpdate by mutableStateOf(prefs.getBoolean("auto", true))
    var checking by mutableStateOf(false)
    var updateStatus by mutableStateOf("")
    var update by mutableStateOf<Release?>(null)
    var showUpdate by mutableStateOf(false)
    private var syncJob: Job? = null

    init {
        viewModelScope.launch {
            dao.runs().combine(dao.checks()) { rows, verified -> rows to verified }
                .collect { (rows, verified) -> runs = rows; checks = verified }
        }
    }

    fun resume() {
        today = LocalDate.now()
        allowed = Reminders.allowed(getApplication())
        if (connected) sync()
        if (autoUpdate && System.currentTimeMillis() - prefs.getLong("checked", 0) >= 86_400_000L) {
            checkUpdate()
        }
    }

    fun save(run: Run) { viewModelScope.launch { dao.save(run) } }
    fun delete(run: Run) { viewModelScope.launch { dao.delete(run.id) } }
    fun confirm(date: LocalDate, empty: Boolean) {
        if (date >= today) return
        viewModelScope.launch {
            if (empty) dao.checkDay(CheckedDay(date.toEpochDay(), true))
            else dao.uncheck(date.toEpochDay())
        }
    }

    fun disconnect() {
        syncJob?.cancel()
        connected = false
        syncing = false
        syncError = null
        prefs.edit().putBoolean("health", false).apply()
    }

    fun sync() {
        if (syncing) return
        syncJob = viewModelScope.launch {
            syncing = true
            syncError = null
            try {
                val end = today
                val first = end.minusDays(6)
                val records = withContext(Dispatchers.IO) {
                    readHealth(getApplication(), first, end)
                }
                if (records.isEmpty() && (!connected || dao.imported(first.toEpochDay(), end.toEpochDay()).isNotEmpty())) {
                    syncError = "未找到近 7 天的小米跑步，请先核对小米运动健康的同步设置。已保留本地记录。"
                    return@launch
                }
                dao.merge(first.toEpochDay(), end.toEpochDay(), records)
                connected = true
                lastSync = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                prefs.edit().putBoolean("health", true).putString("last", lastSync).apply()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                syncError = "请重新授权读取运动和距离，已保留本地记录。"
            } catch (_: Exception) {
                syncError = "读取失败，请检查健康数据共享和授权后重试。"
            } finally {
                syncing = false
            }
        }
    }

    fun setAlarm(enabled: Boolean, time: Int = minutes) {
        minutes = time
        reminder = enabled
        prefs.edit().putInt("minutes", time).putBoolean("remind", enabled).apply()
        Reminders.schedule(getApplication())
    }

    fun automatic(enabled: Boolean) {
        autoUpdate = enabled
        prefs.edit().putBoolean("auto", enabled).apply()
    }

    fun checkUpdate() {
        if (checking) return
        viewModelScope.launch {
            checking = true
            try {
                update = withContext(Dispatchers.IO) { checkRelease() }
                updateStatus = update?.let { "发现新版 v${it.version}" } ?: "已是最新版本"
                showUpdate = update != null
                prefs.edit().putLong("checked", System.currentTimeMillis()).apply()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updateStatus = "检查失败，请重试或打开发布页"
            } finally {
                checking = false
            }
        }
    }
}
