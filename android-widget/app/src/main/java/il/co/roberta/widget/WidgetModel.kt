package il.co.roberta.widget

/** ספק בווידג'ט: שם, שורת מצב, והאם מזמינים ממנו היום. */
data class SupplierRow(val name: String, val subtitle: String, val today: Boolean, val dueCount: Int)

/** מה הווידג'ט מציג עכשיו. נבנה מהמצב השמור, בלי רשת, ולכן אפשר לבדוק אותו בנפרד. */
sealed interface WidgetModel {
    data object NeedAccess : WidgetModel
    data class Pending(val code: String) : WidgetModel
    data object Blocked : WidgetModel
    /** rows: ספקים שמזמינים מהם היום קודם. error = שגיאת הרענון האחרונה (העותק הישן מוצג). */
    data class Orders(val rows: List<SupplierRow>, val updatedAt: Long, val error: String) : WidgetModel

    companion object {
        fun from(store: DeviceStore, nowMs: Long = System.currentTimeMillis(), dow: Int = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK)): WidgetModel = when (store.status) {
            "ok" -> {
                val r = try { OrdersApi.parse(store.ordersJson) } catch (e: Exception) { null }
                Orders(rowsFrom(r?.suppliers.orEmpty(), nowMs, dow), store.updatedAt, store.lastError)
            }
            "pending" -> Pending(store.code)
            "blocked" -> Blocked
            else -> NeedAccess
        }

        fun rowsFrom(suppliers: List<Supplier>, nowMs: Long, dow: Int): List<SupplierRow> =
            suppliers.map { s ->
                val today = Suggest.runsOn(s.days, dow)
                val due = s.products.count { Suggest.due(it, nowMs) }
                val last = s.products.mapNotNull { it.stats.lastMs }.maxOrNull()
                val sub = buildList {
                    add("${s.products.size} מוצרים")
                    if (due > 0) add("$due לפי מחזור")
                    if (last != null) add("הזמנה אחרונה לפני ${Suggest.fmt(Suggest.daysSince(last, nowMs))} ימים")
                }.joinToString(" · ")
                SupplierRow(s.name, sub, today, due)
            }.sortedWith(compareByDescending<SupplierRow> { it.today })
    }
}
