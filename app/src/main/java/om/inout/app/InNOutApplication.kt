package om.inout.app

import android.app.Application
import om.inout.app.data.InNOutRepository
import om.inout.app.shake.ShakeService
import om.inout.app.workers.DailyReminderScheduler
import om.inout.app.workers.RecurringWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class InNOutApplication : Application() {
    /** Application-wide scope so saves from QuickAddActivity complete after the activity finishes. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        RecurringWorker.ensureScheduled(this)
        DailyReminderScheduler.resyncFromSettings(this)
        ShakeService.ensureRunningIfEnabled(this)
        appScope.launch {
            InNOutRepository.get(this@InNOutApplication).processDueRecurring()
        }
    }
}
