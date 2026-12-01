package com.underdog.underdog

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.underdog.underdog.databinding.ActivitySubjectSetupBinding

class SubjectSetupActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySubjectSetupBinding
    private lateinit var auth: FirebaseAuth
    private lateinit var db: FirebaseFirestore

    private val subjectsList = mutableListOf<String>()
    private var isEditMode = false

    private var isMultiDeleteMode = false
    private val selectedSubjects = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySubjectSetupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        auth = FirebaseAuth.getInstance()
        db = FirebaseFirestore.getInstance()
        ensureAnonymousLogin()

        isEditMode = intent.getBooleanExtra("IS_EDIT_MODE", false)

        if (isEditMode) {
            binding.btnSubjectBack.visibility = View.VISIBLE
            binding.btnSubjectBack.setOnClickListener { finish() }
            binding.btnStartApp.text = "과목 수정 완료"
        }

        loadSavedSubjects()
        renderSubjectList()

        binding.btnAddSubject.setOnClickListener {
            val newSub = binding.etNewSubject.text.toString().trim()
            if (newSub.isEmpty()) {
                CustomToast.show(this, "과목명을 입력해 주세요.", false)
                return@setOnClickListener
            }
            if (subjectsList.contains(newSub)) {
                CustomToast.show(this, "이미 등록된 과목입니다.", false)
                return@setOnClickListener
            }
            subjectsList.add(newSub)
            binding.etNewSubject.text.clear()
            saveSubjectsToPrefs()
            renderSubjectList()
        }

        // 선택 삭제 모드 토글
        binding.btnMultiDeleteSubjectToggle.setOnClickListener {
            isMultiDeleteMode = !isMultiDeleteMode
            if (isMultiDeleteMode) {
                binding.layoutSubjectMultiDeleteBar.visibility = View.VISIBLE
                binding.btnMultiDeleteSubjectToggle.text = "완료"
            } else {
                binding.layoutSubjectMultiDeleteBar.visibility = View.GONE
                binding.btnMultiDeleteSubjectToggle.text = "선택 삭제"
                selectedSubjects.clear()
            }
            renderSubjectList()
        }

        // 전체 선택 / 전체 해제
        binding.btnSelectAllSubjects.setOnClickListener {
            if (selectedSubjects.size == subjectsList.size && subjectsList.isNotEmpty()) {
                selectedSubjects.clear()
                binding.btnSelectAllSubjects.text = "전체 선택"
            } else {
                selectedSubjects.clear()
                selectedSubjects.addAll(subjectsList)
                binding.btnSelectAllSubjects.text = "전체 해제"
            }
            renderSubjectList()
        }

        // 선택 삭제 취소
        binding.btnCancelSubjectMultiDelete.setOnClickListener {
            isMultiDeleteMode = false
            binding.layoutSubjectMultiDeleteBar.visibility = View.GONE
            binding.btnMultiDeleteSubjectToggle.text = "선택 삭제"
            selectedSubjects.clear()
            renderSubjectList()
        }

        // 선택한 과목 일괄 삭제 실행 (등록된 과제 존재 유무 검사)
        binding.btnExecuteSubjectMultiDelete.setOnClickListener {
            if (selectedSubjects.isEmpty()) {
                CustomToast.show(this, "삭제할 과목을 선택해 주세요.", false)
                return@setOnClickListener
            }

            checkAndExecuteSubjectDeletion(selectedSubjects.toSet())
        }

        binding.btnStartApp.setOnClickListener {
            if (subjectsList.isEmpty()) {
                CustomToast.show(this, "최소 1개 이상의 과목을 등록해 주세요.", false)
                return@setOnClickListener
            }

            saveSubjectsToPrefs()

            if (isEditMode) {
                CustomToast.show(this, "수강 과목이 반영되었습니다.", true)
                finish()
            } else {
                CustomToast.show(this, "수강 과목 설정이 완료되었습니다!", true)
                val intent = Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
                startActivity(intent)
                finish()
            }
        }
    }

    private fun checkAndExecuteSubjectDeletion(subjectsToDelete: Set<String>) {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrEmpty()) {
            performDeletion(subjectsToDelete)
            return
        }

        db.collection("assignments")
            .whereEqualTo("writerId", uid)
            .get()
            .addOnSuccessListener { documents ->
                val activeSubjectCounts = mutableMapOf<String, Int>()
                for (doc in documents) {
                    val sub = doc.getString("subject") ?: ""
                    if (sub.isNotEmpty()) {
                        activeSubjectCounts[sub] = (activeSubjectCounts[sub] ?: 0) + 1
                    }
                }

                val blockedSubjects = mutableListOf<String>()
                val allowedToDelete = mutableListOf<String>()

                for (sub in subjectsToDelete) {
                    val count = activeSubjectCounts[sub] ?: 0
                    if (count > 0) {
                        blockedSubjects.add("• '$sub' (등록된 과제 ${count}개)")
                    } else {
                        allowedToDelete.add(sub)
                    }
                }

                if (blockedSubjects.isNotEmpty()) {
                    val msg = "다음 과목은 이미 등록된 과제가 있어 삭제할 수 없습니다:\n\n" +
                            blockedSubjects.joinToString("\n") +
                            "\n\n해당 과목을 삭제하시려면 먼저 등록된 과제를 삭제해 주세요."

                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.CustomAlertDialogTheme)
                        .setTitle("⚠️ 과목 삭제 불가 안내")
                        .setMessage(msg)
                        .setPositiveButton("확인", null)
                        .show()
                }

                if (allowedToDelete.isNotEmpty()) {
                    performDeletion(allowedToDelete.toSet())
                } else {
                    selectedSubjects.clear()
                    isMultiDeleteMode = false
                    binding.layoutSubjectMultiDeleteBar.visibility = View.GONE
                    binding.btnMultiDeleteSubjectToggle.text = "선택 삭제"
                    renderSubjectList()
                }
            }
            .addOnFailureListener {
                performDeletion(subjectsToDelete)
            }
    }

    private fun performDeletion(toDelete: Set<String>) {
        subjectsList.removeAll(toDelete)
        saveSubjectsToPrefs()
        CustomToast.show(this, "${toDelete.size}개 과목이 삭제되었습니다.", true)

        selectedSubjects.clear()
        isMultiDeleteMode = false
        binding.layoutSubjectMultiDeleteBar.visibility = View.GONE
        binding.btnMultiDeleteSubjectToggle.text = "선택 삭제"
        renderSubjectList()
    }

    private fun ensureAnonymousLogin() {
        if (auth.currentUser == null) {
            auth.signInAnonymously()
        }
    }

    private fun loadSavedSubjects() {
        val prefs = getSharedPreferences("UnderDoGPrefs", Context.MODE_PRIVATE)
        val savedSet = prefs.getStringSet("USER_SUBJECTS", null)

        subjectsList.clear()
        if (savedSet.isNullOrEmpty()) {
            subjectsList.addAll(listOf("스마트앱프로젝트", "자바프로그래밍", "데이터베이스", "컴퓨터네트워크"))
        } else {
            subjectsList.addAll(savedSet)
        }
    }

    private fun saveSubjectsToPrefs() {
        val prefs = getSharedPreferences("UnderDoGPrefs", Context.MODE_PRIVATE)
        prefs.edit().apply {
            putStringSet("USER_SUBJECTS", subjectsList.toSet())
            putBoolean("IS_SETUP_COMPLETED", true)
            apply()
        }
    }

    private fun renderSubjectList() {
        binding.tvSubjectListHeader.text = "등록된 수강 과목 목록 (총 ${subjectsList.size}개)"
        binding.llSubjectListContainer.removeAllViews()

        for (subject in subjectsList) {
            val cardView = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(32, 24, 32, 24)
                background = ContextCompat.getDrawable(this@SubjectSetupActivity, R.drawable.bg_item_card)
                elevation = 2f
                val params = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                )
                params.setMargins(0, 0, 0, 16)
                layoutParams = params
            }

            // 다중 선택 모드일 때만 체크박스 표시
            val checkBox = CheckBox(this).apply {
                visibility = if (isMultiDeleteMode) View.VISIBLE else View.GONE
                isChecked = selectedSubjects.contains(subject)
                setOnCheckedChangeListener { _, isChecked ->
                    if (isChecked) {
                        selectedSubjects.add(subject)
                    } else {
                        selectedSubjects.remove(subject)
                    }
                }
                val params = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                )
                params.setMargins(0, 0, 16, 0)
                layoutParams = params
            }

            val colorBar = View(this).apply {
                val colorInt = SubjectColorHelper.getColorInt(subject)
                backgroundTintList = ColorStateList.valueOf(colorInt)
                background = ContextCompat.getDrawable(this@SubjectSetupActivity, R.drawable.bg_dday_badge)
                val params = android.widget.LinearLayout.LayoutParams(12, 40)
                params.setMargins(0, 0, 24, 0)
                layoutParams = params
            }

            val tvSubject = TextView(this).apply {
                text = subject
                textSize = 15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(ContextCompat.getColor(this@SubjectSetupActivity, R.color.text_main))
                val params = android.widget.LinearLayout.LayoutParams(
                    0,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
                layoutParams = params
            }

            if (isMultiDeleteMode) {
                cardView.setOnClickListener {
                    val newState = !selectedSubjects.contains(subject)
                    if (newState) {
                        selectedSubjects.add(subject)
                    } else {
                        selectedSubjects.remove(subject)
                    }
                    checkBox.isChecked = newState
                }
            }

            cardView.addView(checkBox)
            cardView.addView(colorBar)
            cardView.addView(tvSubject)

            binding.llSubjectListContainer.addView(cardView)
        }
    }
}
