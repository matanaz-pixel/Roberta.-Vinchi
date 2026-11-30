package il.co.roberta.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test fun csvQuotesCommasNewlinesAndEscapedQuotes() {
        val t = Csv.parse("לקוח,הערה\r\n\"כהן, דני\",\"שורה1\nשורה2\"\n\"אמר \"\"שלום\"\"\",x\n")
        assertEquals(listOf("לקוח", "הערה"), t.headers)
        assertEquals(listOf("כהן, דני", "שורה1\nשורה2"), t.rows[0])
        assertEquals("אמר \"שלום\"", t.rows[1][0])
    }

    @Test fun csvSkipsBlankRowsAndHandlesEmpty() {
        assertEquals(Table.EMPTY, Csv.parse(""))
        val t = Csv.parse("a,b\n,\n1,2")
        assertEquals(1, t.rows.size)
        assertEquals(listOf("1", "2"), t.rows[0])
    }

    @Test fun rowsUseFirstColumnAsTitleAndSkipEmptyDetails() {
        val (rows, total) = WidgetModel.rowsFrom(Csv.parse("לקוח,מנות,שעה\nכהן,4,19:30\nלוי,,20:00"))
        assertEquals(2, total)
        assertEquals(OrderRow("כהן", "מנות: 4 · שעה: 19:30"), rows[0])
        assertEquals(OrderRow("לוי", "שעה: 20:00"), rows[1])
    }

    @Test fun shortRowsDoNotCrash() {
        val (rows, _) = WidgetModel.rowsFrom(Csv.parse("a,b,c\nx"))
        assertEquals(OrderRow("x", ""), rows[0])
    }

    @Test fun emptyTableHasNoRows() {
        assertEquals(0, WidgetModel.rowsFrom(Table.EMPTY).second)
    }

    @Test fun parsesServerResponses() {
        val ok = OrdersApi.parse("""{"status":"ok","name":"דני","code":"AB12","csv":"a,b\n1,2"}""")
        assertEquals("ok", ok.status); assertEquals("a,b\n1,2", ok.csv); assertNull(ok.error)
        assertEquals("pending", OrdersApi.parse("""{"status":"pending","name":"דני","code":"AB12"}""").status)
        assertNull(OrdersApi.parse("""{"status":"unknown"}""").csv)
        assertEquals("too_big", OrdersApi.parse("""{"status":"ok","csv":"","error":"too_big"}""").error)
    }

    @Test fun nonJsonServerAnswerIsAnError() {
        for (bad in listOf("busy", "error", "invalid", "")) {
            val failed = try { OrdersApi.parse(bad); false } catch (e: java.io.IOException) { true }
            assertTrue(bad, failed)
        }
    }
}
