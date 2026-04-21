package com.billsnap.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.billsnap.data.BillDatabase
import com.billsnap.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

class BillNotificationWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = runCatching {
        val dao = BillDatabase.get(applicationContext).billDao()
        val bills = dao.getUnpaid()
        val today = LocalDate.now()

        bills.forEach { bill ->
            val due = java.time.Instant.ofEpochMilli(bill.dueDate)
                .atZone(ZoneId.systemDefault()).toLocalDate()
            val days = ChronoUnit.DAYS.between(today, due)
            val thresholds = bill.reminderDays.map { it.toLong() }
            if (days < 0L || days in thresholds) {
                NotificationHelper.notifyBill(applicationContext, bill, days)
            }
        }
        Result.success()
    }.getOrElse { Result.retry() }

    companion object {
        private const val UNIQUE_NAME = "billsnap-daily-check"

        suspend fun schedule(context: Context, replace: Boolean = false) {
            val settings = SettingsRepository(context).settings.first()
            val req = PeriodicWorkRequestBuilder<BillNotificationWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(delayToNext(settings.reminderHour, settings.reminderMinute), TimeUnit.MILLISECONDS)
                .build()
            val policy = if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(UNIQUE_NAME, policy, req)
        }

        private fun delayToNext(hour: Int, minute: Int): Long {
            val now = LocalDateTime.now()
            var target = LocalDateTime.of(now.toLocalDate(), LocalTime.of(hour, minute))
            if (!target.isAfter(now)) target = target.plusDays(1)
            val zone = ZoneId.systemDefault()
            return target.atZone(zone).toInstant().toEpochMilli() -
                now.atZone(zone).toInstant().toEpochMilli()
        }
    }
}
