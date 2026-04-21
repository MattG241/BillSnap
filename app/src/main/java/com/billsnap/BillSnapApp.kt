package com.billsnap

import android.app.Application
import com.billsnap.notifications.BillNotificationWorker
import com.billsnap.notifications.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BillSnapApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannel(this)
        CoroutineScope(Dispatchers.IO).launch {
            BillNotificationWorker.schedule(this@BillSnapApp)
        }
    }
}
