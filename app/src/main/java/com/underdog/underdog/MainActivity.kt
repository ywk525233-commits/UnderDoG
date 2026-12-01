package com.underdog.underdog

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.storage.FirebaseStorage
import com.underdog.underdog.databinding.ActivityMainBinding
import com.underdog.underdog.databinding.ItemAssignmentBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var db: FirebaseFirestore
    private lateinit var auth: FirebaseAuth

    private var allAssignments = mutableListOf<Assignment>()
    private var filteredList = mutableListOf<Assignment>()
    private lateinit var adapter: AssignmentAdapter

    private var currentFilterMode = "ALL"
    private var currentSubjectFilter = "ALL"
    private var isMultiDeleteMode = false
    private val selectedAssignmentIds = mutableSetOf<String>()
    private val dismissedUrgentIds = mutableSetOf<String>()
    private var snapshotListener: com.google.firebase.firestore.ListenerRegistration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("UnderDoGPrefs", Context.MODE_PRIVATE)
        val isSetupCompleted = prefs.getBoolean("IS_SETUP_COMPLETED", false)
        if (!isSetupCompleted) {
            val intent = Intent(this, SubjectSetupActivity::class.java)
            startActivity(intent)
            finish()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        db = FirebaseFirestore.getInstance()
        auth = FirebaseAuth.getInstance()

        if (auth.currentUser == null) {
            auth.signInAnonymously()
        }

        setupRecyclerView()
        setupUpperFilterListeners()
        setupCustomBottomTabListeners()
        setupSearchListener()
        checkNotificationPermission()

        binding.btnMultiDeleteToggle.setOnClickListener {
            isMultiDeleteMode = !isMultiDeleteMode
            if (isMultiDeleteMode) {
                binding.layoutMultiDeleteBar.visibility = View.VISIBLE
                binding.btnMultiDeleteToggle.text = "완료"
            } else {
                binding.layoutMultiDeleteBar.visibility = View.GONE
                binding.btnMultiDeleteToggle.text = "선택 삭제"
                selectedAssignmentIds.clear()
            }
            setupRecyclerView()
        }

        binding.btnSelectAllMultiDelete.setOnClickListener {
            if (selectedAssignmentIds.size == filteredList.size && filteredList.isNotEmpty()) {
                selectedAssignmentIds.clear()
                binding.btnSelectAllMultiDelete.text = "전체 선택"
            } else {
                selectedAssignmentIds.clear()
                for (item in filteredList) {
                    selectedAssignmentIds.add(item.assignmentId)
                }
                binding.btnSelectAllMultiDelete.text = "전체 해제"
            }
            setupRecyclerView()
        }

        binding.btnCancelMultiDelete.setOnClickListener {
            isMultiDeleteMode = false
            binding.layoutMultiDeleteBar.visibility = View.GONE
            binding.btnMultiDeleteToggle.text = "선택 삭제"
            selectedAssignmentIds.clear()
            setupRecyclerView()
        }

        binding.btnExecuteMultiDelete.setOnClickListener {
            if (selectedAssignmentIds.isEmpty()) {
                CustomToast.show(this, "삭제할 과제를 선택해주세요.", false)
                return@setOnClickListener
            }

            com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.CustomAlertDialogTheme)
                .setTitle("선택 과제 일괄 삭제")
                .setMessage("선택한 ${selectedAssignmentIds.size}개의 과제를 삭제하시겠습니까?\n삭제 시 영구적으로 삭제됩니다.")
                .setPositiveButton("삭제") { _, _ ->
                    for (id in selectedAssignmentIds) {
                        deleteAssignmentCompletely(id)
                    }
                    CustomToast.show(this, "선택한 과제가 일괄 삭제되었습니다.", true)
                    isMultiDeleteMode = false
                    binding.layoutMultiDeleteBar.visibility = View.GONE
                    binding.btnMultiDeleteToggle.text = "선택 삭제"
                    selectedAssignmentIds.clear()
                    loadAssignments()
                }
                .setNegativeButton("취소", null)
                .show()
        }

        binding.fabAdd.setOnClickListener {
            startActivity(Intent(this, EditAssignmentActivity::class.java))
        }
    }

    private fun checkNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        setupSubjectFilterChips()
        loadAssignments()
    }

    private fun setupRecyclerView() {
        adapter = AssignmentAdapter(filteredList, isMultiDeleteMode, selectedAssignmentIds) { assignment ->
            val intent = Intent(this, AssignmentDetailActivity::class.java)
            intent.putExtra("ASSIGNMENT", assignment)
            startActivity(intent)
        }
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
    }

    private fun loadAssignments() {
        val uid = auth.currentUser?.uid ?: return

        snapshotListener?.remove()
        snapshotListener = db.collection("assignments")
            .whereEqualTo("writerId", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener

                allAssignments.clear()
                for (doc in snapshot.documents) {
                    val item = doc.toObject(Assignment::class.java)
                    if (item != null) {
                        item.assignmentId = doc.id
                        allAssignments.add(item)
                    }
                }
                setupSubjectFilterChips()
                applyFilterAndSearch()
            }
    }

    private fun setupSubjectFilterChips() {
        binding.chipGroupSubjectFilter.removeAllViews()

        val subjectSet = mutableSetOf<String>()
        val prefs = getSharedPreferences("UnderDoGPrefs", Context.MODE_PRIVATE)
        val savedSet = prefs.getStringSet("USER_SUBJECTS", null)
        if (!savedSet.isNullOrEmpty()) {
            subjectSet.addAll(savedSet)
        }
        for (item in allAssignments) {
            if (item.subject.isNotEmpty()) {
                subjectSet.add(item.subject)
            }
        }

        val allChip = Chip(this).apply {
            text = "전체 과목"
            isCheckable = true
            isChecked = (currentSubjectFilter == "ALL")
            if (isChecked) {
                chipBackgroundColor = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.primary))
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.white))
            } else {
                setChipBackgroundColorResource(R.color.white)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_sub))
            }

            setOnClickListener {
                currentSubjectFilter = "ALL"
                setupSubjectFilterChips()
                applyFilterAndSearch()
            }
        }
        binding.chipGroupSubjectFilter.addView(allChip)

        for (sub in subjectSet) {
            val isSel = (currentSubjectFilter == sub)
            val colorInt = SubjectColorHelper.getColorInt(sub)

            val chip = Chip(this).apply {
                text = sub
                isCheckable = true
                isChecked = isSel
                if (isSel) {
                    chipBackgroundColor = ColorStateList.valueOf(colorInt)
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.white))
                } else {
                    setChipBackgroundColorResource(R.color.white)
                    setTextColor(colorInt)
                }

                setOnClickListener {
                    currentSubjectFilter = sub
                    setupSubjectFilterChips()
                    applyFilterAndSearch()
                }
            }
            binding.chipGroupSubjectFilter.addView(chip)
        }
    }

    private fun applyFilterAndSearch() {
        val searchQuery = binding.etSearch.text.toString().trim().lowercase()
        filteredList.clear()

        var countProgress = 0
        var countExpired = 0
        var countDone = 0

        val now = System.currentTimeMillis()
        for (item in allAssignments) {
            val isExpired = !item.isSubmitted && (item.dueDate <= 0L || item.dueDate < now)

            if (item.isSubmitted) countDone++
            else if (isExpired) countExpired++
            else countProgress++

            val matchFilter = when (currentFilterMode) {
                "PROGRESS" -> !item.isSubmitted && !isExpired
                "EXPIRED" -> isExpired
                "DONE" -> item.isSubmitted
                else -> true
            }

            val matchSearch = item.title.lowercase().contains(searchQuery) ||
                    item.subject.lowercase().contains(searchQuery)

            val matchSubject = (currentSubjectFilter == "ALL" || item.subject == currentSubjectFilter)

            if (matchFilter && matchSearch && matchSubject) {
                filteredList.add(item)
            }
        }

        binding.tvCountProgress.text = "${countProgress}개"
        binding.tvCountExpired.text = "${countExpired}개"
        binding.tvCountDone.text = "${countDone}개"

        // 24시간 이내 마감 임박 과제 감지 및 긴급 안내 배너 표출 (닫기 지원)
        val now24h = now + (24 * 60 * 60 * 1000L)
        val urgentItem = allAssignments
            .filter { !it.isSubmitted && it.dueDate > now && it.dueDate <= now24h && !dismissedUrgentIds.contains(it.assignmentId) }
            .minByOrNull { it.dueDate }

        if (urgentItem != null) {
            val diffHours = Math.max(1L, (urgentItem.dueDate - now) / (1000 * 60 * 60L))
            binding.layoutUrgentBanner.visibility = View.VISIBLE
            binding.tvUrgentMessage.text = "[${urgentItem.subject}] '${urgentItem.title}' 마감까지 ${diffHours}시간 남음!"
            binding.btnUrgentGo.setOnClickListener {
                val intent = Intent(this, AssignmentDetailActivity::class.java)
                intent.putExtra("ASSIGNMENT", urgentItem)
                startActivity(intent)
            }
            binding.btnDismissUrgent.setOnClickListener {
                dismissedUrgentIds.add(urgentItem.assignmentId)
                binding.layoutUrgentBanner.visibility = View.GONE
            }
        } else {
            binding.layoutUrgentBanner.visibility = View.GONE
        }

        // 과제 목록 정렬: 진행 중 과제(마감 임박 오름차순) -> 만료 과제 -> 제출 완료 과제
        filteredList.sortWith(Comparator { a1, a2 ->
            val exp1 = !a1.isSubmitted && (a1.dueDate <= 0L || a1.dueDate < now)
            val exp2 = !a2.isSubmitted && (a2.dueDate <= 0L || a2.dueDate < now)

            val p1 = when {
                a1.isSubmitted -> 2
                exp1 -> 1
                else -> 0
            }
            val p2 = when {
                a2.isSubmitted -> 2
                exp2 -> 1
                else -> 0
            }

            if (p1 != p2) {
                p1.compareTo(p2)
            } else {
                a1.dueDate.compareTo(a2.dueDate)
            }
        })

        adapter.notifyDataSetChanged()

        if (filteredList.isEmpty()) {
            binding.layoutMainEmpty.visibility = View.VISIBLE
            binding.recyclerView.visibility = View.GONE
        } else {
            binding.layoutMainEmpty.visibility = View.GONE
            binding.recyclerView.visibility = View.VISIBLE
        }
    }

    private fun setupUpperFilterListeners() {
        binding.btnFilterAll.setOnClickListener { updateFilterTab("ALL") }
        binding.btnFilterProgress.setOnClickListener { updateFilterTab("PROGRESS") }
        binding.btnFilterExpired.setOnClickListener { updateFilterTab("EXPIRED") }
        binding.btnFilterDone.setOnClickListener { updateFilterTab("DONE") }
    }

    private fun setupCustomBottomTabListeners() {
        binding.tabHome.setOnClickListener {
            updateFilterTab("ALL")
        }

        binding.tabSubject.setOnClickListener {
            val intent = Intent(this, SubjectSetupActivity::class.java)
            intent.putExtra("IS_EDIT_MODE", true)
            startActivity(intent)
        }

        binding.tabNotification.setOnClickListener {
            val colorPrimary = ContextCompat.getColor(this, R.color.primary)
            val colorSub = ContextCompat.getColor(this, R.color.text_sub)

            binding.ivTabHome.setColorFilter(colorSub)
            binding.tvTabHome.setTextColor(colorSub)

            binding.ivTabNotification.setColorFilter(colorPrimary)
            binding.tvTabNotification.setTextColor(colorPrimary)

            val intent = Intent(this, NotificationListActivity::class.java)
            startActivity(intent)
        }
    }

    private fun updateFilterTab(mode: String) {
        currentFilterMode = mode

        val activeBg = ContextCompat.getColorStateList(this, R.color.primary)
        val inactiveBg = ContextCompat.getColorStateList(this, R.color.white)
        val activeTxt = ContextCompat.getColor(this, R.color.white)
        val inactiveTxt = ContextCompat.getColor(this, R.color.text_sub)

        binding.btnFilterAll.backgroundTintList = if (mode == "ALL") activeBg else inactiveBg
        binding.btnFilterAll.setTextColor(if (mode == "ALL") activeTxt else inactiveTxt)

        binding.btnFilterProgress.backgroundTintList = if (mode == "PROGRESS") activeBg else inactiveBg
        binding.btnFilterProgress.setTextColor(if (mode == "PROGRESS") activeTxt else inactiveTxt)

        binding.btnFilterExpired.backgroundTintList = if (mode == "EXPIRED") activeBg else inactiveBg
        binding.btnFilterExpired.setTextColor(if (mode == "EXPIRED") activeTxt else inactiveTxt)

        binding.btnFilterDone.backgroundTintList = if (mode == "DONE") activeBg else inactiveBg
        binding.btnFilterDone.setTextColor(if (mode == "DONE") activeTxt else inactiveTxt)

        val colorPrimary = ContextCompat.getColor(this, R.color.primary)
        val colorSub = ContextCompat.getColor(this, R.color.text_sub)

        binding.ivTabHome.setColorFilter(if (mode == "ALL") colorPrimary else colorSub)
        binding.tvTabHome.setTextColor(if (mode == "ALL") colorPrimary else colorSub)

        applyFilterAndSearch()
    }

    private fun setupSearchListener() {
        binding.btnClearSearch.setOnClickListener {
            binding.etSearch.text.clear()
        }

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                binding.btnClearSearch.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                applyFilterAndSearch()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun deleteAssignmentCompletely(assignmentId: String) {
        val storage = FirebaseStorage.getInstance()

        db.collection("attachments")
            .whereEqualTo("assignmentId", assignmentId)
            .get()
            .addOnSuccessListener { files ->
                for (fileDoc in files) {
                    val fileObj = fileDoc.toObject(AttachmentFile::class.java)
                    if (fileObj.fileUrl.isNotEmpty()) {
                        try {
                            storage.getReferenceFromUrl(fileObj.fileUrl).delete()
                        } catch (e: Exception) {
                            // ignore
                        }
                    }
                    db.collection("attachments").document(fileDoc.id).delete()
                }
            }

        db.collection("memos")
            .whereEqualTo("assignmentId", assignmentId)
            .get()
            .addOnSuccessListener { memos ->
                for (memoDoc in memos) {
                    db.collection("memos").document(memoDoc.id).delete()
                }
            }

        db.collection("notifications").document(assignmentId).delete()
        db.collection("assignments").document(assignmentId).delete()
    }
}

