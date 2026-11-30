package il.co.roberta.widget

/** טבלה מ-CSV: שורת כותרות ושורות נתונים. שורות ריקות לגמרי מדולגות. */
data class Table(val headers: List<String>, val rows: List<List<String>>) {
    companion object { val EMPTY = Table(emptyList(), emptyList()) }
}

/** מפענח CSV לפי RFC 4180 (שדות במרכאות, מרכאות כפולות, ירידות שורה בתוך שדה), כמו שהגיליון מייצא. */
object Csv {
    fun parse(text: String): Table {
        val records = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        fun endField() { row.add(field.toString()); field.setLength(0) }
        fun endRow() {
            endField()
            if (row.any { it.isNotBlank() }) records.add(row)
            row = ArrayList()
        }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { field.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == ',' -> endField()
                !quoted && c == '\n' -> endRow()
                !quoted && c == '\r' -> Unit
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        if (records.isEmpty()) return Table.EMPTY
        return Table(records[0].map { it.trim() }, records.drop(1))
    }
}
