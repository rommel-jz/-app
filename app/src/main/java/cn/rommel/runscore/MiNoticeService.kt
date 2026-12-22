package cn.rommel.runscore

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.*
import java.time.Instant

fun Context.miNoticeEnabled(): Boolean =
    if (android.os.Build.VERSION.SDK_INT >= 27) {
        getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(this, MiNoticeService::class.java))
    } else {
        packageName in NotificationManagerCompat.getEnabledListenerPackages(this)
    }

class MiNoticeService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // Android's notification grant covers more than Mi Fitness. Check the
        // posting package before touching any notification content.
        if (sbn.packageName !in miPackages) return
        if (sbn.isOngoing || sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = sbn.notification.extras ?: return
        val fields = listOfNotNull(
            extras.getCharSequence(Notification.EXTRA_TITLE),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT)
        ).map { it.toString().take(500) }
        if (fields.none { "跑" in it }) return
        val run = parseMiRun(fields, MiSource.NOTICE, Instant.now())
        if (run == null) status("通知缺少完整跑步结果，请打开小米跑步详情")
        else scope.launch { storeMiRun(run) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
