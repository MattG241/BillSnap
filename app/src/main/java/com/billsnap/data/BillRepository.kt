package com.billsnap.data

import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId

class BillRepository(private val dao: BillDao) {
    fun observeAll(): Flow<List<Bill>> = dao.observeAll()
    fun observeCategories(): Flow<List<String>> = dao.observeCategories()
    suspend fun getUnpaid(): List<Bill> = dao.getUnpaid()
    suspend fun getById(id: Long): Bill? = dao.getById(id)

    suspend fun upsert(bill: Bill): Long =
        if (bill.id == 0L) dao.insert(bill) else { dao.update(bill); bill.id }

    suspend fun delete(bill: Bill) = dao.delete(bill)

    suspend fun markPaid(bill: Bill) {
        dao.update(bill.copy(isPaid = true))
        if (bill.recurrence != Recurrence.NONE) {
            val currentDue = Instant.ofEpochMilli(bill.dueDate)
                .atZone(ZoneId.systemDefault()).toLocalDate()
            val next = bill.recurrence.advance(currentDue)
            val nextMillis = next.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            dao.insert(
                bill.copy(
                    id = 0L,
                    dueDate = nextMillis,
                    isPaid = false,
                    imagePath = null,
                    createdAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun snooze(bill: Bill, days: Int) {
        val snoozed = bill.dueDate + days * 24L * 60L * 60L * 1000L
        dao.update(bill.copy(dueDate = snoozed))
    }
}