class AssignmentAdapter(
    private val list: List<Assignment>,
    private val isMultiDeleteMode: Boolean,
    private val selectedIds: MutableSet<String>,
    private val onClick: (Assignment) -> Unit
) : RecyclerView.Adapter<AssignmentAdapter.ViewHolder>() {

    class ViewHolder(val binding: ItemAssignmentBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAssignmentBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = list[position]
        val context = holder.itemView.context

        holder.binding.tvTitle.text = item.title

        val subColor = SubjectColorHelper.getColorInt(item.subject)
        holder.binding.tvSubject.text = item.subject
        holder.binding.tvSubject.backgroundTintList = ColorStateList.valueOf(subColor)

        val sdf = SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.KOREAN)
        holder.binding.tvDueDate.text = sdf.format(Date(item.dueDate))

        val now = System.currentTimeMillis()
        val isExpired = !item.isSubmitted && (item.dueDate <= 0L || item.dueDate < now)
        val diff = item.dueDate - now
        val dDay = diff / (1000 * 60 * 60 * 24)

        if (item.isSubmitted) {
            holder.binding.root.alpha = 0.7f
            holder.binding.tvStatus.text = "제출완료"
            holder.binding.tvStatus.setTextColor(ContextCompat.getColor(context, R.color.success))
            holder.binding.viewStatusIndicator.setBackgroundColor(ContextCompat.getColor(context, R.color.success))
            holder.binding.tvDday.text = "완료"
            holder.binding.tvDday.backgroundTintList = ContextCompat.getColorStateList(context, R.color.success)
        } else if (isExpired) {
            holder.binding.root.alpha = 0.65f
            holder.binding.tvStatus.text = "만료됨"
            holder.binding.tvStatus.setTextColor(ContextCompat.getColor(context, R.color.error))
            holder.binding.viewStatusIndicator.setBackgroundColor(ContextCompat.getColor(context, R.color.error))
            holder.binding.tvDday.text = "만료됨"
            holder.binding.tvDday.backgroundTintList = ContextCompat.getColorStateList(context, R.color.error)
        } else {
            holder.binding.root.alpha = 1.0f
            holder.binding.tvStatus.text = "진행중"
            holder.binding.tvStatus.setTextColor(ContextCompat.getColor(context, R.color.accent))
            holder.binding.viewStatusIndicator.setBackgroundColor(ContextCompat.getColor(context, R.color.accent))

            if (dDay == 0L) {
                holder.binding.tvDday.text = "D-Day"
                holder.binding.tvDday.backgroundTintList = ContextCompat.getColorStateList(context, R.color.error)
            } else if (dDay <= 3) {
                holder.binding.tvDday.text = "D-$dDay"
                holder.binding.tvDday.backgroundTintList = ContextCompat.getColorStateList(context, R.color.error)
            } else if (dDay <= 7) {
                holder.binding.tvDday.text = "D-$dDay"
                holder.binding.tvDday.backgroundTintList = ContextCompat.getColorStateList(context, R.color.accent)
            } else {
                holder.binding.tvDday.text = "D-$dDay"
                holder.binding.tvDday.backgroundTintList = ContextCompat.getColorStateList(context, R.color.primary)
            }
        }

        if (isMultiDeleteMode) {
            holder.binding.tvStatusToggle.visibility = View.GONE
            holder.binding.cbSelect.visibility = View.VISIBLE
            holder.binding.cbSelect.setOnCheckedChangeListener(null)
            holder.binding.cbSelect.isChecked = selectedIds.contains(item.assignmentId)

            holder.binding.cbSelect.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) {
                    selectedIds.add(item.assignmentId)
                } else {
                    selectedIds.remove(item.assignmentId)
                }
            }

            holder.binding.root.setOnClickListener {
                val newState = !selectedIds.contains(item.assignmentId)
                if (newState) {
                    selectedIds.add(item.assignmentId)
                } else {
                    selectedIds.remove(item.assignmentId)
                }
                holder.binding.cbSelect.isChecked = newState
            }
        } else {
            holder.binding.cbSelect.visibility = View.GONE
            holder.binding.tvStatusToggle.visibility = View.VISIBLE

            if (item.isSubmitted) {
                holder.binding.tvStatusToggle.text = "✔ 완료"
                holder.binding.tvStatusToggle.setTextColor(Color.parseColor("#059669"))
                holder.binding.tvStatusToggle.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#D1FAE5"))
            } else {
                holder.binding.tvStatusToggle.text = "○ 진행 중"
                holder.binding.tvStatusToggle.setTextColor(ContextCompat.getColor(context, R.color.text_sub))
                holder.binding.tvStatusToggle.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#F1F5F9"))
            }

            holder.binding.tvStatusToggle.setOnClickListener {
                val nextStatus = !item.isSubmitted
                val updates = mapOf(
                    "isSubmitted" to nextStatus,
                    "updatedAt" to System.currentTimeMillis()
                )
                FirebaseFirestore.getInstance().collection("assignments").document(item.assignmentId).update(updates)

                if (nextStatus) {
                    FirebaseFirestore.getInstance().collection("notifications").document(item.assignmentId).delete()
                    CustomToast.show(context, "🎉 '${item.title}' 과제가 완료 처리되었습니다!", true)
                } else {
                    CustomToast.show(context, "'${item.title}' 진행 중으로 변경되었습니다.", true)
                }
            }

            holder.binding.root.setOnClickListener { onClick(item) }
        }
    }

    override fun getItemCount(): Int = list.size
}
