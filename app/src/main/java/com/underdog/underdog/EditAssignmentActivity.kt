package com.underdog.underdog

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.underdog.underdog.databinding.ActivityEditAssignmentBinding
import java.util.UUID

class EditAssignmentActivity : AppCompatActivity() {
    private lateinit var binding: ActivityEditAssignmentBinding
    private lateinit var db: FirebaseFirestore
    private lateinit var auth: FirebaseAuth
    private lateinit var storage: FirebaseStorage

    private var assignment: Assignment? = null
    private var selectedTimestamp: Long = 0L

    private var selectedUri: Uri? = null
    private var selectedFileName: String = ""
    private var selectedFileSize: Long = 0L

    private val subjectList = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityEditAssignmentBinding.inflate(layoutInflater)
        setContentView(binding.root)

        db = FirebaseFirestore.getInstance()
        auth = FirebaseAuth.getInstance()
        storage = FirebaseStorage.getInstance()

        binding.btnEditBack.setOnClickListener {
            finish()
        }

        loadExistingSubjects()

        // 전달받은 과제 데이터 수신
        assignment = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            intent.getSerializableExtra("ASSIGNMENT", Assignment::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getSerializableExtra("ASSIGNMENT") as? Assignment
        }

        // 과제 수정 모드 시 데이터 바인딩
        assignment?.let {
            binding.etTitle.setText(it.title)
            binding.etDescription.setText(it.description)
            selectedTimestamp = it.dueDate
            binding.btnSave.text = "수정 완료하기"
        }

        setupDateTimePicker()

