package io.github.michaelmassoni.tessera.core.settings

/** RFC 4180 CSV, as apps' imports and exports read and write it (Authenticator, Wallet). */
object Csv {
    /** The rows of [text]; quoted fields may hold commas, quotes and line breaks. Blank rows are dropped. */
    fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> {
                    field.append('"')
                    i++
                }

                c == '"' -> {
                    quoted = !quoted
                }

                !quoted && c == ',' -> {
                    row += field.toString()
                    field.clear()
                }

                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                    row += field.toString()
                    field.clear()
                    if (row.any { it.isNotEmpty() }) rows += row
                    row = mutableListOf()
                }

                else -> {
                    field.append(c)
                }
            }
            i++
        }
        row += field.toString()
        if (row.any { it.isNotEmpty() }) rows += row
        return rows
    }

    /** One row, fields quoted where they need it, ended with CRLF. */
    fun row(fields: List<String>): String =
        fields.joinToString(",", postfix = "\r\n") { f ->
            if (f.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + f.replace("\"", "\"\"") + "\"" else f
        }
}
