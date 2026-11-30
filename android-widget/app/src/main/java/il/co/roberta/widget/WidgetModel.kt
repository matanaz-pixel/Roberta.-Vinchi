package il.co.roberta.widget

/** שורה בווידג'ט: כותרת ספק, או פריט להזמנה. */
sealed interface Line {
    data class Supplier(val name: String) : Line
    data class Item(val text: String) : Line
}

/** מה הווידג'ט מציג עכשיו. נבנה מהמצב השמור, בלי רשת, ולכן אפשר לבדוק אותו בנפרד. */
sealed interface WidgetModel {
    /** המכשיר עוד לא ביקש גישה. */
    data object NeedAccess : WidgetModel
    /** ביקש גישה וממתין לוי בטאב "מכשירי מלאי". */
    data class Pending(val code: String) : WidgetModel
    /** האישור הוסר. */
    data object Blocked : WidgetModel
    /** מאושר. lines ריק = אין מה להזמין. uncounted = מוצרים עם ספק ויעד שעוד לא נספרו. error = שגיאת הרענון האחרונה (העותק הישן מוצג). */
    data class Orders(val lines: List<Line>, val itemCount: Int, val uncounted: Int, val asOf: Long, val updatedAt: Long, val error: String) : WidgetModel

    companion object {
        fun from(store: DeviceStore): WidgetModel = when (store.status) {
            "ok" -> {
                val r = try { OrdersApi.parse(store.ordersJson) } catch (e: Exception) { null }
                if (r?.suppliers == null) Orders(emptyList(), 0, 0, 0L, store.updatedAt, store.lastError)
                else Orders(linesFrom(r.suppliers), r.suppliers.sumOf { it.items.size }, r.uncounted, r.asOf, store.updatedAt, store.lastError)
            }
            "pending" -> Pending(store.code)
            "blocked" -> Blocked
            else -> NeedAccess
        }

        fun linesFrom(suppliers: List<SupplierOrder>): List<Line> =
            suppliers.flatMap { s -> listOf<Line>(Line.Supplier(s.name)) + s.items.map { Line.Item("${it.name}: ${fmt(it.order)} ${it.unit}".trim()) } }
                .take(Config.MAX_LINES)

        fun fmt(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)
    }
}
