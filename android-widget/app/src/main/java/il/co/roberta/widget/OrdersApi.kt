package il.co.roberta.widget

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class OrderItem(val name: String, val unit: String, val have: Double, val target: Double, val order: Double)
data class SupplierOrder(val name: String, val items: List<OrderItem>)

/** תשובת השרת. status: ok / pending / blocked / unknown. suppliers קיים רק כש-status=ok. */
data class OrdersResponse(
    val status: String, val name: String, val code: String,
    val suppliers: List<SupplierOrder>?, val uncounted: Int, val asOf: Long, val error: String?,
)

/** קריאות ל-Apps Script (apps-script/Code.gs). חוסם, לכן נקרא רק מ-Worker או מ-coroutine ב-IO. */
object OrdersApi {
    private const val TIMEOUT_MS = 20_000

    /** doGet?a=orders&d=<מזהה>: הזמנות ספקים מחושבות בשרת מהמלאי */
    fun fetchOrders(deviceId: String): Pair<OrdersResponse, String> {
        val url = URL("${BuildConfig.EXEC_URL}?a=orders&d=" + URLEncoder.encode(deviceId, "UTF-8"))
        val text = open(url).run { requestMethod = "GET"; readBody(this) }
        return parse(text) to text
    }

    /** doPost {a:'request', dev, name}: בקשת גישה למכשיר חדש. השרת מחזיר pending, או את הסטטוס הקיים של המכשיר. */
    fun requestAccess(deviceId: String, name: String): OrdersResponse {
        val body = JSONObject().put("a", "request").put("dev", deviceId).put("name", name).toString()
        val conn = open(URL(BuildConfig.EXEC_URL)).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "text/plain;charset=utf-8")   // כמו האתר: בלי preflight
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        return parse(readBody(conn))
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

    /** השרת מחזיר JSON, ובמקרים נדירים (busy / error / invalid) מילה בודדת. כל מה שלא JSON תקין נחשב שגיאה. */
    internal fun parse(text: String): OrdersResponse {
        val o = try { JSONObject(text) } catch (e: Exception) { throw java.io.IOException("תשובה לא צפויה מהשרת: ${text.take(40)}") }
        return OrdersResponse(
            status = o.optString("status", "unknown"),
            name = o.optString("name", ""),
            code = o.optString("code", ""),
            suppliers = o.optJSONArray("suppliers")?.let { arr ->
                (0 until arr.length()).map { i ->
                    val sj = arr.getJSONObject(i)
                    val items = sj.optJSONArray("items")
                    SupplierOrder(sj.optString("name"), (0 until (items?.length() ?: 0)).map { j ->
                        val ij = items!!.getJSONObject(j)
                        OrderItem(ij.optString("name"), ij.optString("unit"), ij.optDouble("have"), ij.optDouble("target"), ij.optDouble("order"))
                    })
                }
            },
            uncounted = o.optJSONArray("uncounted")?.length() ?: 0,
            asOf = o.optLong("asOf", 0L),
            error = if (o.has("error")) o.optString("error") else null,
        )
    }
}
