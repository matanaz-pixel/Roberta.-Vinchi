package il.co.roberta.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private val json = """{"status":"ok","name":"דני","code":"AB12","asOf":1700000000000,"uncounted":[{"name":"x"}],
      "suppliers":[{"name":"אבי","items":[{"name":"לימון","unit":"ק\"ג","have":1,"target":4,"order":3}]},
                   {"name":"ירקות","items":[{"name":"סחוג","unit":"ליטר","have":4,"target":10,"order":6.5}]}]}"""

    @Test fun parsesSuppliersAndItems() {
        val r = OrdersApi.parse(json)
        assertEquals("ok", r.status)
        assertEquals(listOf("אבי", "ירקות"), r.suppliers!!.map { it.name })
        assertEquals(6.5, r.suppliers!![1].items[0].order, 0.0)
        assertEquals(1, r.uncounted)
        assertEquals(1700000000000, r.asOf)
    }

    @Test fun linesGroupBySupplierAndFormatQuantities() {
        val lines = WidgetModel.linesFrom(OrdersApi.parse(json).suppliers!!)
        assertEquals(
            listOf(Line.Supplier("אבי"), Line.Item("לימון: 3 ק\"ג"), Line.Supplier("ירקות"), Line.Item("סחוג: 6.5 ליטר")),
            lines,
        )
    }

    @Test fun noSuppliersMeansNoLines() {
        assertTrue(WidgetModel.linesFrom(OrdersApi.parse("""{"status":"ok","suppliers":[]}""").suppliers!!).isEmpty())
    }

    @Test fun nonOkResponsesHaveNoSuppliers() {
        assertNull(OrdersApi.parse("""{"status":"pending","name":"דני","code":"AB12"}""").suppliers)
        assertNull(OrdersApi.parse("""{"status":"unknown"}""").suppliers)
    }

    @Test fun nonJsonServerAnswerIsAnError() {
        for (bad in listOf("busy", "error", "invalid", "")) {
            val failed = try { OrdersApi.parse(bad); false } catch (e: java.io.IOException) { true }
            assertTrue(bad, failed)
        }
    }
}
