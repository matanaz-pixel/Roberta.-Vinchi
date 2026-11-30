package il.co.roberta.widget

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** מה שהשרת למד על מוצר מההזמנות שנשמרו. n = כמה פעמים הוזמן. null = עוד לא ידוע. */
data class Stats(
    val n: Int, val target: Double?, val typical: Double?, val intervalDays: Double?,
    val lastMs: Long?, val lastQty: Double?, val whole: Boolean,
)
data class Product(val name: String, val unit: String, val note: String, val stats: Stats)
data class Supplier(val name: String, val phone: String, val days: String, val products: List<Product>)

/** תשובת השרת. status: ok / pending / blocked / unknown. suppliers קיים רק כש-status=ok. */
data class OrdersResponse(val status: String, val name: String, val code: String, val suppliers: List<Supplier>?, val error: String?)

/** שורה לשמירה: מה היה במלאי (null = לא נספר) וכמה הוזמן. */
data class OrderLine(val name: String, val have: Double?, val ordered: Double?)

/** קריאות ל-Apps Script (apps-script/Code.gs). חוסם, לכן נקרא רק מ-Worker או מ-coroutine ב-IO. */
object OrdersApi {
    private const val TIMEOUT_MS = 20_000

    /** doGet?a=orders&d=<מזהה>: הקטלוג עם מה שנלמד. מחזיר גם את הטקסט הגולמי לשמירה במכשיר. */
    fun fetchOrders(deviceId: String): Pair<OrdersResponse, String> {
        val url = URL("${BuildConfig.EXEC_URL}?a=orders&d=" + URLEncoder.encode(deviceId, "UTF-8"))
        val text = open(url).run { requestMethod = "GET"; readBody(this) }
        return parse(text) to text
    }

    /** doPost {a:'request', dev, name}: בקשת גישה למכשיר חדש. */
    fun requestAccess(deviceId: String, name: String): OrdersResponse =
        parse(post(JSONObject().put("a", "request").put("dev", deviceId).put("name", name)))

    /** doPost {a:'order', ...}: שומר הזמנה בהיסטוריה. מחזיר כמה שורות נשמרו. זה לא שולח כלום לספק. */
    fun saveOrder(deviceId: String, supplier: String, lines: List<OrderLine>): Int {
        val items = JSONArray()
        lines.forEach { l ->
            items.put(JSONObject().put("name", l.name).put("have", l.have ?: JSONObject.NULL).put("ordered", l.ordered ?: 0))
        }
        val r = parse(post(JSONObject().put("a", "order").put("dev", deviceId).put("supplier", supplier).put("items", items)))
        if (r.status != "ok") throw java.io.IOException("השרת סירב (${r.status})")
        return JSONObject(lastPostText).optInt("saved", 0)
    }

    @Volatile private var lastPostText = ""

    private fun post(body: JSONObject): String {
        val conn = open(URL(BuildConfig.EXEC_URL)).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "text/plain;charset=utf-8")   // כמו האתר: בלי preflight
        }
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        return readBody(conn).also { lastPostText = it }
    }

    private fun open(url: URL): HttpURLConnection = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
        instanceFollowRedirects = true   // Apps Script עונה בהפניה ל-script.googleusercontent.com
    }

    private fun readBody(conn: HttpURLConnection): String {
        try {
            if (conn.responseCode !in 200..299) throw java.io.IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun JSONObject.dbl(k: String): Double? = if (has(k) && !isNull(k)) optDouble(k).takeIf { !it.isNaN() } else null

    /** השרת מחזיר JSON, ובמקרים נדירים (busy / error / invalid / unknown) מילה בודדת. כל מה שלא JSON תקין נחשב שגיאה. */
    internal fun parse(text: String): OrdersResponse {
        val o = try { JSONObject(text) } catch (e: Exception) { throw java.io.IOException("השרת ענה: ${text.take(40)}") }
        return OrdersResponse(
            status = o.optString("status", "unknown"),
            name = o.optString("name", ""),
            code = o.optString("code", ""),
            suppliers = o.optJSONArray("suppliers")?.let { arr ->
                (0 until arr.length()).map { i ->
                    val s = arr.getJSONObject(i)
                    val ps = s.optJSONArray("products") ?: JSONArray()
                    Supplier(s.optString("name"), s.optString("phone"), s.optString("days"), (0 until ps.length()).map { j ->
                        val p = ps.getJSONObject(j)
                        val st = p.optJSONObject("stats") ?: JSONObject()
                        Product(p.optString("name"), p.optString("unit"), p.optString("note"),
                            Stats(st.optInt("n", 0), st.dbl("target"), st.dbl("typical"), st.dbl("interval"),
                                st.dbl("last")?.toLong(), st.dbl("lastQty"), st.optBoolean("whole", true)))
                    })
                }
            },
            error = if (o.has("error")) o.optString("error") else null,
        )
    }
}
