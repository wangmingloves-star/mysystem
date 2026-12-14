package com.example.mysystem

import android.app.*
import android.content.*
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.util.Calendar

/** The registry contains only future user reminders and the repeating study rules. */
internal class SystemAlarms(private val ctx: Context) {
    private val manager = ctx.getSystemService(AlarmManager::class.java)
    private val notifications = ctx.getSystemService(NotificationManager::class.java)
    private val prefs = ctx.getSharedPreferences("scheduled_alarms", Context.MODE_PRIVATE)
    private val channel = "reminders_v1"

    fun ready(): Boolean {
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(NotificationChannel(channel, "提醒与催学", NotificationManager.IMPORTANCE_HIGH))
            if (notifications.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        return notifications.areNotificationsEnabled() && (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms())
    }

    private fun intent(id: String, at: Long) = PendingIntent.getBroadcast(ctx, 0,
        Intent(ctx, AlarmReceiver::class.java).setAction("com.mysystem.app.RING")
            .setData(Uri.Builder().scheme("mysystem").authority("alarm").appendPath(id).build()).putExtra("at", at),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun cancel(id: String) {
        manager.cancel(intent(id, 0))
        notifications.cancel(id, 1)
        prefs.edit().remove(id).commit()
    }

    fun set(id: String, event: JSONObject): Boolean {
        val previous = prefs.getString(id, null)
        if (previous != event.toString()) check(prefs.edit().putString(id, event.toString()).commit())
        return arm(id, event)
    }

    private fun arm(id: String, event: JSONObject): Boolean {
        if (!ready()) return false
        val next = nextOccurrence(event, System.currentTimeMillis())
        if (next == null) {
            cancel(id)
            return false
        }
        return try {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent(id, next))
            true
        } catch (_: SecurityException) { false }
    }

    fun replace(events: Map<String, Map<String, Any?>>): List<String> {
        for (id in prefs.all.keys - events.keys) cancel(id)
        return events.filter { (id, values) -> set(id, JSONObject(values)) }.keys.toList()
    }

    fun restore() {
        for ((id, raw) in prefs.all) if (raw is String) arm(id, JSONObject(raw))
    }

    fun ring(id: String, at: Long) {
        val raw = prefs.getString(id, null) ?: return
        val event = JSONObject(raw)
        // Ignore a queued broadcast for an appointment rescheduled or cancelled in the meantime.
        if (at <= 0 || nextOccurrence(event, at - 1) != at || !ready()) return
        val launch = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = Uri.Builder().scheme("mysystem").authority("open").appendPath(id).build()
            putExtra("studyPlan",event.optString("plan"))
        }
        val content = PendingIntent.getActivity(ctx, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, channel) else Notification.Builder(ctx)
        val notification = builder.setSmallIcon(R.mipmap.ic_launcher).setContentTitle("我的系统")
            .setContentText(event.getString("message")).setContentIntent(content)
            .setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setDefaults(Notification.DEFAULT_ALL).build()
        notifications.notify(id, 1, notification)
        if (event.optString("repeat") == "none") prefs.edit().remove(id).commit() else arm(id, event)
    }

    companion object {
        internal fun nextOccurrence(event: JSONObject, after: Long): Long? {
            val first = event.getLong("at")
            if (first > after) return first
            val rule = event.optString("repeat", "none")
            if (rule == "none") return null
            val origin = Calendar.getInstance().apply { timeInMillis = first }
            val day = Calendar.getInstance().apply {
                timeInMillis = after
                set(Calendar.HOUR_OF_DAY, origin.get(Calendar.HOUR_OF_DAY))
                set(Calendar.MINUTE, origin.get(Calendar.MINUTE))
                set(Calendar.SECOND, origin.get(Calendar.SECOND))
                set(Calendar.MILLISECOND, origin.get(Calendar.MILLISECOND))
            }
            val defaultMask = 1 shl ((origin.get(Calendar.DAY_OF_WEEK) + 5) % 7)
            val mask = event.optInt("mask", 0).takeIf { it != 0 } ?: defaultMask
            repeat(8) {
                val bit = 1 shl ((day.get(Calendar.DAY_OF_WEEK) + 5) % 7)
                if (day.timeInMillis > after && (rule == "daily" || mask and bit != 0)) return day.timeInMillis
                day.add(Calendar.DAY_OF_MONTH, 1)
            }
            return null
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        Thread {
            try {
                val alarms = SystemAlarms(context)
                if(intent.action=="com.mysystem.app.RING") {
                    val id = intent.data?.lastPathSegment ?: return@Thread
                    alarms.ring(id,intent.getLongExtra("at",0))
                    if (!id.startsWith("study/")) return@Thread
                }
                reconcileAlarms((context.applicationContext as MySystemApplication).store)
            } catch (e: Exception) {
                android.util.Log.e("MySystem", "无法重新安排本机提醒",e)
            } finally { result.finish() }
        }.start()
    }
}
