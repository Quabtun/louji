package com.quabtun.louji.util

import com.quabtun.louji.data.db.RecordWithAttachments
import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.Gender
import com.quabtun.louji.model.TriState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatDateTime(millis: Long): String =
    SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(millis))

fun formatFullDateTime(millis: Long): String =
    SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA).format(Date(millis))

fun backupFileName(now: Long = System.currentTimeMillis()): String =
    "用户记录表备份-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date(now)) + ".zip"

fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}

fun floorDisplay(floor: String): String {
    val value = floor.trim()
    if (value.isEmpty()) return ""
    return if (value.all(Char::isDigit)) "${value}F" else value
}

fun placeDisplay(floor: String, room: String): String {
    val parts = listOf(floorDisplay(floor), room.trim()).filter { it.isNotEmpty() }
    return if (parts.isEmpty()) "未填" else parts.joinToString(" · ")
}

fun TriState.climbLabel(): String = when (this) {
    TriState.YES -> "不用爬楼"
    TriState.NO, TriState.UNKNOWN -> "要爬楼"
}

fun TriState.shortYesNo(unknown: String = "未知"): String = when (this) {
    TriState.YES -> "是"
    TriState.NO -> "否"
    TriState.UNKNOWN -> unknown
}

fun DoorStatus.doorLabel(): String = when (this) {
    DoorStatus.INTACT -> "完好"
    DoorStatus.DAMAGED -> "损坏"
    DoorStatus.NO_DOOR -> "没有门"
    DoorStatus.UNKNOWN -> "未知"
}

fun DoorOpenOption.canOpenLabel(): String = when (this) {
    DoorOpenOption.CAN_OPEN -> "能开门"
    DoorOpenOption.CANNOT_OPEN -> "不能开门"
    DoorOpenOption.COME_DOWN -> "门好但下来拿"
    DoorOpenOption.UNKNOWN -> "未知"
}

fun TriState.comeDownLabel(): String = when (this) {
    TriState.YES -> "会下来拿"
    TriState.NO -> "不会下来"
    TriState.UNKNOWN -> "未知"
}

fun Gender.label(): String = when (this) {
    Gender.MALE -> "男"
    Gender.FEMALE -> "女"
    Gender.UNKNOWN -> "未知"
}

fun RecordWithAttachments.shareText(): String {
    val record = record
    val note = record.remark.ifBlank { record.personalityNote }
    val lines = buildList {
        add("用户记录表 · ${record.location}")
        add("性别：${record.gender.label()}" + if (record.phoneTail.isNotBlank()) " · 尾号 ${record.phoneTail}" else "")
        val place = placeDisplay(record.floor, record.roomNo)
        if (place != "未填") add("楼层/房号：$place")
        add("不用爬楼：${record.noStairs.shortYesNo(unknown = "否")}")
        if (record.climbNote.isNotBlank()) add("爬楼说明：${record.climbNote}")
        if (record.doorIntact != DoorStatus.UNKNOWN) {
            val doorLine = buildString {
                append("门状态：${record.doorIntact.doorLabel()}")
                if (record.doorIntact == DoorStatus.INTACT &&
                    record.canOpenFromAbove != DoorOpenOption.UNKNOWN
                ) {
                    append(" · ${record.canOpenFromAbove.canOpenLabel()}")
                }
            }
            add(doorLine)
        }
        add("会下来拿：${record.willComeDown.comeDownLabel()}")
        if (note.isNotBlank()) add("备注：$note")
        if (attachments.isNotEmpty()) add("现场：${attachments.size} 个附件")
    }
    return lines.joinToString("\n")
}

fun recordSearchSubtitle(item: RecordWithAttachments): String {
    val parts = buildList {
        if (item.record.phoneTail.isNotBlank()) add("尾号 ${item.record.phoneTail}")
        if (item.record.gender != Gender.UNKNOWN) add(item.record.gender.label())
    }
    return if (parts.isEmpty()) "未填尾号" else parts.joinToString(" · ")
}

/**
 * Rider-friendly timestamp: 刚刚 / 今天 HH:mm / 昨天 HH:mm / MM-dd HH:mm / yyyy-MM-dd.
 */
fun formatFriendlyTime(timestamp: Long, now: Long = System.currentTimeMillis()): String {
    if (timestamp <= 0) return "—"
    val diff = now - timestamp
    if (diff in 0..60_000) return "刚刚"
    val zone = java.util.TimeZone.getDefault()
    fun startOfDay(value: Long): Long = java.util.Calendar.getInstance(zone).apply {
        timeInMillis = value
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    val today = startOfDay(now)
    val timeFmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
    val dateFmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
    val fullFmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
    return when {
        timestamp >= today -> "今天 ${timeFmt.format(java.util.Date(timestamp))}"
        timestamp >= today - 24L * 60 * 60 * 1000 ->
            "昨天 ${timeFmt.format(java.util.Date(timestamp))}"
        now - timestamp < 365L * 24 * 60 * 60 * 1000 ->
            dateFmt.format(java.util.Date(timestamp))
        else -> fullFmt.format(java.util.Date(timestamp))
    }
}
