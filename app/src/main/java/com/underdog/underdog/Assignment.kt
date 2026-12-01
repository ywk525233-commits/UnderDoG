package com.underdog.underdog

import java.io.Serializable

// 과제 데이터 모델
data class Assignment(
    var assignmentId: String = "",
    val title: String = "",
    val subject: String = "",
    val dueDate: Long = 0L,
    val description: String = "",
    @field:JvmField val isSubmitted: Boolean = false,
    val writerId: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) : Serializable

// 메모 데이터 모델
data class MemoFile(
    var memoId: String = "",
    val assignmentId: String = "",
    val memoText: String = ""
) : Serializable

// 첨부파일 데이터 모델
data class AttachmentFile(
    var fileId: String = "",
    val assignmentId: String = "",
    val fileUrl: String = "",
    val fileName: String = "",
    val fileSize: Long = 0L,
    val uploadedAt: Long = 0L
) : Serializable

// 알림 설정 데이터 모델
data class NotificationSetting(
    val assignmentId: String = "",
    val remindOption: String = "",
    val remindTime: Long = 0L,
    @field:JvmField val isNotified: Boolean = false
) : Serializable
