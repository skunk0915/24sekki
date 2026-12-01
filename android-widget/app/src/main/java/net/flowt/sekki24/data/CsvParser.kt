package net.flowt.sekki24.data

/**
 * RFC 4180 準拠の CSV パーサー。
 * ダブルクォート内の改行・カンマ・エスケープ済みダブルクォート("")を安全に処理する。
 */
object CsvParser {

    fun parse(content: String): List<Map<String, String>> {
        val cleaned = content.removePrefix("\uFEFF")
        val rows = parseRows(cleaned)
        if (rows.isEmpty()) {
            throw CalendarDataException("CSV データが空です")
        }
        val headers = rows.first().map { it.trim() }
        val result = ArrayList<Map<String, String>>(rows.size - 1)
        for (i in 1 until rows.size) {
            val row = rows[i]
            if (row.all { it.isBlank() }) continue
            val map = LinkedHashMap<String, String>(headers.size)
            for (colIdx in headers.indices) {
                map[headers[colIdx]] = if (colIdx < row.size) row[colIdx] else ""
            }
            result.add(map)
        }
        return result
    }

    private fun parseRows(input: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var currentRow = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val len = input.length

        while (i < len) {
            val ch = input[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && input[i + 1] == '"') {
                        field.append('"')
                        i += 2
                    } else {
                        inQuotes = false
                        i++
                    }
                } else {
                    field.append(ch)
                    i++
                }
            } else {
                when (ch) {
                    '"' -> {
                        inQuotes = true
                        i++
                    }
                    ',' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        i++
                    }
                    '\r' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        rows.add(currentRow)
                        currentRow = ArrayList()
                        i += if (i + 1 < len && input[i + 1] == '\n') 2 else 1
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        rows.add(currentRow)
                        currentRow = ArrayList()
                        i++
                    }
                    else -> {
                        field.append(ch)
                        i++
                    }
                }
            }
        }

        if (inQuotes) {
            throw CalendarDataException("CSV のダブルクォートが閉じられていません")
        }

        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            rows.add(currentRow)
        }
        return rows
    }
}
