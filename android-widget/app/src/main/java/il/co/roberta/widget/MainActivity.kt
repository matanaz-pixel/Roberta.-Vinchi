package il.co.roberta.widget

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** מסך אחד: בקשת גישה (פעם אחת לכל מכשיר), מצב האישור, רענון ידני והסבר איך מניחים את הווידג'ט. */
class MainActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var store: DeviceStore
    private lateinit var statusView: TextView
    private lateinit var nameInput: EditText
    private lateinit var requestBtn: Button
    private lateinit var refreshBtn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = DeviceStore(this)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
            layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        }
        root.addView(TextView(this).apply { text = "הזמנות ספקים: ווידג'ט"; textSize = 22f })
        statusView = TextView(this).apply { textSize = 16f; setPadding(0, pad / 2, 0, pad / 2) }
        root.addView(statusView)
        nameInput = EditText(this).apply { hint = "השם שלך (כמו שיופיע בגיליון)"; inputType = InputType.TYPE_CLASS_TEXT; setSingleLine() }
        root.addView(nameInput)
        requestBtn = Button(this).apply { text = "בקש גישה"; setOnClickListener { requestAccess() } }
        root.addView(requestBtn)
        refreshBtn = Button(this).apply { text = "רענן עכשיו"; setOnClickListener { refresh() } }
        root.addView(refreshBtn)
        root.addView(TextView(this).apply {
            text = "להנחת הווידג'ט: לחיצה ארוכה על מסך הבית, ווידג'טים, רוברטה: הזמנות."
            gravity = Gravity.START; setPadding(0, pad, 0, 0)
        })
        setContentView(root)
        render()
    }

    override fun onResume() {
        super.onResume()
        if (store.status != "unknown") refresh()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun render() {
        val s = store.status
        statusView.text = when (s) {
            "ok" -> "מאושר" + if (store.lastError.isNotEmpty()) "\n${store.lastError}" else ""
            "pending" -> "הבקשה נשלחה וממתינה לאישור.\nקוד: ${store.code}\nבגיליון, בטאב \"מכשירי מלאי\", לסמן וי בעמודת \"מאושר\"."
            "blocked" -> "הגישה של המכשיר הזה הוסרה. פנה למנהל."
            else -> "המכשיר הזה עוד לא ביקש גישה."
        }
        val canRequest = s == "unknown"
        nameInput.visibility = if (canRequest) View.VISIBLE else View.GONE
        requestBtn.visibility = if (canRequest) View.VISIBLE else View.GONE
        refreshBtn.visibility = if (canRequest) View.GONE else View.VISIBLE
    }

    private fun requestAccess() {
        val name = nameInput.text.toString().trim()
        if (name.isEmpty()) { nameInput.error = "כתוב שם"; return }
        requestBtn.isEnabled = false
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                try {
                    val r = OrdersApi.requestAccess(store.deviceId, name)
                    store.deviceName = name
                    store.status = r.status
                    if (r.code.isNotEmpty()) store.code = r.code
                    null
                } catch (e: Exception) { "אין חיבור לשרת, נסה שוב" }
            }
            requestBtn.isEnabled = true
            if (err != null) statusView.text = err else { render(); refresh() }
        }
    }

    private fun refresh() {
        scope.launch {
            val err = Sync.refresh(this@MainActivity)
            render()
            if (err != null) statusView.text = statusView.text.toString() + "\n" + err
        }
    }
}
