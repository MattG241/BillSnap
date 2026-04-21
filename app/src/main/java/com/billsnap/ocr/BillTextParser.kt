package com.billsnap.ocr

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

data class ParsedBill(
    val amountCents: Long? = null,
    val dueDate: Long? = null,
    val suggestedTitle: String? = null
)

object BillTextParser {

    private val amountKeywords = listOf(
        "total amount due", "amount due", "balance due", "total due",
        "pay this amount", "total amount", "amount owed", "please pay",
        "new charges", "total"
    )

    private val dueKeywords = listOf(
        "due date", "payment due", "due on", "due by", "pay by", "due"
    )

    private val amountRegex = Regex("""\$?\s*([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\.([0-9]{2}))""")
    private val amountNoDecimalRegex = Regex("""\$\s*([0-9]{1,3}(?:,[0-9]{3})*|[0-9]+)""")

    private val dateFormats = listOf(
        "M/d/yyyy", "MM/dd/yyyy", "M/d/yy", "MM/dd/yy",
        "d/M/yyyy", "dd/MM/yyyy", "d/M/yy", "dd/MM/yy",
        "yyyy-MM-dd", "yyyy/MM/dd",
        "MMM d, yyyy", "MMMM d, yyyy", "MMM d yyyy", "MMMM d yyyy",
        "d MMM yyyy", "d MMMM yyyy", "dd MMM yyyy", "dd MMMM yyyy",
        "MMM d", "MMMM d"
    ).map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

    private val dateTokenRegex = Regex(
        """(?i)(?:\b\d{1,2}[/-]\d{1,2}[/-]\d{2,4}\b)""" +
        """|(?:\b\d{4}[/-]\d{1,2}[/-]\d{1,2}\b)""" +
        """|(?:\b(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\.?\s+\d{1,2}(?:,?\s+\d{2,4})?\b)""" +
        """|(?:\b\d{1,2}\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\.?(?:\s+\d{2,4})?\b)"""
    )

    fun parse(rawText: String): ParsedBill {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        val lower = lines.map { it.lowercase(Locale.ROOT) }

        val amount = extractAmount(lines, lower)
        val due = extractDueDate(lines, lower)
        val title = extractTitle(lines)
        return ParsedBill(amountCents = amount, dueDate = due, suggestedTitle = title)
    }

    private fun extractAmount(lines: List<String>, lower: List<String>): Long? {
        fun pickAmount(line: String): Long? {
            val m = amountRegex.find(line)
            if (m != null) {
                val whole = m.groupValues[1].replace(",", "")
                val frac = m.groupValues[2]
                val cents = whole.toLongOrNull()?.times(100)?.plus(frac.toLong()) ?: return null
                return cents
            }
            val m2 = amountNoDecimalRegex.find(line)
            if (m2 != null) {
                val whole = m2.groupValues[1].replace(",", "")
                return whole.toLongOrNull()?.times(100)
            }
            return null
        }

        for ((i, l) in lower.withIndex()) {
            for (kw in amountKeywords) {
                if (l.contains(kw)) {
                    pickAmount(lines[i])?.let { return it }
                    if (i + 1 < lines.size) pickAmount(lines[i + 1])?.let { return it }
                }
            }
        }
        return lines.mapNotNull { pickAmount(it) }.maxOrNull()
    }

    private fun extractDueDate(lines: List<String>, lower: List<String>): Long? {
        fun parseDateToken(token: String): LocalDate? {
            val candidate = token.trim().trimEnd('.', ',')
            for (fmt in dateFormats) {
                try {
                    val parsed = fmt.parse(candidate)
                    val year = if (parsed.isSupported(java.time.temporal.ChronoField.YEAR)) {
                        parsed.get(java.time.temporal.ChronoField.YEAR)
                    } else LocalDate.now().year
                    val month = parsed.get(java.time.temporal.ChronoField.MONTH_OF_YEAR)
                    val day = parsed.get(java.time.temporal.ChronoField.DAY_OF_MONTH)
                    val ld = LocalDate.of(normalizeYear(year), month, day)
                    return ld
                } catch (_: DateTimeParseException) {
                } catch (_: Exception) {
                }
            }
            return null
        }

        fun datesInLine(line: String): List<LocalDate> =
            dateTokenRegex.findAll(line).mapNotNull { parseDateToken(it.value) }.toList()

        for ((i, l) in lower.withIndex()) {
            for (kw in dueKeywords) {
                if (l.contains(kw)) {
                    val found = datesInLine(lines[i]) +
                        (if (i + 1 < lines.size) datesInLine(lines[i + 1]) else emptyList())
                    found.firstOrNull()?.let { return toEpochMillis(it) }
                }
            }
        }

        val today = LocalDate.now()
        val all = lines.flatMap { datesInLine(it) }
            .filter { !it.isBefore(today.minusDays(3)) }
            .sortedBy { it }
        return all.firstOrNull()?.let { toEpochMillis(it) }
    }

    private fun extractTitle(lines: List<String>): String? {
        return lines.firstOrNull { it.length in 3..40 && it.any { c -> c.isLetter() } }
    }

    private fun normalizeYear(y: Int): Int =
        if (y in 0..99) 2000 + y else y

    private fun toEpochMillis(d: LocalDate): Long =
        d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}
