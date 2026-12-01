package net.flowt.sekki24.notification

import net.flowt.sekki24.data.CalendarItemType
import net.flowt.sekki24.data.CalendarRepository
import java.time.LocalDate

data class NotificationPayload(
    val title: String,
    val body: String,
    val targetType: CalendarItemType,
    val targetIndex: Int,
    val isChangeDay: Boolean
)

/**
 * 既存 check_notifications.php と同等の通知判定・文面生成ロジック。
 * - 二十四節気の開始日を優先登録し、同日に重なる七十二候（初候）は空くまで1日ずつ進めて登録する。
 * - 頻度が SEKKI_ONLY のときは変更日のみ通知（それ以外は null）。
 * - 頻度が DAILY のときは変更日なら変更日文面、通常日なら「節気名／節気名：候和名」を通知。
 */
object NotificationPlanner {

    private data class ChangeDayEntry(
        val type: CalendarItemType,
        val index: Int,
        val typeLabel: String,
        val name: String,
        val reading: String
    )

    fun buildPayloadForDate(
        repository: CalendarRepository,
        date: LocalDate,
        frequency: NotifyFrequency
    ): NotificationPayload? {
        val changeMap = buildChangeDayMap(repository, date.year)
        val key = formatMonthDay(date.monthValue, date.dayOfMonth)
        val changeEntry = changeMap[key]

        if (changeEntry != null) {
            return NotificationPayload(
                title = "${changeEntry.typeLabel}「${changeEntry.name}」",
                body = "本日から${changeEntry.name}（${changeEntry.reading}）です。",
                targetType = changeEntry.type,
                targetIndex = changeEntry.index,
                isChangeDay = true
            )
        }

        if (frequency == NotifyFrequency.SEKKI_ONLY) {
            return null
        }

        val today = repository.getTodayCalendar(date)
        return NotificationPayload(
            title = today.sekki.name,
            body = "${today.sekki.name}：${today.kou.wamei}（${today.kou.reading}）",
            targetType = CalendarItemType.KOU,
            targetIndex = today.kou.index,
            isChangeDay = false
        )
    }

    private fun buildChangeDayMap(
        repository: CalendarRepository,
        year: Int
    ): Map<String, ChangeDayEntry> {
        val map = LinkedHashMap<String, ChangeDayEntry>()

        // 1. 二十四節気の開始日を登録
        repository.sekkiList.forEach { sekki ->
            val key = formatMonthDay(sekki.startDate.month, sekki.startDate.day)
            map[key] = ChangeDayEntry(
                type = CalendarItemType.SEKKI,
                index = sekki.index,
                typeLabel = "二十四節気",
                name = sekki.name,
                reading = sekki.reading
            )
        }

        // 2. 七十二候の開始日を登録（既に二十四節気等がある日は空くまで+1日ずらす）
        repository.kouList.forEach { kou ->
            var d = LocalDate.of(year, kou.startDate.month, kou.startDate.day)
            var key = formatMonthDay(d.monthValue, d.dayOfMonth)
            var attempts = 0
            while (map.containsKey(key) && attempts < 10) {
                d = d.plusDays(1)
                key = formatMonthDay(d.monthValue, d.dayOfMonth)
                attempts++
            }
            map[key] = ChangeDayEntry(
                type = CalendarItemType.KOU,
                index = kou.index,
                typeLabel = "七十二候",
                name = kou.wamei,
                reading = kou.reading
            )
        }

        return map
    }

    private fun formatMonthDay(month: Int, day: Int): String = "%02d-%02d".format(month, day)
}
