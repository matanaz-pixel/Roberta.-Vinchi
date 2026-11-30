package il.co.roberta.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private val day = 86_400_000L
    private val now = 100 * day
    private val json = """{"status":"ok","suppliers":[
      {"name":"עלה עלה","phone":"09-1","days":"כל יום","products":[
        {"name":"נענע","unit":"צרור","note":"","stats":{"n":4,"target":10,"typical":6,"interval":7,"last":${now - 9 * day},"lastQty":6,"whole":true}},
        {"name":"טרגון","unit":"","note":"","stats":{"n":1,"target":null,"typical":3,"interval":null,"last":${now - day},"lastQty":3,"whole":true}}]},
      {"name":"אריק","phone":"","days":"א,ד","products":[
        {"name":"בצל","unit":"ק\"ג","note":"","stats":{"n":0,"target":null,"typical":null,"interval":null,"last":null,"lastQty":null,"whole":true}}]}]}"""

    private fun suppliers() = OrdersApi.parse(json).suppliers!!
    private fun product(name: String) = suppliers().flatMap { it.products }.first { it.name == name }

    @Test fun parsesCatalogAndStats() {
        val s = suppliers()
        assertEquals(listOf("עלה עלה", "אריק"), s.map { it.name })
        val p = product("נענע")
        assertEquals(4, p.stats.n); assertEquals(10.0, p.stats.target!!, 0.0); assertEquals(7.0, p.stats.intervalDays!!, 0.0)
        assertNull(product("טרגון").stats.target)
        assertNull(product("בצל").stats.lastMs)
    }

    @Test fun nonOkResponsesHaveNoSuppliers() {
        assertNull(OrdersApi.parse("""{"status":"pending","name":"דני","code":"AB12"}""").suppliers)
        assertNull(OrdersApi.parse("""{"status":"unknown"}""").suppliers)
    }

    @Test fun nonJsonServerAnswerIsAnError() {
        for (bad in listOf("busy", "error", "invalid", "unknown", "")) {
            val failed = try { OrdersApi.parse(bad); false } catch (e: java.io.IOException) { true }
            assertTrue(bad, failed)
        }
    }

    @Test fun noSuggestionUntilEnoughHistory() {
        assertNull(Suggest.order(product("טרגון"), 1.0))
        assertNull(Suggest.order(product("בצל"), null))
    }

    @Test fun suggestsTargetMinusHaveRoundedUp() {
        assertEquals(7.0, Suggest.order(product("נענע"), 3.0)!!, 0.0)
        assertEquals(0.0, Suggest.order(product("נענע"), 12.0)!!, 0.0)       // מעל היעד: לא מזמינים
        assertEquals(6.0, Suggest.order(product("נענע"), null)!!, 0.0)        // בלי מלאי: הכמות הרגילה
    }

    @Test fun roundingFollowsHowYouOrder() {
        assertEquals(3.0, Suggest.roundUp(2.2, true), 0.0)
        assertEquals(2.5, Suggest.roundUp(2.2, false), 0.0)
        assertEquals(2.0, Suggest.roundUp(2.0, true), 0.0)
        assertEquals(2.0, Suggest.roundUp(2.0, false), 0.0)
    }

    @Test fun dueOnlyAfterEnoughHistoryAndFullCycle() {
        assertTrue(Suggest.due(product("נענע"), now))        // 9 ימים מול מחזור של 7
        assertFalse(Suggest.due(product("טרגון"), now))
        assertFalse(Suggest.due(product("בצל"), now))
    }

    @Test fun hintsDescribeWhatWasLearned() {
        assertEquals("עוד לא הוזמן", Suggest.hint(product("בצל"), now))
        assertEquals("לומד: 1/3 הזמנות", Suggest.hint(product("טרגון"), now))
        assertEquals("בד\"כ 6 · כל ~7 ימים · לפני 9 ימים", Suggest.hint(product("נענע"), now))
    }

    @Test fun daysOfWeek() {
        assertTrue(Suggest.runsOn("כל יום", 5))
        assertTrue(Suggest.runsOn("א,ד", 1)); assertTrue(Suggest.runsOn("א,ד", 4))
        assertFalse(Suggest.runsOn("א,ד", 2))
        assertTrue(Suggest.runsOn("ה,א", 5))
        assertFalse(Suggest.runsOn("", 1))
    }

    @Test fun widgetListsTodaysSuppliersFirst() {
        val rows = WidgetModel.rowsFrom(suppliers(), now, 4)   // רביעי: גם עלה עלה (כל יום) וגם אריק (א,ד)
        assertEquals(listOf("עלה עלה", "אריק"), rows.map { it.name })
        val tue = WidgetModel.rowsFrom(suppliers().reversed(), now, 3)   // שלישי: רק עלה עלה, והיא קודמת
        assertEquals("עלה עלה", tue[0].name); assertTrue(tue[0].today); assertFalse(tue[1].today)
        assertEquals("2 מוצרים · 1 לפי מחזור · הזמנה אחרונה לפני 1 ימים", rows[0].subtitle)
    }
}
