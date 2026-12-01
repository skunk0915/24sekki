package net.flowt.sekki24

import net.flowt.sekki24.data.CalendarItemType
import net.flowt.sekki24.data.CalendarRepository
import net.flowt.sekki24.notification.NotificationPlanner
import net.flowt.sekki24.notification.NotifyFrequency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate

class NotificationPlannerTest {

    private lateinit var repository: CalendarRepository

    @Before
    fun setup() {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            if (File(dir, "24sekki.csv").exists()) return@repeat
            dir = dir.parentFile ?: return@repeat
        }
        repository = CalendarRepository.fromCsvStrings(
            File(dir, "24sekki.csv").readText(Charsets.UTF_8),
            File(dir, "72kou.csv").readText(Charsets.UTF_8),
            File(dir, "seasonal_words.csv").readText(Charsets.UTF_8)
        )
    }

    @Test
    fun sekkiStartDayNotifiesSekkiAndShiftsFirstKouToNextDay() {
        // 立春(2/4)は二十四節気を通知、同日開始の第一候「東風解凍」は翌日(2/5)にずらして通知
        val feb4 = NotificationPlanner.buildPayloadForDate(
            repository, LocalDate.of(2026, 2, 4), NotifyFrequency.SEKKI_ONLY
        )
        assertNotNull(feb4)
        assertEquals("二十四節気「立春」", feb4!!.title)
        assertEquals(CalendarItemType.SEKKI, feb4.targetType)
        assertEquals(0, feb4.targetIndex)
        assertTrue(feb4.isChangeDay)

        val feb5 = NotificationPlanner.buildPayloadForDate(
            repository, LocalDate.of(2026, 2, 5), NotifyFrequency.SEKKI_ONLY
        )
        assertNotNull(feb5)
        assertEquals("七十二候「東風解凍」", feb5!!.title)
        assertEquals(CalendarItemType.KOU, feb5.targetType)
        assertEquals(0, feb5.targetIndex)
        assertTrue(feb5.isChangeDay)
    }

    @Test
    fun skipsNonChangeDayWhenFrequencyIsSekkiOnly() {
        // 2/6 は節気・候の切り替え日ではない
        val feb6 = NotificationPlanner.buildPayloadForDate(
            repository, LocalDate.of(2026, 2, 6), NotifyFrequency.SEKKI_ONLY
        )
        assertNull(feb6)
    }

    @Test
    fun notifiesRegularDayWhenFrequencyIsDaily() {
        val feb6 = NotificationPlanner.buildPayloadForDate(
            repository, LocalDate.of(2026, 2, 6), NotifyFrequency.DAILY
        )
        assertNotNull(feb6)
        assertEquals("立春", feb6!!.title)
        assertTrue(feb6.body.contains("東風解凍"))
        assertEquals(CalendarItemType.KOU, feb6.targetType)
        assertEquals(0, feb6.targetIndex)
        assertFalse(feb6.isChangeDay)
    }
}
