package com.quabtun.louji.data

import com.quabtun.louji.data.db.RecordWithAttachments
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.TriState
import com.quabtun.louji.util.canOpenLabel
import com.quabtun.louji.util.doorLabel
import com.quabtun.louji.util.label
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exports the ledger as CSV. UTF-8 + BOM so Windows Excel opens Chinese correctly.
 * Desensitised mode hides the first two digits of the phone tail and the room number.
 */
object CsvExporter {
    private val headers = listOf(
        "创建时间", "位置", "性别", "手机尾号", "楼层", "房号",
        "门状态", "开门情况", "不用爬楼", "会下来拿", "爬楼说明", "备注", "附件数",
    )

    fun build(records: List<RecordWithAttachments>, desensitised: Boolean): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val builder = StringBuilder()
        builder.append('\uFEFF')
        builder.append(headers.joinToString(",") { escape(it) }).append("\r\n")
        records.sortedByDescending { it.record.createdAt }.forEach { item ->
            val r = item.record
            val tail = when {
                r.phoneTail.isBlank() -> ""
                desensitised && r.phoneTail.length >= 2 ->
                    "**" + r.phoneTail.drop(2)
                else -> r.phoneTail
            }
            val row = listOf(
                formatter.format(Date(r.createdAt)),
                r.location,
                r.gender.label(),
                tail,
                r.floor,
                if (desensitised && r.roomNo.isNotBlank()) "***" else r.roomNo,
                r.doorIntact.doorLabel(),
                if (r.doorIntact == DoorStatus.INTACT) r.canOpenFromAbove.canOpenLabel() else "",
                if (r.noStairs == TriState.YES) "是" else if (r.noStairs == TriState.NO) "否" else "",
                if (r.willComeDown == TriState.YES) "会" else if (r.willComeDown == TriState.NO) "不会" else "",
                r.climbNote,
                r.remark.ifBlank { r.personalityNote },
                item.attachments.size.toString(),
            )
            builder.append(row.joinToString(",") { escape(it) }).append("\r\n")
        }
        return builder.toString()
    }

    private fun escape(value: String): String {
        if (value.isEmpty()) return ""
        // Neutralise spreadsheet formula injection before quoting: a leading =, +, -, @, tab or
        // carriage return would otherwise be evaluated by Excel / Sheets on open.
        val safe = if (value.first() in FORMULA_PREFIXES) "'$value" else value
        val needsQuotes = safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        val cleaned = safe.replace("\"", "\"\"")
        return if (needsQuotes) "\"$cleaned\"" else cleaned
    }

    private val FORMULA_PREFIXES = charArrayOf('=', '+', '-', '@', '\t', '\r')
}
