package com.billsnap.export

import android.content.Context
import com.billsnap.data.Bill
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object CsvExporter {
    private val isoDate = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    fun toCsv(bills: List<Bill>): String {
        val sb = StringBuilder()
        sb.appendLine("id,title,amount,due_date,category,recurrence,is_paid,reminder_days,notes")
        bills.forEach { b ->
            val due = isoDate.format(
                Instant.ofEpochMilli(b.dueDate).atZone(ZoneId.systemDefault()).toLocalDate()
            )
            sb.append(b.id).append(',')
            sb.append(escape(b.title)).append(',')
            sb.append(String.format("%.2f", b.amountDollars)).append(',')
            sb.append(due).append(',')
            sb.append(escape(b.category.orEmpty())).append(',')
            sb.append(b.recurrence.name).append(',')
            sb.append(if (b.isPaid) "yes" else "no").append(',')
            sb.append(escape(b.reminderDaysCsv)).append(',')
            sb.append(escape(b.notes.orEmpty()))
            sb.appendLine()
        }
        return sb.toString()
    }

    private fun escape(s: String): String {
        if (s.any { it == ',' || it == '"' || it == '\n' }) {
            return "\"" + s.replace("\"", "\"\"") + "\""
        }
        return s
    }
}
