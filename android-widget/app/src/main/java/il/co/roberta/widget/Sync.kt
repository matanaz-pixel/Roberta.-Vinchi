package il.co.roberta.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** רענון ההזמנות מהשרת, שמירה ב-DeviceStore ועדכון הווידג'ט. משותף ל-Worker, ללחיצת הרענון ולמסך הראשי. */
object Sync {
    private const val WORK_NAME = "roberta-orders-refresh"

    /** מחזיר null אם הצליח, אחרת הודעת שגיאה בעברית. העותק האחרון נשאר כמו שהוא כשיש שגיאה. */
    suspend fun refresh(context: Context): String? = withContext(Dispatchers.IO) {
        val store = DeviceStore(context)
        val error: String? = try {
            val (r, raw) = OrdersApi.fetchOrders(store.deviceId)
            store.status = r.status
            if (r.code.isNotEmpty()) store.code = r.code
            if (r.name.isNotEmpty()) store.deviceName = r.name
            when {
                r.status != "ok" -> { store.ordersJson = ""; null }        // pending / blocked / unknown: אין מה להציג
                r.error != null -> "שגיאה בחישוב ההזמנות (${r.error})"
                else -> { store.ordersJson = raw; store.updatedAt = System.currentTimeMillis(); null }
            }
        } catch (e: Exception) {
            "אין חיבור לשרת"
        }
        store.lastError = error ?: ""
        OrdersWidget().updateAll(context)
        error
    }

    fun schedule(context: Context) {
        val req = PeriodicWorkRequestBuilder<RefreshWorker>(Config.REFRESH_MINUTES, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}

class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Sync.refresh(applicationContext)
        return Result.success()   // שגיאת רשת לא צריכה retry אגרסיבי: הריצה הבאה מתוזמנת ממילא
    }
}
