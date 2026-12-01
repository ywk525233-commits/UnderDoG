package com.underdog.underdog

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.firestore.FirebaseFirestore
import com.underdog.underdog.databinding.ActivityNotificationSettingsBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NotificationSettingsActivity : AppCompatActivity() {
    private lateinit var binding: ActivityNotificationSettingsBinding
    private lateinit var db: FirebaseFirestore
    private lateinit var assignment: Assignment

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityNotificationSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        db = FirebaseFirestore.getInstance()

        val data = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            intent.getSerializableExtra("ASSIGNMENT", Assignment::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getSerializableExtra("ASSIGNMENT") as? Assignment
        }

        if (data == null) {
            finish()
            return
        }
        assignment = data

        setupCardView()
        loadExistingNotificationSetting()

        // 상단바 뒤로가기 화살표 조작 시 이전 화면으로 복귀
        binding.btnNotifyBack.setOnClickListener {
            finish()
        }

        // 저장 버튼 클릭 시
        binding.btnSaveNotification.setOnClickListener {
            // 1. 알림 받기 스위치가 꺼져 있으면 취소 후 즉시 메인 화면으로 복귀
            if (!binding.switchNotifyToggle.isChecked) {
                cancelAlarm()
                db.collection("notifications").document(assignment.assignmentId).delete()
                CustomToast.show(this, "마감 알림이 해제되었습니다.", true)
                val intent = Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                startActivity(intent)
                finish()
                return@setOnClickListener
            }

            // 2. 이미 제출된 과제는 예외 처리 거부
            if (assignment.isSubmitted) {
                CustomToast.show(this, "이미 완료된 과제는 알림을 설정할 수 없습니다.", false)
                return@setOnClickListener
            }

            // 3. 라디오 분기 정렬 연산 및 타임스탬프 계산 + 옵션 명칭 저장
            val (timeOffset, optionName) = when (binding.rgTimeOffset.checkedRadioButtonId) {
                R.id.rbThreeHours -> Pair(1000 * 60 * 60 * 3L, "3시간 전")
                R.id.rbOneHour -> Pair(1000 * 60 * 60 * 1L, "1시간 전")
                else -> Pair(1000 * 60 * 60 * 24L, "하루 전")
            }

            val remindTime = assignment.dueDate - timeOffset
            val now = System.currentTimeMillis()

            // 불가능한 알림 시각 검증 및 안내 팝업 출동
            if (remindTime <= now) {
                com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.CustomAlertDialogTheme)
                    .setTitle("⚠️ 알림 설정 불가 안내")
                    .setMessage("선택하신 알림 시각('$optionName')이 이미 현재 시각보다 이전입니다.\n\n마감 시간까지 남은 시간에 맞추어 '3시간 전' 또는 '1시간 전' 알림 옵션을 선택해 주세요.")
                    .setPositiveButton("확인", null)
                    .show()
                return@setOnClickListener
            }

            val setting = NotificationSetting(
                assignmentId = assignment.assignmentId,
                remindOption = optionName,
                remindTime = remindTime,
                isNotified = false
            )

            // 4. 정상 미래 시각 검증 완료 -> 파이어베이스 데이터 저장 & 시스템 푸시 예약
            db.collection("notifications").document(assignment.assignmentId).set(setting)
            scheduleAlarm(remindTime, assignment.title, optionName, assignment.subject)
            CustomToast.show(this, "마감 알림이 저장되었습니다.", true)

            // 메인 화면으로 즉시 탈출
            val intent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            startActivity(intent)
            finish()
        }
    }

    private fun setupCardView() {
        binding.tvNotifyCardTitle.text = assignment.title
        val sdf = SimpleDateFormat("yyyy.MM.dd (E) HH:mm", Locale.KOREAN)
        binding.tvNotifyCardDate.text = sdf.format(Date(assignment.dueDate))

        val diff = assignment.dueDate - System.currentTimeMillis()
        val dDay = diff / (1000 * 60 * 60 * 24)
        binding.tvNotifyCardDday.text = when {
            diff > 0 -> "D-$dDay"
            diff == 0L -> "D-Day"
            else -> "만료"
        }
    }

    private fun loadExistingNotificationSetting() {
        db.collection("notifications").document(assignment.assignmentId).get()
            .addOnSuccessListener { document ->
                if (document != null && document.exists()) {
                    val setting = document.toObject(NotificationSetting::class.java)
                    setting?.let {
                        binding.switchNotifyToggle.isChecked = true
                        when (it.remindOption) {
                            "3시간 전" -> binding.rgTimeOffset.check(R.id.rbThreeHours)
                            "1시간 전" -> binding.rgTimeOffset.check(R.id.rbOneHour)
                            else -> binding.rgTimeOffset.check(R.id.rbOneDay) // 기본 하루 전
                        }
                    }
                } else {
                    binding.switchNotifyToggle.isChecked = false
                }
            }
    }

    private fun scheduleAlarm(triggerTime: Long, title: String, optionName: String, subject: String) {
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val intent = Intent().setClassName(this@NotificationSettingsActivity, "com.underdog.underdog.AlarmReceiver").apply {
            putExtra("TITLE", title)
            putExtra("REMIND_OPTION", optionName)
            putExtra("SUBJECT", subject)
        }

        val pIntent = PendingIntent.getBroadcast(
            this@NotificationSettingsActivity,
            assignment.assignmentId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            if (alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pIntent)
            }
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pIntent)
        }
    }

    private fun cancelAlarm() {
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val intent = Intent().setClassName(this@NotificationSettingsActivity, "com.underdog.underdog.AlarmReceiver")

        val pIntent = PendingIntent.getBroadcast(
            this@NotificationSettingsActivity,
            assignment.assignmentId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )

        if (pIntent != null) {
            alarmManager.cancel(pIntent)
        }
    }
}
