package cn.rommel.runscore

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.time.ZonedDateTime

val Context.preferences get() = getSharedPreferences("settings", Context.MODE_PRIVATE)

fun nextReminder(now: ZonedDateTime, minutes: Int): ZonedDateTime {
    val time = now.toLocalDate().atTime(minutes / 60, minutes % 60)
    return if (time.atZone(now.zone) > now) time.atZone(now.zone)
    else time.plusDays(1).atZone(now.zone)
}

object Reminders {
    private const val CHANNEL = "daily"
    private const val ID = 74

    fun allowed(context: Context): Boolean {
        val service = context.getSystemService(NotificationManager::class.java)
        return service.areNotificationsEnabled() &&
            service.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE &&
            (Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED)
    }

    fun schedule(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, ReminderReceiver::class.java).setAction("cn.rommel.runscore.REMIND")
        val pending = PendingIntent.getBroadcast(context, ID, intent, PendingIntent.FLAG_IMMUTABLE)
        val prefs = context.preferences
        if (!prefs.getBoolean("remind", false)) {
            alarm.cancel(pending)
            context.getSystemService(NotificationManager::class.java).cancel(ID)
            return
        }
        val time = nextReminder(ZonedDateTime.now(), prefs.getInt("minutes", 1200))
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time.toInstant().toEpochMilli(), pending)
    }

    fun show(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "每日跑步提醒",
            NotificationManager.IMPORTANCE_DEFAULT))
        if (!allowed(context)) return
        val open = PendingIntent.getActivity(context, ID,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(ID, Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.stride)
            .setContentTitle("今天跑步了吗？")
            .setContentText("点击同步或补录跑步，看看今天得了几分。")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!context.preferences.getBoolean("remind", false)) return
        Reminders.schedule(context)
        if (intent.action == "cn.rommel.runscore.REMIND") Reminders.show(context)
    }
}
