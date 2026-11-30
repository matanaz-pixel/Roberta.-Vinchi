package il.co.roberta.widget

import kotlin.math.ceil
import kotlin.math.max

/** ההצעות והלמידה. כל החישוב פשוט ושקוף: אין "קופסה שחורה". */
object Suggest {
    /** כמה הזמנות של מוצר צריך לפני שמציעים כמות (אותו ערך כמו ORDER_MIN בשרת). */
    const val MIN_ORDERS = 3
    private const val DAY_MS = 86_400_000.0

    /**
     * כמה להזמין. אחרי מספיק הזמנות: "הרמה שאתה רגיל להגיע אליה" פחות מה שיש עכשיו, מעוגל כלפי מעלה
     * (למספר שלם אם תמיד הזמנת מספרים שלמים, אחרת לחצי). בלי מספיק מידע על הרמה, או בלי מלאי שהוזן: הכמות הרגילה.
     * null = עוד אין מספיק היסטוריה.
     */
    fun order(p: Product, have: Double?): Double? {
        val s = p.stats
        if (s.n < MIN_ORDERS) return null
        val t = s.target
        return if (t != null && have != null) roundUp(max(0.0, t - have), s.whole) else s.typical
    }

    fun roundUp(v: Double, whole: Boolean): Double = if (whole) ceil(v - 1e-9) else ceil(v * 2 - 1e-9) / 2

    /** שורת הסבר קטנה מתחת למוצר: מה נלמד עד עכשיו. */
    fun hint(p: Product, nowMs: Long): String {
        val s = p.stats
        if (s.n == 0) return "עוד לא הוזמן"
        if (s.n < MIN_ORDERS) return "לומד: ${s.n}/$MIN_ORDERS הזמנות"
        val parts = ArrayList<String>()
        s.typical?.let { parts.add("בד\"כ ${fmt(it)}") }
        s.intervalDays?.let { parts.add("כל ~${fmt(Math.round(it).toDouble())} ימים") }
        s.lastMs?.let { parts.add("לפני ${fmt(daysSince(it, nowMs))} ימים") }
        return parts.joinToString(" · ")
    }

    fun daysSince(ms: Long, nowMs: Long): Double = Math.floor(max(0L, nowMs - ms) / DAY_MS)

    /** האם הגיע הזמן להזמין: עבר לפחות מחזור אחד מההזמנה האחרונה. רק אחרי מספיק היסטוריה. */
    fun due(p: Product, nowMs: Long): Boolean {
        val s = p.stats
        val last = s.lastMs ?: return false
        val every = s.intervalDays ?: return false
        return s.n >= MIN_ORDERS && (nowMs - last) / DAY_MS >= every - 0.5
    }

    fun fmt(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)

    /** "כל יום" או אותיות ימים (א=ראשון ... ש=שבת). dow לפי java.util.Calendar: ראשון=1. ריק = לא ידוע, לא מסנן. */
    fun runsOn(days: String, dow: Int): Boolean {
        if (days.isBlank()) return false
        if (days.contains("כל יום")) return true
        val letters = "אבגדהוש"
        return days.any { letters.indexOf(it) + 1 == dow }
    }
}
