package il.co.roberta.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

class OrdersWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = OrdersWidget()

    /** הווידג'ט הראשון הונח על המסך: מתזמנים רענון תקופתי ומרעננים מיד. */
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        Sync.schedule(context)
        WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<RefreshWorker>().build())
    }

    /** הווידג'ט האחרון הוסר: אין סיבה להמשיך לרענן. */
    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        Sync.cancel(context)
    }
}
