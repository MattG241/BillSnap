package com.billsnap.notifications

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.billsnap.data.BillDatabase
import com.billsnap.data.BillRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BillActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val billId = intent.getLongExtra(EXTRA_BILL_ID, -1L)
        if (billId <= 0) return
        val action = intent.action ?: return
        val pendingResult = goAsync()
        val repo = BillRepository(BillDatabase.get(context).billDao())

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val bill = repo.getById(billId) ?: return@launch
                when (action) {
                    ACTION_MARK_PAID -> repo.markPaid(bill)
                    ACTION_SNOOZE -> repo.snooze(bill, 1)
                }
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.cancel(bill.id.toInt())
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_MARK_PAID = "com.billsnap.ACTION_MARK_PAID"
        const val ACTION_SNOOZE = "com.billsnap.ACTION_SNOOZE"
        const val EXTRA_BILL_ID = "billId"
    }
}
