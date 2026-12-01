package com.underdog.underdog

import android.content.Context
import android.view.LayoutInflater
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

object CustomToast {

    fun show(context: Context, message: String, isSuccess: Boolean = true) {
        try {
            val inflater = LayoutInflater.from(context)
            val layout = inflater.inflate(R.layout.layout_custom_toast, null)

            val tvMessage = layout.findViewById<TextView>(R.id.tvToastMessage)
            val ivIcon = layout.findViewById<ImageView>(R.id.ivToastIcon)

            tvMessage.text = message

            if (isSuccess) {
                ivIcon.setImageResource(android.R.drawable.ic_dialog_info)
                ivIcon.setColorFilter(ContextCompat.getColor(context, R.color.success))
            } else {
                ivIcon.setImageResource(android.R.drawable.ic_dialog_alert)
                ivIcon.setColorFilter(ContextCompat.getColor(context, R.color.error))
            }

            val toast = Toast(context)
            toast.duration = Toast.LENGTH_SHORT
            @Suppress("DEPRECATION")
            toast.view = layout
            toast.show()
        } catch (e: Exception) {
            // 안드로이드 11 이상 호환성 및 안전 처리 폴백
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
}