        // 파일 및 사진 선택 런처 (10MB 용량 제한 검사)
        val fileLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let {
                val size = getFileSizeFromUri(it)
                val limit = 10 * 1024 * 1024L // 10MB
                if (size > limit) {
                    CustomToast.show(this, "10MB 용량 초과 파일은 첨부할 수 없습니다.", false)
                    return@registerForActivityResult
                }
                selectedFileSize = size
                selectedUri = it
                selectedFileName = getFileNameFromUri(it)

                val sizeKb = selectedFileSize / 1024L
                val sizeStr = if (sizeKb > 1024) String.format("%.1f MB", sizeKb / 1024.0) else "$sizeKb KB"

                binding.layoutAttachedFileCard.visibility = View.VISIBLE
                binding.tvFileName.text = selectedFileName
                binding.tvFileSize.text = "용량: $sizeStr"

                CustomToast.show(this, "참고 파일(사진)이 선택되었습니다.", true)
            }
        }

        binding.btnSelectFile.setOnClickListener {
            fileLauncher.launch("*/*")
        }

        // 첨부된 파일 원클릭 삭제 버튼
        binding.btnRemoveFile.setOnClickListener {
            selectedUri = null
            selectedFileName = ""
            selectedFileSize = 0L
            binding.layoutAttachedFileCard.visibility = View.GONE
            CustomToast.show(this, "첨부파일이 삭제되었습니다.", true)
        }

        // 저장 / 수정 버튼 클릭 시
        binding.btnSave.setOnClickListener {
            val subject = binding.spinnerSubject.selectedItem?.toString() ?: "일반"
            val title = binding.etTitle.text.toString().trim()
            val description = binding.etDescription.text.toString().trim()
            val uid = auth.currentUser?.uid ?: "test_user_id"

            if (title.isEmpty()) {
                CustomToast.show(this, "과제 제목은 필수 입력 항목입니다.", false)
                return@setOnClickListener
            }

            if (selectedTimestamp == 0L) {
                selectedTimestamp = System.currentTimeMillis() + (1000 * 60 * 60 * 24 * 2)
            }

            binding.btnSave.isEnabled = false

            if (assignment == null) {
                // 신규 생성 -> 과제 저장 후 알림 설정 화면(NotificationSettingsActivity)으로 즉시 이동!
                val newRef = db.collection("assignments").document()
                val targetId = newRef.id

                val newObj = Assignment(
                    assignmentId = targetId,
                    title = title,
                    subject = subject,
                    dueDate = selectedTimestamp,
                    description = description,
                    isSubmitted = false,
                    writerId = uid,
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
                newRef.set(newObj)

                val uri = selectedUri
                if (uri != null) {
                    val fName = "${UUID.randomUUID()}_$selectedFileName"
                    val ref = storage.reference.child("assignments/$targetId/$fName")

                    val fileObj = AttachmentFile(
                        assignmentId = targetId,
                        fileUrl = uri.toString(),
                        fileName = selectedFileName,
                        fileSize = selectedFileSize,
                        uploadedAt = System.currentTimeMillis()
                    )
                    db.collection("attachments").add(fileObj).addOnSuccessListener { docRef ->
                        ref.putFile(uri).addOnSuccessListener {
                            ref.downloadUrl.addOnSuccessListener { dUrl ->
                                docRef.update("fileUrl", dUrl.toString())
                            }
                        }
                    }
                }

                CustomToast.show(this, "과제가 등록되었습니다. 마감 알림을 설정하세요.", true)

                // 알림 설정 화면으로 자동 전환
                val intent = Intent(this, NotificationSettingsActivity::class.java)
                intent.putExtra("ASSIGNMENT", newObj)
                startActivity(intent)
                finish()
            } else {
                // 기존 데이터 수정 업데이트
                val targetId = assignment!!.assignmentId
                val updates = mapOf(
                    "subject" to subject,
                    "title" to title,
                    "description" to description,
                    "dueDate" to selectedTimestamp,
                    "updatedAt" to System.currentTimeMillis()
                )
                db.collection("assignments").document(targetId).update(updates)

                val uri = selectedUri
                if (uri != null) {
                    val fName = "${UUID.randomUUID()}_$selectedFileName"
                    val ref = storage.reference.child("assignments/$targetId/$fName")

                    val fileObj = AttachmentFile(
                        assignmentId = targetId,
                        fileUrl = uri.toString(),
                        fileName = selectedFileName,
                        fileSize = selectedFileSize,
                        uploadedAt = System.currentTimeMillis()
                    )
                    db.collection("attachments").add(fileObj).addOnSuccessListener { docRef ->
                        ref.putFile(uri).addOnSuccessListener {
                            ref.downloadUrl.addOnSuccessListener { dUrl ->
                                docRef.update("fileUrl", dUrl.toString())
                            }
                        }
                    }
                }

                CustomToast.show(this, "과제 정보가 수정되었습니다.", true)
                finish()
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

    private fun setupDateTimePicker() {
        if (selectedTimestamp != 0L) {
            updateDueDateButtonText(selectedTimestamp)
        }

        binding.btnSelectDueDate.setOnClickListener {
            val calendar = java.util.Calendar.getInstance()
            if (selectedTimestamp != 0L) {
                calendar.timeInMillis = selectedTimestamp
            }

            android.app.DatePickerDialog(
                this,
                { _, year, month, dayOfMonth ->
                    android.app.TimePickerDialog(
                        this,
                        { _, hourOfDay, minute ->
                            calendar.set(year, month, dayOfMonth, hourOfDay, minute, 0)
                            selectedTimestamp = calendar.timeInMillis
                            updateDueDateButtonText(selectedTimestamp)
                        },
                        calendar.get(java.util.Calendar.HOUR_OF_DAY),
                        calendar.get(java.util.Calendar.MINUTE),
                        true
                    ).show()
                },
                calendar.get(java.util.Calendar.YEAR),
                calendar.get(java.util.Calendar.MONTH),
                calendar.get(java.util.Calendar.DAY_OF_MONTH)
            ).show()
        }
    }

    private fun updateDueDateButtonText(timestamp: Long) {
        val sdf = java.text.SimpleDateFormat("yyyy.MM.dd (E) HH:mm", java.util.Locale.KOREAN)
        binding.btnSelectDueDate.text = "마감일시: ${sdf.format(java.util.Date(timestamp))}"
    }

    private fun loadExistingSubjects() {
        val subjectSet = mutableSetOf<String>()

        val prefs = getSharedPreferences("UnderDoGPrefs", Context.MODE_PRIVATE)
        val savedSet = prefs.getStringSet("USER_SUBJECTS", null)
        if (!savedSet.isNullOrEmpty()) {
            subjectSet.addAll(savedSet)
        }

        val uid = auth.currentUser?.uid
        if (!uid.isNullOrEmpty()) {
            db.collection("assignments")
                .whereEqualTo("writerId", uid)
                .get()
                .addOnSuccessListener { documents ->
                    for (doc in documents) {
                        val sub = doc.getString("subject")
                        if (!sub.isNullOrEmpty()) {
                            subjectSet.add(sub)
                        }
                    }
                    updateSubjectSpinner(subjectSet.toList())
                }
                .addOnFailureListener {
                    updateSubjectSpinner(subjectSet.toList())
                }
        } else {
            updateSubjectSpinner(subjectSet.toList())
        }
    }

    private fun updateSubjectSpinner(list: List<String>) {
        subjectList.clear()
        if (list.isEmpty()) {
            subjectList.addAll(listOf("스마트앱프로젝트", "자바프로그래밍", "데이터베이스", "컴퓨터네트워크"))
        } else {
            subjectList.addAll(list)
        }

        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, subjectList)
        binding.spinnerSubject.adapter = adapter

        assignment?.let {
            val pos = subjectList.indexOf(it.subject)
            if (pos != -1) {
                binding.spinnerSubject.setSelection(pos)
            }
        }
    }
}
