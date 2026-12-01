package com.underdog.underdog

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.underdog.underdog.databinding.ActivityAssignmentDetailBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class AssignmentDetailActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAssignmentDetailBinding
    private lateinit var db: FirebaseFirestore
    private lateinit var storage: FirebaseStorage
    private lateinit var assignment: Assignment

    private val attachedFilesList = mutableListOf<AttachmentFile>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAssignmentDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        db = FirebaseFirestore.getInstance()
        storage = FirebaseStorage.getInstance()

        // 전달받은 과제 데이터 수신
        val data = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            intent.getSerializableExtra("ASSIGNMENT", Assignment::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getSerializableExtra("ASSIGNMENT") as? Assignment
        }

        if (data == null) {
            CustomToast.show(this, "과제 정보를 불러올 수 없습니다.", false)
            finish()
            return
        }
        assignment = data

        displayDetails()

        // 상단 내비게이션 바의 뒤로가기 화살표 클릭 시 메인 목록으로 복귀
        binding.btnDetailBack.setOnClickListener {
            finish()
        }

        // 제출 상태 체크 교정
        binding.btnCheckSubmit.setOnClickListener {
            val nextStatus = !assignment.isSubmitted
            assignment = assignment.copy(isSubmitted = nextStatus)

            db.collection("assignments").document(assignment.assignmentId)
                .update("isSubmitted", nextStatus, "updatedAt", System.currentTimeMillis())

            if (nextStatus) {
                db.collection("notifications").document(assignment.assignmentId).delete()
                cancelAlarm(assignment.assignmentId)
                CustomToast.show(this, "제출 완료 상태로 변경되었습니다.", true)
            } else {
                CustomToast.show(this, "진행 중 상태로 변경되었습니다.", true)
            }

            displayDetails()
            finish()
        }

        // 알림 설정 보기 진입
        binding.btnGoNotification.setOnClickListener {
            val intent = Intent(this, NotificationSettingsActivity::class.java)
            intent.putExtra("ASSIGNMENT", assignment)
            startActivity(intent)
        }

        // 과제 수정하기
        binding.btnEditAssignment.setOnClickListener {
            val intent = Intent(this, EditAssignmentActivity::class.java)
            intent.putExtra("ASSIGNMENT", assignment)
            startActivity(intent)
        }

        // 상세 화면에서 바로 참고 파일/사진 추가 런처
        val detailFileLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let {
                val size = getFileSizeFromUri(it)
                val limit = 10 * 1024 * 1024L // 10MB
                if (size > limit) {
                    CustomToast.show(this, "10MB 용량 초과 파일은 첨부할 수 없습니다.", false)
                    return@registerForActivityResult
                }

                val fileName = getFileNameFromUri(it)
                val targetId = assignment.assignmentId
                val fName = "${UUID.randomUUID()}_$fileName"
                val ref = storage.reference.child("assignments/$targetId/$fName")

                val fileObj = AttachmentFile(
                    assignmentId = targetId,
                    fileUrl = it.toString(),
                    fileName = fileName,
                    fileSize = size,
                    uploadedAt = System.currentTimeMillis()
                )

                db.collection("attachments").add(fileObj).addOnSuccessListener { docRef ->
                    ref.putFile(it).addOnSuccessListener {
                        ref.downloadUrl.addOnSuccessListener { dUrl ->
                            docRef.update("fileUrl", dUrl.toString())
                        }
                    }
                    CustomToast.show(this, "참고 파일이 첨부되었습니다.", true)
                    loadAndRenderAttachments()
                }
            }
        }

        binding.btnDetailAddFile.setOnClickListener {
            detailFileLauncher.launch("*/*")
        }

        // 과제 삭제 시스템
        val deleteAction = View.OnClickListener {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.CustomAlertDialogTheme)
                .setTitle("과제 삭제")
                .setMessage("이 과제를 삭제하시겠습니까?\n삭제 시 영구적으로 삭제됩니다.")
                .setPositiveButton("삭제") { _, _ ->
                    CustomToast.show(this, "과제가 삭제되었습니다.", true)
                    val targetId = assignment.assignmentId
                    val intent = Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    startActivity(intent)
                    finish()
                    deleteAssignmentCompletely(targetId)
                }
                .setNegativeButton("취소", null)
                .show()
        }

        binding.btnDeleteAssignment.setOnClickListener(deleteAction)
    }

    private val timerHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val timerRunnable = object : Runnable {
        override fun run() {
            updateCountdownTimer()
            timerHandler.postDelayed(this, 1000)
        }
    }

    private fun updateCountdownTimer() {
        if (!::assignment.isInitialized || assignment.isSubmitted) {
            binding.tvDetailCountdown.visibility = View.GONE
            return
        }

        val diff = assignment.dueDate - System.currentTimeMillis()
        if (diff > 0) {
            val hours = diff / (1000 * 60 * 60)
            val minutes = (diff % (1000 * 60 * 60)) / (1000 * 60)
            val seconds = (diff % (1000 * 60)) / 1000
            binding.tvDetailCountdown.visibility = View.VISIBLE
            binding.tvDetailCountdown.text = String.format("⏱️ 마감까지 남은 시간: %02d시간 %02d분 %02d초", hours, minutes, seconds)
        } else {
            binding.tvDetailCountdown.visibility = View.GONE
        }
    }

    override fun onResume() {
        super.onResume()
        timerHandler.post(timerRunnable)
        if (::assignment.isInitialized && assignment.assignmentId.isNotEmpty()) {
            db.collection("assignments").document(assignment.assignmentId).get()
                .addOnSuccessListener { doc ->
                    if (doc != null && doc.exists()) {
                        val updated = doc.toObject(Assignment::class.java)
                        if (updated != null) {
                            updated.assignmentId = doc.id
                            assignment = updated
                            displayDetails()
                        }
                    }
                }
        }
    }

    override fun onPause() {
        super.onPause()
        timerHandler.removeCallbacks(timerRunnable)
    }

    private fun displayDetails() {
        val subColor = SubjectColorHelper.getColorInt(assignment.subject)
        binding.tvDetailSubject.text = assignment.subject
        binding.tvDetailSubject.backgroundTintList = ColorStateList.valueOf(subColor)

        binding.tvDetailTitle.text = assignment.title
        binding.tvDetailDescription.text = if (assignment.description.isNotEmpty()) assignment.description else "과제 설명 내용이 없습니다."

        val now = System.currentTimeMillis()
        val isExpired = !assignment.isSubmitted && (assignment.dueDate <= 0L || assignment.dueDate < now)

        binding.tvDetailStatus.text = when {
            assignment.isSubmitted -> "제출 상태 : 제출 완료"
            isExpired -> "제출 상태 : 기한 만료됨"
            else -> "제출 상태 : 진행 중"
        }

        if (isExpired) {
            binding.tvDetailStatus.setTextColor(ContextCompat.getColor(this, R.color.error))
            binding.tvDetailDday.text = "만료됨"
            binding.tvDetailDday.backgroundTintList = ContextCompat.getColorStateList(this, R.color.error)
        } else if (assignment.isSubmitted) {
            binding.tvDetailStatus.setTextColor(ContextCompat.getColor(this, R.color.success))
            binding.tvDetailDday.text = "완료"
            binding.tvDetailDday.backgroundTintList = ContextCompat.getColorStateList(this, R.color.success)
        } else {
            binding.tvDetailStatus.setTextColor(ContextCompat.getColor(this, R.color.primary))
            val diff = assignment.dueDate - now
            val dDay = diff / (1000 * 60 * 60 * 24)
            binding.tvDetailDday.text = if (dDay == 0L) "D-Day" else "D-$dDay"
            binding.tvDetailDday.backgroundTintList = ContextCompat.getColorStateList(this, if (dDay <= 3) R.color.error else R.color.accent)
        }

        binding.btnCheckSubmit.text = if (assignment.isSubmitted) "진행 상태로 변경하기" else "제출 완료 체크"

        val sdf = SimpleDateFormat("yyyy.MM.dd (E) HH:mm", Locale.KOREAN)
        binding.tvDetailDate.text = if (assignment.dueDate > 0L) sdf.format(Date(assignment.dueDate)) else "미지정"

        loadAndRenderAttachments()
    }

    private fun loadAndRenderAttachments() {
        db.collection("attachments")
            .whereEqualTo("assignmentId", assignment.assignmentId)
            .get()
            .addOnSuccessListener { documents ->
                attachedFilesList.clear()
                for (doc in documents) {
                    val file = doc.toObject(AttachmentFile::class.java)
                    file.fileId = doc.id
                    attachedFilesList.add(file)
                }

                binding.llDetailAttachmentsContainer.removeAllViews()

                if (attachedFilesList.isEmpty()) {
                    binding.tvDetailNoFiles.visibility = View.VISIBLE
                } else {
                    binding.tvDetailNoFiles.visibility = View.GONE

                    for (file in attachedFilesList) {
                        val card = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(28, 24, 28, 24)
                            background = ContextCompat.getDrawable(this@AssignmentDetailActivity, R.drawable.bg_item_card)
                            elevation = 2f
                            val params = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            )
                            params.setMargins(0, 0, 0, 16)
                            layoutParams = params
                        }

                        // Row 1: 확장자 배지 + 파일명 + 용량
                        val row1 = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            val params = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            )
                            layoutParams = params
                        }

                        val extension = file.fileName.substringAfterLast('.', "").uppercase()
                        val extTag = if (extension.isNotEmpty() && extension.length <= 4) extension else "FILE"

                        val extBadge = TextView(this).apply {
                            text = extTag
                            textSize = 10f
                            typeface = android.graphics.Typeface.DEFAULT_BOLD
                            setTextColor(ContextCompat.getColor(this@AssignmentDetailActivity, R.color.white))
                            background = ContextCompat.getDrawable(this@AssignmentDetailActivity, R.drawable.bg_dday_badge)
                            backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this@AssignmentDetailActivity, R.color.primary))
                            setPadding(14, 4, 14, 4)
                            val params = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            )
                            params.setMargins(0, 0, 12, 0)
                            layoutParams = params
                        }

                        val tvName = TextView(this).apply {
                            text = file.fileName
                            textSize = 14f
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            typeface = android.graphics.Typeface.DEFAULT_BOLD
                            setTextColor(ContextCompat.getColor(this@AssignmentDetailActivity, R.color.text_main))
                            val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                            layoutParams = params
                        }

                        val sizeKb = file.fileSize / 1024L
                        val sizeStr = if (sizeKb > 1024) String.format("%.1f MB", sizeKb / 1024.0) else "$sizeKb KB"

                        val tvSize = TextView(this).apply {
                            text = sizeStr
                            textSize = 12f
                            setTextColor(ContextCompat.getColor(this@AssignmentDetailActivity, R.color.text_sub))
                            val params = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            )
                            params.setMargins(12, 0, 0, 0)
                            layoutParams = params
                        }

                        row1.addView(extBadge)
                        row1.addView(tvName)
                        row1.addView(tvSize)

                        // Row 2: 액션 버튼 행 (열기 | 삭제)
                        val row2 = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.END
                            val params = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            )
                            params.setMargins(0, 16, 0, 0)
                            layoutParams = params
                        }

                        val buttonHeightPx = (42 * resources.displayMetrics.density).toInt()

                        val btnOpen = Button(this).apply {
                            text = "🔍 열기"
                            textSize = 13f
                            typeface = android.graphics.Typeface.DEFAULT_BOLD
                            setTextColor(ContextCompat.getColor(this@AssignmentDetailActivity, R.color.primary))
                            backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this@AssignmentDetailActivity, R.color.primary_light))
                            setPadding(0, 0, 0, 0)
                            val params = LinearLayout.LayoutParams(0, buttonHeightPx, 1f)
                            params.setMargins(0, 0, 10, 0)
                            layoutParams = params

                            setOnClickListener {
                                if (file.fileUrl.isNotEmpty()) {
                                    try {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(file.fileUrl))
                                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        startActivity(intent)
                                    } catch (e: Exception) {
                                        Toast.makeText(this@AssignmentDetailActivity, "열 수 있는 앱이 설치되어 있지 않습니다.", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }

                        val btnDelete = Button(this).apply {
                            text = "🗑️ 삭제"
                            textSize = 13f
                            typeface = android.graphics.Typeface.DEFAULT_BOLD
                            setTextColor(ContextCompat.getColor(this@AssignmentDetailActivity, R.color.white))
                            backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this@AssignmentDetailActivity, R.color.error))
                            setPadding(0, 0, 0, 0)
                            val params = LinearLayout.LayoutParams(0, buttonHeightPx, 1f)
                            params.setMargins(10, 0, 0, 0)
                            layoutParams = params

                            setOnClickListener {
                                if (file.fileId.isNotEmpty()) {
                                    db.collection("attachments").document(file.fileId).delete()
                                    if (file.fileUrl.startsWith("http")) {
                                        try {
                                            storage.getReferenceFromUrl(file.fileUrl).delete()
                                        } catch (e: Exception) {
                                            // ignore
                                        }
                                    }
                                    Toast.makeText(this@AssignmentDetailActivity, "첨부파일이 삭제되었습니다.", Toast.LENGTH_SHORT).show()
                                    loadAndRenderAttachments()
                                }
                            }
                        }

                        row2.addView(btnOpen)
                        row2.addView(btnDelete)

                        card.addView(row1)
                        card.addView(row2)

                        binding.llDetailAttachmentsContainer.addView(card)
                    }
                }
            }
    }

    private fun getFileSizeFromUri(uri: Uri): Long {
        var size = 0L
        try {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                if (sizeIndex != -1 && cursor.moveToFirst()) {
                    size = cursor.getLong(sizeIndex)
                }
            }
            if (size <= 0L) {
                contentResolver.openInputStream(uri)?.use { stream ->
                    size = stream.available().toLong()
                }
            }
        } catch (e: Exception) {
            size = 0L
        }
        return size
    }

    private fun getFileNameFromUri(uri: Uri): String {
        var name = "첨부파일"
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (nameIndex != -1 && cursor.moveToFirst()) {
                name = cursor.getString(nameIndex)
            }
        }
        return name
    }

    private fun deleteAssignmentCompletely(assignmentId: String) {
        db.collection("attachments")
            .whereEqualTo("assignmentId", assignmentId)
            .get()
            .addOnSuccessListener { files ->
                for (fileDoc in files) {
                    val fileObj = fileDoc.toObject(AttachmentFile::class.java)
                    if (fileObj.fileUrl.startsWith("http")) {
                        try {
                            storage.getReferenceFromUrl(fileObj.fileUrl).delete()
                        } catch (e: Exception) {
                            // ignore
                        }
                    }
                    db.collection("attachments").document(fileDoc.id).delete()
                }
            }

        db.collection("memos").whereEqualTo("assignmentId", assignmentId).get()
            .addOnSuccessListener { memos ->
                for (memoDoc in memos) {
                    db.collection("memos").document(memoDoc.id).delete()
                }
            }

        db.collection("notifications").document(assignmentId).delete()
        db.collection("assignments").document(assignmentId).delete()
    }

    private fun cancelAlarm(assignmentId: String) {
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val intent = Intent().setClassName(this, "com.underdog.underdog.AlarmReceiver")
        val pIntent = android.app.PendingIntent.getBroadcast(
            this,
            assignmentId.hashCode(),
            intent,
            android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        if (pIntent != null) {
            alarmManager.cancel(pIntent)
        }
    }
}
