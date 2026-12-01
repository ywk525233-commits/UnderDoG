package com.underdog.underdog

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("TITLE") ?: "과제"
        val option = intent.getStringExtra("REMIND_OPTION") ?: "마감 전"
        val subject = intent.getStringExtra("SUBJECT") ?: ""

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "ASSIGNMENT_CHANNEL"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "과제 마감 알림",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "과제 마감 기한 알림을 발송합니다."
            }
            notificationManager.createNotificationChannel(channel)
        }

        val subjectPrefix = if (subject.isNotEmpty()) "[$subject] " else ""

        // 상단바 푸시 알림 빌더 생성
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("⏰ 마감 $option 알림")
            .setContentText("$subjectPrefix'$title' 과제 마감까지 $option 남았습니다!")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("$subjectPrefix'$title' 과제 제출 마감시간까지 $option 남았습니다! 기한 내에 잊지 말고 서둘러 제출해 주세요.")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)

        // 푸시 알림 발송
        notificationManager.notify(System.currentTimeMillis().toInt(), builder.build())
    }
}
