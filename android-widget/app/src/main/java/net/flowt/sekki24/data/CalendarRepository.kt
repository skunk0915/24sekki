package net.flowt.sekki24.data

import android.content.Context
import java.time.LocalDate
import java.time.ZoneId

/**
 * 二十四節気・七十二候・季節のことばのデータ管理および日付判定ロジック。
 * タイムゾーンは常に Asia/Tokyo を基準とする。
 */
class CalendarRepository(
    val sekkiList: List<SekkiItem>,
    val kouList: List<KouItem>,
    val seasonalWords: List<SeasonalWord>
) {
    init {
        if (sekkiList.size != 24) {
            throw CalendarDataException("二十四節気データが24件ではありません: ${sekkiList.size}件")
        }
        if (kouList.size != 72) {
            throw CalendarDataException("七十二候データが72件ではありません: ${kouList.size}件")
        }
    }

    private val wordsByPeriod: Map<String, List<SeasonalWord>> =
        seasonalWords.groupBy { it.periodName }

    fun getTodayCalendar(date: LocalDate = LocalDate.now(JST_ZONE)): TodayCalendar {
        val month = date.monthValue
        val day = date.dayOfMonth

        val sekki = findSekkiForDate(month, day)
        val kou = findKouForDate(month, day)
        val isSekkiFirstDay = (sekki.startDate.month == month && sekki.startDate.day == day)
        val relatedWords = getSeasonalWordsForKou(kou)

        return TodayCalendar(
            date = date,
            sekki = sekki,
            kou = kou,
            isSekkiFirstDay = isSekkiFirstDay,
            relatedWords = relatedWords
        )
    }

    fun findSekkiForDate(month: Int, day: Int): SekkiItem {
        return sekkiList.firstOrNull { isDateInRange(month, day, it.startDate, it.endDate) }
            ?: throw CalendarDataException("該当する二十四節気が見つかりません: $month/$day")
    }

    fun findKouForDate(month: Int, day: Int): KouItem {
        // 平年表記の CSV（第五候: 2/24〜2/28）において、うるう年の 2/29 は 2/28 末日の候（霞始靆）に含める
        val effectiveDay = if (month == 2 && day == 29) 28 else day
        return kouList.firstOrNull { isDateInRange(month, effectiveDay, it.startDate, it.endDate) }
            ?: throw CalendarDataException("該当する七十二候が見つかりません: $month/$day")
    }

    fun getSekkiForKou(kou: KouItem): SekkiItem {
        return sekkiList[kou.sekkiIndex]
    }

    fun getKousForSekki(sekki: SekkiItem): List<KouItem> {
        val start = sekki.index * 3
        return kouList.subList(start, start + 3)
    }

    fun getPrevSekkiIndex(index: Int): Int = if (index > 0) index - 1 else sekkiList.lastIndex
    fun getNextSekkiIndex(index: Int): Int = if (index < sekkiList.lastIndex) index + 1 else 0

    fun getPrevKouIndex(index: Int): Int = if (index > 0) index - 1 else kouList.lastIndex
    fun getNextKouIndex(index: Int): Int = if (index < kouList.lastIndex) index + 1 else 0

    fun getSeasonalWordsForKou(kou: KouItem): List<SeasonalWord> =
        wordsByPeriod[kou.wamei].orEmpty()

    fun getSeasonalWordsForSekki(sekki: SekkiItem): List<SeasonalWord> =
        wordsByPeriod[sekki.name].orEmpty()

    companion object {
        val JST_ZONE: ZoneId = ZoneId.of("Asia/Tokyo")

        @Volatile
        private var cachedInstance: CalendarRepository? = null

        fun getInstance(context: Context): CalendarRepository {
            cachedInstance?.let { return it }
            return synchronized(this) {
                cachedInstance ?: loadFromAssets(context.applicationContext).also {
                    cachedInstance = it
                }
            }
        }

        private fun loadFromAssets(context: Context): CalendarRepository {
            val assets = context.assets
            val sekkiCsv = assets.open("24sekki.csv").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val kouCsv = assets.open("72kou.csv").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val wordsCsv = assets.open("seasonal_words.csv").bufferedReader(Charsets.UTF_8).use { it.readText() }
            return fromCsvStrings(sekkiCsv, kouCsv, wordsCsv)
        }

        fun fromCsvStrings(
            sekkiCsv: String,
            kouCsv: String,
            wordsCsv: String
        ): CalendarRepository {
            val sekkiRows = CsvParser.parse(sekkiCsv)
            val sekkiList = sekkiRows.mapIndexed { idx, row ->
                SekkiItem(
                    index = idx,
                    name = row.requireColumn("節気名", idx),
                    reading = row.requireColumn("読み", idx),
                    startDate = MonthDay.parse(row.requireColumn("開始年月日", idx)),
                    endDate = MonthDay.parse(row.requireColumn("終了年月日", idx)),
                    description = row["本文"].orEmpty().trim(),
                    imageUrl = row["画像URL"].orEmpty().trim(),
                    rawTitle = row["raw_title"].orEmpty().trim(),
                    slug = row["slug"].orEmpty().trim()
                )
            }

            val kouRows = CsvParser.parse(kouCsv)
            val kouList = kouRows.mapIndexed { idx, row ->
                KouItem(
                    index = idx,
                    kouName = row.requireColumn("候名", idx),
                    wamei = row.requireColumn("和名", idx),
                    reading = row.requireColumn("読み", idx),
                    startDate = MonthDay.parse(row.requireColumn("開始年月日", idx)),
                    endDate = MonthDay.parse(row.requireColumn("終了年月日", idx)),
                    description = row["本文"].orEmpty().trim(),
                    imageUrl = row["画像URL"].orEmpty().trim(),
                    rawTitle = row["raw_title"].orEmpty().trim()
                )
            }

            val wordRows = CsvParser.parse(wordsCsv)
            val words = wordRows.mapNotNull { row ->
                val period = row["時期"].orEmpty().trim()
                val term = row["語句"].orEmpty().trim()
                if (period.isEmpty() || term.isEmpty()) return@mapNotNull null
                SeasonalWord(
                    periodName = period,
                    term = term,
                    reading = row["語句（読み）"].orEmpty().trim(),
                    explanation = row["解説"].orEmpty().trim()
                )
            }

            return CalendarRepository(sekkiList, kouList, words)
        }

        private fun Map<String, String>.requireColumn(column: String, rowIndex: Int): String {
            val value = this[column]?.trim()
            if (value.isNullOrEmpty()) {
                throw CalendarDataException("CSV 必須列 '$column' が空です (row=$rowIndex)")
            }
            return value
        }

        fun isDateInRange(month: Int, day: Int, start: MonthDay, end: MonthDay): Boolean {
            val current = month * 100 + day
            val startKey = start.sortKey
            val endKey = end.sortKey
            return if (startKey <= endKey) {
                current in startKey..endKey
            } else {
                // 年跨ぎ期間（例: 冬至 12/21〜1/4、第六十六候 12/31〜1/4）
                current >= startKey || current <= endKey
            }
        }
    }
}
