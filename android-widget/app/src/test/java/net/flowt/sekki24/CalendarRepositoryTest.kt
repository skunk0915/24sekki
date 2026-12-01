package net.flowt.sekki24

import net.flowt.sekki24.data.CalendarDataException
import net.flowt.sekki24.data.CalendarRepository
import net.flowt.sekki24.data.CsvParser
import net.flowt.sekki24.data.Season
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate

class CalendarRepositoryTest {

    private lateinit var repository: CalendarRepository

    @Before
    fun setup() {
        val projectRoot = findRepoRoot()
        val sekkiCsv = File(projectRoot, "24sekki.csv").readText(Charsets.UTF_8)
        val kouCsv = File(projectRoot, "72kou.csv").readText(Charsets.UTF_8)
        val wordsCsv = File(projectRoot, "seasonal_words.csv").readText(Charsets.UTF_8)
        repository = CalendarRepository.fromCsvStrings(sekkiCsv, kouCsv, wordsCsv)
    }

    private fun findRepoRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            if (File(dir, "24sekki.csv").exists() && File(dir, "72kou.csv").exists()) {
                return dir
            }
            dir = dir.parentFile ?: return@repeat
        }
        error("Repository root containing 24sekki.csv not found from ${System.getProperty("user.dir")}")
    }

    @Test
    fun csvCountsMatch24SekkiAnd72Kou() {
        assertEquals(24, repository.sekkiList.size)
        assertEquals(72, repository.kouList.size)
        assertTrue(repository.seasonalWords.isNotEmpty())
        assertEquals("立春", repository.sekkiList.first().name)
        assertEquals("大寒", repository.sekkiList.last().name)
        assertEquals("東風解凍", repository.kouList.first().wamei)
        assertEquals("鶏始乳", repository.kouList.last().wamei)
    }

    @Test
    fun coversAll366DaysIncludingLeapDay() {
        var date = LocalDate.of(2024, 1, 1)
        var count = 0
        while (date.year == 2024) {
            val today = repository.getTodayCalendar(date)
            assertTrue("sekki empty on $date", today.sekki.name.isNotBlank())
            assertTrue("kou empty on $date", today.kou.wamei.isNotBlank())
            date = date.plusDays(1)
            count++
        }
        assertEquals(366, count)
    }

    @Test
    fun handlesYearCrossingWinterSolsticeAnd66thKou() {
        val dec31 = repository.getTodayCalendar(LocalDate.of(2026, 12, 31))
        assertEquals("冬至", dec31.sekki.name)
        assertEquals("雪下出麦", dec31.kou.wamei)
        assertEquals(Season.WINTER, dec31.sekki.season)

        val jan1 = repository.getTodayCalendar(LocalDate.of(2027, 1, 1))
        assertEquals("冬至", jan1.sekki.name)
        assertEquals("雪下出麦", jan1.kou.wamei)

        val jan4 = repository.getTodayCalendar(LocalDate.of(2027, 1, 4))
        assertEquals("冬至", jan4.sekki.name)
        assertEquals("雪下出麦", jan4.kou.wamei)

        val jan5 = repository.getTodayCalendar(LocalDate.of(2027, 1, 5))
        assertEquals("小寒", jan5.sekki.name)
        assertEquals("芹乃栄", jan5.kou.wamei)
        assertTrue(jan5.isSekkiFirstDay)
    }

    @Test
    fun handlesLeapDayFeb29AsFifthKou() {
        val feb28 = repository.getTodayCalendar(LocalDate.of(2024, 2, 28))
        val feb29 = repository.getTodayCalendar(LocalDate.of(2024, 2, 29))
        assertEquals("雨水", feb29.sekki.name)
        assertEquals("霞始靆", feb29.kou.wamei)
        assertEquals(feb28.kou.index, feb29.kou.index)
        assertFalse(feb29.isSekkiFirstDay)
    }

    @Test
    fun checksTodayDec1CalendarAndSeasonalWords() {
        val dec1 = repository.getTodayCalendar(LocalDate.of(2026, 12, 1))
        assertEquals("小雪", dec1.sekki.name)
        assertEquals("朔風払葉", dec1.kou.wamei)
        assertEquals("小雪", repository.getSekkiForKou(dec1.kou).name)
        assertEquals(3, repository.getKousForSekki(dec1.sekki).size)
        assertTrue(dec1.relatedWords.isNotEmpty())
    }

    @Test
    fun parserHandlesQuotedMultilineAndEscapedQuotes() {
        val csv = "a,b\n\"hello\nworld\",\"say \"\"hi\"\"\"\n"
        val rows = CsvParser.parse(csv)
        assertEquals(1, rows.size)
        assertEquals("hello\nworld", rows[0]["a"])
        assertEquals("say \"hi\"", rows[0]["b"])
    }

    @Test(expected = CalendarDataException::class)
    fun throwsOnInvalidSekkiCountWithoutSilentFallback() {
        CalendarRepository(
            sekkiList = repository.sekkiList.take(23),
            kouList = repository.kouList,
            seasonalWords = repository.seasonalWords
        )
    }
}
