package com.underdog.underdog

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.underdog.underdog.databinding.ActivityNotificationListBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class NotificationDisplayItem(
    val setting: NotificationSetting,
    var assignment: Assignment? = null
)

class NotificationListActivity : AppCompatActivity() {
    private lateinit var binding: ActivityNotificationListBinding
    private lateinit var db: FirebaseFirestore

    private val notificationList = mutableListOf<NotificationDisplayItem>()
    private lateinit var adapter: NotificationAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityNotificationListBinding.inflate(layoutInflater)
        setContentView(binding.root)

        db = FirebaseFirestore.getInstance()

        setupRecyclerView()
        loadNotifications()

        // 상단바 뒤로가기 화살표 조작 시 이전 메인 화면으로 복귀
        binding.btnNotificationBack.setOnClickListener {
            finish()
        }

        // 수신함 원클릭 전체 비우기
        binding.btnClearNotifications.setOnClickListener {
            if (notificationList.isEmpty()) {
                CustomToast.show(this, "수신된 알림이 없습니다.", false)
                return@setOnClickListener
            }

            com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.CustomAlertDialogTheme)
                .setTitle("알림 수신함 비우기")
                .setMessage("수신함의 모든 알림 기록을 비우시겠습니까?")
                .setPositiveButton("비우기") { _, _ ->
                    for (item in notificationList) {
                        db.collection("notifications").document(item.setting.assignmentId).delete()
                    }
                    notificationList.clear()
                    adapter.notifyDataSetChanged()
                    binding.layoutEmpty.visibility = View.VISIBLE
                    binding.recyclerNotifications.visibility = View.GONE
                    CustomToast.show(this, "수신함이 비워졌습니다.", true)
                }
                .setNegativeButton("취소", null)
                .show()
        }
    }

    private fun setupRecyclerView() {
        adapter = NotificationAdapter(notificationList) { assignment ->
            val intent = Intent(this, AssignmentDetailActivity::class.java)
            intent.putExtra("ASSIGNMENT", assignment)
            startActivity(intent)
        }
        binding.recyclerNotifications.layoutManager = LinearLayoutManager(this)
        binding.recyclerNotifications.adapter = adapter
    }

    private fun loadNotifications() {
        db.collection("notifications")
            .get()
            .addOnSuccessListener { documents ->
                notificationList.clear()
                val tempMap = mutableMapOf<String, NotificationSetting>()
                for (doc in documents) {
                    val item = doc.toObject(NotificationSetting::class.java)
                    if (item.assignmentId.isNotEmpty()) {
                        tempMap[item.assignmentId] = item
                    }
                }

                if (tempMap.isEmpty()) {
                    binding.layoutEmpty.visibility = View.VISIBLE
                    binding.recyclerNotifications.visibility = View.GONE
                    return@addOnSuccessListener
                }

                db.collection("assignments")
                    .whereIn(FieldPath.documentId(), tempMap.keys.toList())
                    .get()
                    .addOnSuccessListener { assignDocs ->
                        for (doc in assignDocs) {
                            val assign = doc.toObject(Assignment::class.java)
                            assign.assignmentId = doc.id
                            val setting = tempMap[doc.id]
                            if (setting != null) {
                                notificationList.add(NotificationDisplayItem(setting, assign))
                            }
                        }

                        // D-Day 오름차순 정렬 (마감 임박 순 정렬)
                        notificationList.sortBy { it.assignment?.dueDate ?: Long.MAX_VALUE }

                        adapter.notifyDataSetChanged()

                        if (notificationList.isEmpty()) {
                            binding.layoutEmpty.visibility = View.VISIBLE
                            binding.recyclerNotifications.visibility = View.GONE
                        } else {
                            binding.layoutEmpty.visibility = View.GONE
                            binding.recyclerNotifications.visibility = View.VISIBLE
                        }
                    }
                    .addOnFailureListener {
                        binding.layoutEmpty.visibility = View.VISIBLE
                        binding.recyclerNotifications.visibility = View.GONE
                    }
            }
            .addOnFailureListener {
                binding.layoutEmpty.visibility = View.VISIBLE
                binding.recyclerNotifications.visibility = View.GONE
            }
    }

    class NotificationAdapter(
        private val list: List<NotificationDisplayItem>,
        private val onClick: (Assignment) -> Unit
    ) : RecyclerView.Adapter<NotificationAdapter.ViewHolder>() {

        class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvTitle: TextView = view.findViewById(R.id.tvNotifTitle)
            val tvSubject: TextView = view.findViewById(R.id.tvNotifSubject)
            val tvOptionTime: TextView = view.findViewById(R.id.tvNotifOptionTime)
            val tvDueDate: TextView = view.findViewById(R.id.tvNotifDueDate)
            val tvDday: TextView = view.findViewById(R.id.tvNotifDday)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_notification, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val displayItem = list[position]
            val setting = displayItem.setting
            val assign = displayItem.assignment
            val context = holder.itemView.context
            val sdf = SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.KOREAN)

            if (assign != null) {
                holder.tvTitle.text = assign.title
                holder.tvSubject.text = assign.subject
                val subColor = SubjectColorHelper.getColorInt(assign.subject)
                holder.tvSubject.backgroundTintList = ColorStateList.valueOf(subColor)
                holder.tvDueDate.text = "과제 마감: ${sdf.format(Date(assign.dueDate))}"

                val diff = assign.dueDate - System.currentTimeMillis()
                val dDay = diff / (1000 * 60 * 60 * 24)

                if (assign.isSubmitted) {
                    holder.tvDday.text = "완료"
                    holder.tvDday.backgroundTintList = ContextCompat.getColorStateList(context, R.color.success)
                } else if (diff < 0) {
                    holder.tvDday.text = "만료"
                    holder.tvDday.backgroundTintList = ContextCompat.getColorStateList(context, R.color.text_sub)
                } else if (dDay == 0L) {
                    holder.tvDday.text = "D-Day"
                    holder.tvDday.backgroundTintList = ContextCompat.getColorStateList(context, R.color.error)
                } else if (dDay <= 3) {
                    holder.tvDday.text = "D-$dDay"
                    holder.tvDday.backgroundTintList = ContextCompat.getColorStateList(context, R.color.error)
                } else if (dDay <= 7) {
                    holder.tvDday.text = "D-$dDay"
                    holder.tvDday.backgroundTintList = ContextCompat.getColorStateList(context, R.color.accent)
                } else {
                    holder.tvDday.text = "D-$dDay"
                    holder.tvDday.backgroundTintList = ContextCompat.getColorStateList(context, R.color.primary)
                }

                holder.itemView.setOnClickListener { onClick(assign) }
            } else {
                holder.tvTitle.text = "알림 설정된 과제"
                holder.tvSubject.text = ""
                holder.tvDueDate.text = ""
                holder.tvDday.text = "알림"
            }

            val optionText = if (setting.remindOption.isNotEmpty()) setting.remindOption else "설정된"
            holder.tvOptionTime.text = "⏰ $optionText 알림 (${sdf.format(Date(setting.remindTime))})"
        }

        override fun getItemCount() = list.size
    }
}
