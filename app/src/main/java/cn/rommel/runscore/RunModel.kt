package cn.rommel.runscore

import android.app.Application
import android.net.Uri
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
    var scoreFrom by mutableStateOf(prefs.getString("scoreFrom", null)?.let(LocalDate::parse))
        private set

    fun setStart(date: LocalDate) {
        if (date > today) return
        scoreFrom = date
        prefs.edit().putString("scoreFrom", date.toString()).apply()
    }
    var connected by mutableStateOf(prefs.getBoolean("health", false))
        private set
    var miEnabled by mutableStateOf(false)
        private set
    var noticesEnabled by mutableStateOf(false)
        private set
    var miStatus by mutableStateOf<String?>(null)
        private set
    var miLast by mutableStateOf<String?>(null)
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
    var draft by mutableStateOf<RunDraft?>(null)
    var reading by mutableStateOf(false)
        private set
    var importError by mutableStateOf<String?>(null)

    fun scan(uri: Uri) {
        if (reading) return
        viewModelScope.launch {
            reading = true
            importError = null
            try {
                draft = withContext(Dispatchers.IO) { readScreenshot(getApplication(), uri) }
                if (draft == null) importError = "没找到跑步数据。请选择包含跑步类型、公里数、日期和运动时长的详情截图。"
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                importError = "未获得图片读取权限，请从本应用的「导入截图」重新选择。"
            } catch (_: com.google.mlkit.common.MlKitException) {
                importError = "文字识别未完成，请裁掉地图、保留跑步数据后重试。"
            } catch (_: Exception) {
                importError = "无法读取这张图，请重新选择清晰的跑步详情截图。"
            } finally {
                reading = false
            }
        }
    }

    fun alreadyRecorded(start: Long) = runs.any { it.start / 60000 == start / 60000 }

    init {
        viewModelScope.launch {
            dao.runs().combine(dao.checks()) { rows, verified -> rows to verified }
                .collect { (rows, verified) -> runs = rows; checks = verified }
        }
    }

    fun resume() {
        today = LocalDate.now()
        miEnabled = getApplication<Application>().miServiceEnabled()
        noticesEnabled = getApplication<Application>().miNoticeEnabled()
        miStatus = prefs.getString(MI_STATUS, null)
        miLast = prefs.getString(MI_LAST, null)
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
                val first = end.minusDays(SYNC_DAYS - 1)
                val result = withContext(Dispatchers.IO) {
                    readHealth(getApplication(), first, end)
                }
                if (result.runs.isEmpty()) {
                    syncError = if (result.sessions == 0)
                        "Health Connect 近 30 天没有小米运动记录。未提供共享入口时可开启小米跑步自动记入。"
                    else "读到 ${result.sessions} 条小米运动记录，其中没有标记为户外跑或跑步机的记录。"
                    return@launch
                }
                val since = if (connected) prefs.getLong("connectedSince", end.toEpochDay()) else end.toEpochDay()
                dao.merge(first.toEpochDay(), end.toEpochDay(), result.runs, since)
                connected = true
                lastSync = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                prefs.edit().putBoolean("health", true).putString("last", lastSync)
                    .putLong("connectedSince", since).apply()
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
