package il.co.roberta.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import java.text.DateFormat
import java.util.Date

class OrdersWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val model = WidgetModel.from(DeviceStore(context))
        provideContent { GlanceTheme { Content(model) } }
    }
}

/** לחיצה על כפתור הרענון בווידג'ט. */
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: androidx.glance.action.ActionParameters) {
        Sync.refresh(context)
    }
}

@Composable
private fun Content(model: WidgetModel) {
    Column(
        modifier = GlanceModifier.fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(20.dp)
            .padding(12.dp),
    ) {
        Header(model)
        Spacer(GlanceModifier.height(6.dp))
        when (model) {
            WidgetModel.NeedAccess -> Message("כדי לראות הזמנות צריך לבקש גישה. לחץ כאן ופתח את האפליקציה.", openApp = true)
            is WidgetModel.Pending -> Message("הבקשה נשלחה (קוד ${model.code}). ממתין לאישור בגיליון, בטאב \"מכשירי מלאי\".", openApp = true)
            WidgetModel.Blocked -> Message("הגישה של המכשיר הזה הוסרה. פנה למנהל.", openApp = true)
            is WidgetModel.Orders -> OrdersList(model)
        }
    }
}

@Composable
private fun Header(model: WidgetModel) {
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "הזמנות ספקים" + ((model as? WidgetModel.Orders)?.takeIf { it.itemCount > 0 }?.let { " (${it.itemCount})" } ?: ""),
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontWeight = FontWeight.Bold, fontSize = 16.sp),
            modifier = GlanceModifier.defaultWeight().clickable(actionStartActivity<MainActivity>()),
        )
        Text(
            text = "↻",
            style = TextStyle(color = GlanceTheme.colors.primary, fontWeight = FontWeight.Bold, fontSize = 20.sp),
            modifier = GlanceModifier.padding(horizontal = 8.dp).clickable(actionRunCallback<RefreshAction>()),
        )
    }
}

@Composable
private fun Message(text: String, openApp: Boolean) {
    Text(
        text = text,
        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp),
        modifier = if (openApp) GlanceModifier.fillMaxWidth().clickable(actionStartActivity<MainActivity>()) else GlanceModifier.fillMaxWidth(),
    )
}

@Composable
private fun ColumnScope.OrdersList(m: WidgetModel.Orders) {
    if (m.error.isNotEmpty()) {
        Text(m.error + (if (m.updatedAt > 0) " · מוצג עדכון מ-${time(m.updatedAt)}" else ""),
            style = TextStyle(color = GlanceTheme.colors.error, fontSize = 11.sp))
        Spacer(GlanceModifier.height(4.dp))
    }
    if (m.lines.isEmpty()) {
        Message(if (m.asOf == 0L) "עוד אין ספירה להיום או לאתמול, או שלא הוגדרו ספק ויעד הזמנה למוצרים." else "אין מה להזמין: הכל ברמת היעד.", openApp = false)
    } else {
        LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
            items(m.lines) { l ->
                when (l) {
                    is Line.Supplier -> Text(l.name, maxLines = 1,
                        style = TextStyle(color = GlanceTheme.colors.primary, fontWeight = FontWeight.Bold, fontSize = 14.sp),
                        modifier = GlanceModifier.padding(top = 6.dp))
                    is Line.Item -> Text(l.text, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp))
                }
            }
        }
    }
    val foot = buildList {
        if (m.asOf > 0) add("לפי ספירה מ-${time(m.asOf)}")
        if (m.uncounted > 0) add("${m.uncounted} מוצרים לא נספרו")
    }.joinToString(" · ")
    if (foot.isNotEmpty()) Text(foot, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 10.sp))
}

private fun time(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))
