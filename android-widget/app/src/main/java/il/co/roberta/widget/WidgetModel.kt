package il.co.roberta.widget

/** הזמנה אחת לתצוגה: שורה בולטת ושורת פרטים. */
data class OrderRow(val title: String, val details: String)

/** מה הווידג'ט מציג עכשיו. נבנה מהמצב השמור, בלי רשת, ולכן אפשר לבדוק אותו בנפרד. */
sealed interface WidgetModel {
    /** המכשיר עוד לא ביקש גישה. */
    data object NeedAccess : WidgetModel
    /** ביקש גישה וממתין לוי בטאב "מכשירי מלאי". */
    data class Pending(val code: String) : WidgetModel
    /** האישור הוסר. */
    data object Blocked : WidgetModel
    /** מאושר. rows ריק = הטאב ריק או לא קיים. error = שגיאת הרענון האחרונה (העותק הישן עדיין מוצג). */
    data class Orders(val rows: List<OrderRow>, val total: Int, val updatedAt: Long, val error: String) : WidgetModel

    companion object {
        fun from(store: DeviceStore): WidgetModel = when (store.status) {
            "ok" -> {
                val (rows, total) = rowsFrom(Csv.parse(store.csv))
                Orders(rows, total, store.updatedAt, store.lastError)
            }
            "pending" -> Pending(store.code)
            "blocked" -> Blocked
            else -> NeedAccess
        }

        /** בוחר עמודות לפי Config. מחזיר את השורות המוצגות (עד MAX_ROWS) ואת הסך הכל. */
        fun rowsFrom(t: Table): Pair<List<OrderRow>, Int> {
            if (t.headers.isEmpty()) return emptyList<OrderRow>() to 0
            val visible = t.headers.indices.filter { t.headers[it] !in Config.HIDDEN_COLUMNS }
            val titleIdx = Config.TITLE_COLUMN?.let { t.headers.indexOf(it) }?.takeIf { it >= 0 } ?: visible.firstOrNull() ?: 0
            val detailIdx = if (Config.DETAIL_COLUMNS.isEmpty()) visible.filter { it != titleIdx }
            else Config.DETAIL_COLUMNS.mapNotNull { name -> t.headers.indexOf(name).takeIf { it >= 0 && it in visible } }
            val rows = t.rows.map { r ->
                fun cell(i: Int) = r.getOrNull(i)?.trim().orEmpty()
                OrderRow(
                    title = cell(titleIdx),
                    details = detailIdx.filter { cell(it).isNotEmpty() }.joinToString(" · ") { "${t.headers[it]}: ${cell(it)}" },
                )
            }
            return rows.take(Config.MAX_ROWS) to rows.size
        }
    }
}
