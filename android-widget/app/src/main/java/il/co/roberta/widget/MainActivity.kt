package il.co.roberta.widget

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * מסך אחד. לפני אישור: בקשת גישה. אחרי אישור: בחירת ספק, כל המוצרים שלו עם שדה מלאי ושדה כמות להזמנה,
 * "חשב" (מציע כמויות ממה שנלמד) ו"שמור הזמנה" (רושם בהיסטוריה, וככה המערכת לומדת).
 * ווידג'ט במסך הבית לא יכול להכיל שדות הקלדה, ולכן ההקלדה כאן והווידג'ט מציג ומפנה לכאן.
 */
class MainActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var store: DeviceStore
    private lateinit var root: LinearLayout
    private val dp by lazy { resources.displayMetrics.density }

    private var suppliers: List<Supplier> = emptyList()
    private var current: Supplier? = null
    private var preselect: String? = null
    private val haveFields = ArrayList<EditText>()
    private val orderFields = ArrayList<EditText>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = DeviceStore(this)
        preselect = supplierFrom(intent)
        render()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        preselect = supplierFrom(intent)
        render()
    }

    override fun onResume() {
        super.onResume()
        if (store.status != "unknown") refresh()
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun supplierFrom(i: Intent?): String? = i?.data?.takeIf { it.scheme == "roberta" }?.lastPathSegment

    // ---------- מסך ----------
    private fun render() {
        val sv = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16 * dp).toInt(); setPadding(p, p * 2, p, p)
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        sv.addView(root, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setContentView(sv)
        root.addView(title("הזמנות ספקים"))
        if (store.status != "ok") { renderAccess(); return }
        suppliers = try { OrdersApi.parse(store.ordersJson).suppliers.orEmpty() } catch (e: Exception) { emptyList() }
        renderOrder()
    }

    private fun renderAccess() {
        val status = text(when (store.status) {
            "pending" -> "הבקשה נשלחה וממתינה לאישור.\nקוד: ${store.code}\nבגיליון, בטאב \"מכשירי מלאי\", לסמן וי בעמודת \"מאושר\"."
            "blocked" -> "הגישה של המכשיר הזה הוסרה. פנה למנהל."
            else -> "המכשיר הזה עוד לא ביקש גישה."
        })
        root.addView(status)
        if (store.status == "unknown") {
            val name = EditText(this).apply { hint = "השם שלך (כמו שיופיע בגיליון)"; inputType = InputType.TYPE_CLASS_TEXT; setSingleLine() }
            root.addView(name)
            val btn = Button(this).apply { text = "בקש גישה" }
            btn.setOnClickListener {
                val n = name.text.toString().trim()
                if (n.isEmpty()) { name.error = "כתוב שם"; return@setOnClickListener }
                btn.isEnabled = false
                scope.launch {
                    val err = withContext(Dispatchers.IO) {
                        try {
                            val r = OrdersApi.requestAccess(store.deviceId, n)
                            store.deviceName = n; store.status = r.status
                            if (r.code.isNotEmpty()) store.code = r.code
                            null
                        } catch (e: Exception) { "אין חיבור לשרת, נסה שוב" }
                    }
                    btn.isEnabled = true
                    if (err != null) status.text = err else { render(); refresh() }
                }
            }
            root.addView(btn)
        } else {
            root.addView(Button(this).apply { text = "רענן"; setOnClickListener { refresh() } })
        }
    }

    private fun renderOrder() {
        if (suppliers.isEmpty()) {
            root.addView(text("אין ספקים בקטלוג. מוסיפים אותם בגיליון, בטאב \"ספקים\" (עמודות: ספק, טלפון, ימים, מוצר, יחידה, הערה)."))
            root.addView(Button(this).apply { text = "רענן"; setOnClickListener { refresh() } })
            return
        }
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, suppliers.map { it.name })
        val start = suppliers.indexOfFirst { it.name == (preselect ?: current?.name) }.coerceAtLeast(0)
        root.addView(spinner)
        val info = text("")
        root.addView(info)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val calc = Button(this).apply { text = "חשב" }
        val save = Button(this).apply { text = "שמור הזמנה" }
        actions.addView(calc, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(save, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(actions)
        val msg = text("")
        root.addView(msg)

        fun fill(s: Supplier) {
            current = s
            info.text = listOf(s.phone, if (s.days.isNotBlank()) "ימים: ${s.days}" else "").filter { it.isNotBlank() }.joinToString(" · ")
            list.removeAllViews(); haveFields.clear(); orderFields.clear()
            val now = System.currentTimeMillis()
            s.products.forEach { p ->
                list.addView(TextView(this).apply {
                    text = p.name + if (p.note.isNotBlank()) " (${p.note})" else ""
                    textSize = 16f; setPadding(0, (10 * dp).toInt(), 0, 0)
                })
                list.addView(TextView(this).apply { text = Suggest.hint(p, now); textSize = 12f; alpha = 0.7f })
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val have = numberField("מלאי נוכחי" + if (p.unit.isNotBlank()) " (${p.unit})" else "")
                val ord = numberField("להזמין")
                row.addView(have, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(ord, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                list.addView(row)
                haveFields.add(have); orderFields.add(ord)
            }
            msg.text = ""
        }
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { preselect = null; fill(suppliers[pos]) }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        spinner.setSelection(start)
        fill(suppliers[start])

        calc.setOnClickListener {
            val s = current ?: return@setOnClickListener
            var filled = 0; var none = 0
            s.products.forEachIndexed { i, p ->
                val sug = Suggest.order(p, haveFields[i].text.toString().toDoubleOrNull())
                if (sug == null) none++ else { orderFields[i].setText(Suggest.fmt(sug)); filled++ }
            }
            msg.text = if (filled == 0) "עוד אין מספיק היסטוריה להצעות. מלא כמויות ידנית ושמור, וככה המערכת תלמד."
            else "הוצעו כמויות ל-$filled מוצרים" + (if (none > 0) ", ל-$none עוד אין מספיק היסטוריה" else "") + ". אפשר לשנות לפני שמירה."
        }
        save.setOnClickListener {
            val s = current ?: return@setOnClickListener
            val lines = s.products.mapIndexed { i, p ->
                OrderLine(p.name, haveFields[i].text.toString().toDoubleOrNull(), orderFields[i].text.toString().toDoubleOrNull())
            }.filter { it.have != null || (it.ordered ?: 0.0) > 0.0 }
            if (lines.isEmpty()) { msg.text = "אין מה לשמור: מלא מלאי או כמות להזמנה."; return@setOnClickListener }
            save.isEnabled = false
            scope.launch {
                val err = withContext(Dispatchers.IO) {
                    try { OrdersApi.saveOrder(store.deviceId, s.name, lines); null } catch (e: Exception) { "לא נשמר: ${e.message ?: "אין חיבור"}" }
                }
                save.isEnabled = true
                if (err != null) { msg.text = err; return@launch }
                val n = lines.count { (it.ordered ?: 0.0) > 0.0 }
                preselect = s.name
                refresh { render(); root.addView(text("נשמר: $n מוצרים הוזמנו. ההזמנה נרשמה בהיסטוריה ובה המערכת לומדת.\nשים לב: האפליקציה לא שולחת את ההזמנה לספק, את זה עדיין עושים בטלפון או בוואטסאפ.")) }
            }
        }
    }

    private fun refresh(after: (() -> Unit)? = null) {
        scope.launch {
            val err = Sync.refresh(this@MainActivity)
            if (after != null) after() else if (err == null) render()
            if (err != null) root.addView(text(err))
        }
    }

    private fun title(t: String) = TextView(this).apply { text = t; textSize = 22f }
    private fun text(t: String) = TextView(this).apply { text = t; textSize = 14f; setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt()) }
    private fun numberField(h: String) = EditText(this).apply {
        hint = h; textSize = 14f; setSingleLine()
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    }
}
