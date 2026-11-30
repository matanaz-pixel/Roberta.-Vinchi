package il.co.roberta.widget

import android.content.Context
import java.security.SecureRandom

/** מצב האפליקציה, נשמר ב-SharedPreferences: מזהה מכשיר, סטטוס אישור, והעותק האחרון של ההזמנות (JSON) (כדי שהווידג'ט יציג משהו גם בלי קליטה). */
class DeviceStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("roberta", Context.MODE_PRIVATE)

    /** 32 תווי hex אקראיים: בדיוק הפורמט ש-devKey ב-Code.gs מקבל. נוצר פעם אחת, ולא משתתף בגיבוי (allowBackup=false). */
    val deviceId: String
        get() = sp.getString(KEY_ID, null) ?: ByteArray(16).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
            .also { sp.edit().putString(KEY_ID, it).apply() }

    var deviceName: String
        get() = sp.getString(KEY_NAME, "") ?: ""
        set(v) = sp.edit().putString(KEY_NAME, v).apply()

    /** ok / pending / blocked / unknown (עוד לא ביקשו גישה) */
    var status: String
        get() = sp.getString(KEY_STATUS, "unknown") ?: "unknown"
        set(v) = sp.edit().putString(KEY_STATUS, v).apply()

    var code: String
        get() = sp.getString(KEY_CODE, "") ?: ""
        set(v) = sp.edit().putString(KEY_CODE, v).apply()

    /** התשובה האחרונה של השרת כ-JSON (הזמנות לפי ספק), להצגה בלי קליטה. */
    var ordersJson: String
        get() = sp.getString(KEY_ORDERS, "") ?: ""
        set(v) = sp.edit().putString(KEY_ORDERS, v).apply()

    var updatedAt: Long
        get() = sp.getLong(KEY_UPDATED, 0L)
        set(v) = sp.edit().putLong(KEY_UPDATED, v).apply()

    /** שגיאת הרענון האחרונה (קליטה, שרת), או ריק אם הצליח. */
    var lastError: String
        get() = sp.getString(KEY_ERROR, "") ?: ""
        set(v) = sp.edit().putString(KEY_ERROR, v).apply()

    private companion object {
        const val KEY_ID = "device_id"
        const val KEY_NAME = "device_name"
        const val KEY_STATUS = "status"
        const val KEY_CODE = "code"
        const val KEY_ORDERS = "orders_json"
        const val KEY_UPDATED = "updated_at"
        const val KEY_ERROR = "error"
    }
}
