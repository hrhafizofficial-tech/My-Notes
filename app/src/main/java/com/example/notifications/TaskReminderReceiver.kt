package com.example.notifications

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.InvestigationApp
import com.example.MainActivity
import com.example.R
import com.example.data.local.entity.AppNotificationEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

class TaskReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? InvestigationApp ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
                    val tasks = app.container.db.taskDao().getTasksWithReminders()
                    tasks.forEach { app.container.reminderScheduler.scheduleTaskReminder(it) }
                    return@launch
                }

                val taskId = intent.getStringExtra(TaskReminderScheduler.EXTRA_TASK_ID) ?: return@launch
                val title = intent.getStringExtra(TaskReminderScheduler.EXTRA_TASK_TITLE) ?: "Task Reminder"
                val type = intent.getStringExtra(TaskReminderScheduler.EXTRA_TYPE) ?: "REMINDER"

                app.container.db.notificationDao().insert(
                    AppNotificationEntity(
                        id = UUID.randomUUID().toString(),
                        taskId = taskId,
                        title = title,
                        message = "Scheduled reminder for task: $title",
                        type = type,
                        isRead = false,
                        createdAt = System.currentTimeMillis()
                    )
                )

                if (app.container.reminderScheduler.hasNotificationPermission()) {
                    app.container.reminderScheduler.ensureChannels()
                    val openIntent = Intent(context, MainActivity::class.java).apply {
                        putExtra(TaskReminderScheduler.EXTRA_TASK_ID, taskId)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    val pi = PendingIntent.getActivity(
                        context,
                        taskId.hashCode(),
                        openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    val notification = NotificationCompat.Builder(context, TaskReminderScheduler.CHANNEL_REMINDERS)
                        .setSmallIcon(R.drawable.ic_launcher_foreground)
                        .setContentTitle("My Notes")
                        .setContentText(title)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setContentIntent(pi)
                        .setAutoCancel(true)
                        .build()
                    @Suppress("MissingPermission")
                    NotificationManagerCompat.from(context).notify(taskId.hashCode(), notification)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
