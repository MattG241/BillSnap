package com.billsnap.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "bills")
data class Bill(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val amountCents: Long,
    val dueDate: Long,
    val imagePath: String? = null,
    val notes: String? = null,
    val category: String? = null,
    val recurrence: Recurrence = Recurrence.NONE,
    val reminderDaysCsv: String = "7,3,1,0",
    val isPaid: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    val amountDollars: Double get() = amountCents / 100.0
    val reminderDays: List<Int>
        get() = reminderDaysCsv.split(",").mapNotNull { it.trim().toIntOrNull() }
}
