package net.flowt.sekki24.data

import java.time.LocalDate

enum class Season(val label: String) {
    SPRING("春"),
    SUMMER("夏"),
    AUTUMN("秋"),
    WINTER("冬");

    companion object {
        fun fromSekkiIndex(index: Int): Season = when (index) {
            in 0..5 -> SPRING
            in 6..11 -> SUMMER
            in 12..17 -> AUTUMN
            else -> WINTER
        }
    }
}

enum class CalendarItemType(val key: String) {
    SEKKI("sekki"),
    KOU("kou");

    companion object {
        fun fromKey(key: String?): CalendarItemType? = entries.find { it.key == key }
    }
}

data class MonthDay(val month: Int, val day: Int) {
    val sortKey: Int get() = month * 100 + day

    override fun toString(): String = "$month/$day"

    companion object {
        fun parse(raw: String): MonthDay {
            val parts = raw.trim().split("/")
            require(parts.size == 2) { "Invalid MonthDay format: '$raw'" }
            val month = parts[0].toInt()
            val day = parts[1].toInt()
            require(month in 1..12 && day in 1..31) { "Out of range MonthDay: '$raw'" }
            return MonthDay(month, day)
        }
    }
}

data class SekkiItem(
    val index: Int,
    val name: String,
    val reading: String,
    val startDate: MonthDay,
    val endDate: MonthDay,
    val description: String,
    val imageUrl: String,
    val rawTitle: String,
    val slug: String
) {
    val season: Season get() = Season.fromSekkiIndex(index)
    val periodText: String get() = "${startDate}〜${endDate}"
}

data class KouItem(
    val index: Int,
    val kouName: String,
    val wamei: String,
    val reading: String,
    val startDate: MonthDay,
    val endDate: MonthDay,
    val description: String,
    val imageUrl: String,
    val rawTitle: String
) {
    val sekkiIndex: Int get() = index / 3
    val phaseLabel: String
        get() = when (index % 3) {
            0 -> "初候"
            1 -> "次候"
            else -> "末候"
        }
    val season: Season get() = Season.fromSekkiIndex(sekkiIndex)
    val periodText: String get() = "${startDate}〜${endDate}"

    /** 本文の最初の1文（句点まで）を抜き出す */
    fun firstSentence(): String {
        val cleaned = description.replace("\r\n", "\n").trim()
        val idx = cleaned.indexOf('。')
        return if (idx >= 0) cleaned.substring(0, idx + 1) else cleaned
    }
}

data class SeasonalWord(
    val periodName: String,
    val term: String,
    val reading: String,
    val explanation: String
) {
    val hasDistinctReading: Boolean
        get() = reading.isNotBlank() && reading != term
}

data class TodayCalendar(
    val date: LocalDate,
    val sekki: SekkiItem,
    val kou: KouItem,
    val isSekkiFirstDay: Boolean,
    val relatedWords: List<SeasonalWord>
)

enum class WidgetTheme(
    val key: String,
    val label: String,
    val summary: String
) {
    AUTO("auto", "自動（ライト／ダーク）", "端末の外観モードに合わせて和紙と墨色を自動切替"),
    WASHI("washi", "和紙・墨", "温かみのある生成り和紙のカード"),
    SUMI("sumi", "墨・漆黒", "落ち着いた濃墨のダークカード"),
    TRANSPARENT_LIGHT("transparent_light", "透過・白文字", "壁紙に馴染む透明背景（暗い壁紙向け）"),
    TRANSPARENT_DARK("transparent_dark", "透過・墨文字", "壁紙に馴染む透明背景（明るい壁紙向け）"),
    PHOTO("photo", "季節写真", "現在の季節写真を背景に表示（オンライン取得＋キャッシュ）");

    companion object {
        fun fromKey(key: String?): WidgetTheme =
            entries.find { it.key == key } ?: AUTO
    }
}

enum class TapTargetMode(
    val key: String,
    val label: String
) {
    AUTO_PRIORITY("auto", "自動（節気初日は二十四節気、普段は七十二候）"),
    KOU("kou", "常に七十二候の解説を開く"),
    SEKKI("sekki", "常に二十四節気の解説を開く");

    companion object {
        fun fromKey(key: String?): TapTargetMode =
            entries.find { it.key == key } ?: AUTO_PRIORITY
    }
}

data class WidgetSettings(
    val theme: WidgetTheme = WidgetTheme.AUTO,
    val tapTargetMode: TapTargetMode = TapTargetMode.AUTO_PRIORITY,
    val showSeasonalWord: Boolean = true
)

class CalendarDataException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
