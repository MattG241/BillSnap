package com.billsnap.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.billsnap.MainActivity
import com.billsnap.R
import com.billsnap.data.Bill
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object NotificationHelper {
    const val CHANNEL_ID = "bill_reminders"
    private const val CHANNEL_NAME = "Bill reminders"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Reminders for upcoming bills" }
            manager.createNotificationChannel(channel)
        }
    }

    fun notifyBill(context: Context, bill: Bill, daysUntilDue: Long) {
        ensureChannel(context)
        val money = NumberFormat.getCurrencyInstance(Locale.getDefault()).format(bill.amountDollars)
        val dueStr = DateTimeFormatter.ofPattern("MMM d")
            .format(Instant.ofEpochMilli(bill.dueDate).atZone(ZoneId.systemDefault()).toLocalDate())

        val title = when {
            daysUntilDue < 0 -> "Overdue: ${bill.title}"
            daysUntilDue == 0L -> "Due today: ${bill.title}"
            daysUntilDue == 1L -> "Due tomorrow: ${bill.title}"
            else -> "Due in $daysUntilDue days: ${bill.title}"
        }
        val body = "$money — due $dueStr"

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("billId", bill.id)
        }
        val openPi = PendingIntent.getActivity(
            context, bill.id.toInt(), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val paidPi = PendingIntent.getBroadcast(
            context, (bill.id * 10 + 1).toInt(),
            Intent(context, BillActionReceiver::class.java).apply {
                action = BillActionReceiver.ACTION_MARK_PAID
                putExtra(BillActionReceiver.EXTRA_BILL_ID, bill.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val snoozePi = PendingIntent.getBroadcast(
            context, (bill.id * 10 + 2).toInt(),
            Intent(context, BillActionReceiver::class.java).apply {
                action = BillActionReceiver.ACTION_SNOOZE
                putExtra(BillActionReceiver.EXTRA_BILL_ID, bill.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .addAction(R.drawable.ic_launcher_foreground, "Mark paid", paidPi)
            .addAction(R.drawable.ic_launcher_foreground, "Snooze 1 day", snoozePi)

        val nm = ContextCompat.getSystemService(context, NotificationManager::class.java) ?: return
        nm.notify(bill.id.toInt(), builder.build())
    }
}
