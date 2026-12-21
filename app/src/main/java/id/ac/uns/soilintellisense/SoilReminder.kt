package id.ac.uns.soilintellisense

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

object SoilReminderScheduler {
    const val CHANNEL_ID = "soil_intellisense_reminders"
    private const val REQUEST_CODE = 9159
    private fun pending(context: Context): PendingIntent {
        val intent = Intent(context, SoilReminderReceiver::class.java).setAction("id.ac.uns.soilintellisense.SHOW_REMINDER")
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    fun schedule(context: Context, timestamp: Long, message: String) {
        val db = SoilIntelliSenseLocalDb(context)
        db.setSetting("reminder_at", timestamp.toString())
        db.setSetting("reminder_message", message)
        db.close()
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timestamp, pending(context))
    }
    fun cancel(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.cancel(pending(context))
        val db = SoilIntelliSenseLocalDb(context)
        db.setSetting("reminder_at", "")
        db.setSetting("reminder_message", "")
        db.close()
    }
    fun restoreAfterBoot(context: Context) {
        val db = SoilIntelliSenseLocalDb(context)
        val at = db.setting("reminder_at").toLongOrNull() ?: 0L
        val message = db.setting("reminder_message", "Pengingat kegiatan kebun")
        db.close()
        if (at > System.currentTimeMillis()) {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context))
        }
    }
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Pengingat kebun", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Pengingat jadwal pemupukan dan kegiatan lahan Soil-IntelliSense"
            })
        }
    }
}

class SoilReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != "id.ac.uns.soilintellisense.SHOW_REMINDER") return
        val db = SoilIntelliSenseLocalDb(context)
        val message = db.setting("reminder_message", "Pengingat kegiatan kebun").ifBlank { "Pengingat kegiatan kebun" }
        db.setSetting("reminder_at", "")
        db.close()
        SoilReminderScheduler.ensureChannel(context)
        val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val content = PendingIntent.getActivity(context, 9160, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, SoilReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_soil_intellisense_leaf)
            .setContentTitle("Pengingat Soil-IntelliSense")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(content)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            manager.notify(9159, notification)
        }
    }
}

class SoilReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) SoilReminderScheduler.restoreAfterBoot(context)
    }
}
