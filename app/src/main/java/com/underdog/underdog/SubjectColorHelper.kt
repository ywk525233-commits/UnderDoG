package com.underdog.underdog

import android.graphics.Color

object SubjectColorHelper {
    private val subjectHexColors = listOf(
        "#3F51B5", // Indigo
        "#00897B", // Teal
        "#8E24AA", // Purple
        "#FB8C00", // Orange
        "#43A047", // Green
        "#D81B60", // Pink
        "#00ACC1", // Cyan
        "#5E35B1", // Deep Purple
        "#F4511E", // Deep Orange
        "#546E7A"  // Blue Grey
    )

    fun getColorHex(subjectName: String): String {
        if (subjectName.isEmpty()) return subjectHexColors[0]
        val hash = Math.abs(subjectName.hashCode())
        val index = hash % subjectHexColors.size
        return subjectHexColors[index]
    }

    fun getColorInt(subjectName: String): Int {
        return Color.parseColor(getColorHex(subjectName))
    }
}
