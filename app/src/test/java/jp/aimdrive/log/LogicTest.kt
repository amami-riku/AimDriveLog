package jp.aimdrive.log

import jp.aimdrive.log.data.Fuel
import jp.aimdrive.log.export.Cell
import jp.aimdrive.log.export.Csv
import jp.aimdrive.log.export.Report
import jp.aimdrive.log.export.Xlsx
import jp.aimdrive.log.location.Ambient
import jp.aimdrive.log.location.Prefectures
import jp.aimdrive.log.ui.StageAssets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class LogicTest {
    @Test fun csvQuotesRfc4180() {
        assertEquals("abc", Csv.quote("abc"))
        assertEquals("\"a,b\"", Csv.quote("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", Csv.quote("say \"hi\""))
        assertEquals("\"a\nb\"", Csv.quote("a\nb"))
    }

    @Test fun csvNumbersHaveNoUnitsOrSeparators() {
        assertEquals("1000", Csv.value(Cell.Num(1000.0)))
        assertEquals("40.00", Csv.value(Cell.Num(40.0, 2)))
        assertEquals("35.65858", Csv.value(Cell.Num(35.65858)))
        assertEquals("", Csv.value(Cell.Empty))
    }

    @Test fun fuelAmountRoundsToYen() {
        assertEquals(6320L, Fuel(vehicleId = 1, date = 0, liters = 40.0, unitPrice = 158.0).amountYen)
        assertEquals(5578L, Fuel(vehicleId = 1, date = 0, liters = 35.25, unitPrice = 158.25).amountYen)
    }

    @Test fun excelSerialIsLocalTime() {
        val old = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
        try {
            // 2027/01/01 00:00 JST
            val t = java.util.GregorianCalendar(2027, 0, 1).timeInMillis
            assertEquals(46388.0, Xlsx.serial(t), 1e-9)
        } finally {
            TimeZone.setDefault(old)
        }
    }

    @Test fun weatherCodes() {
        assertEquals("sunny", Ambient.weatherKey(0, 1.0))
        assertEquals("partly", Ambient.weatherKey(2, 1.0))
        assertEquals("rain", Ambient.weatherKey(61, 12.0))
        assertEquals("snow", Ambient.weatherKey(73, 1.0))
        assertEquals("thunder", Ambient.weatherKey(95, 1.0))
        assertEquals("fog", Ambient.weatherKey(45, 1.0))
        assertEquals("wind", Ambient.weatherKey(1, 12.0))
    }

    @Test fun addressCleanupAndPrefecture() {
        val a = Ambient.cleanAddress("日本、〒100-0005 東京都千代田区丸の内１丁目９")
        assertEquals("東京都千代田区丸の内1丁目9", a)
        assertEquals("13_tokyo", Prefectures.codeOf(a))
        assertEquals("14_kanagawa", Prefectures.codeOf("神奈川県横浜市西区"))
        assertEquals("none", Prefectures.codeOf(""))
    }

    @Test fun douglasPeuckerKeepsEndsAndDropsStraightPoints() {
        val pts = (0..100).map { it.toFloat() to 0f } + listOf(100f to 50f)
        val s = Report.simplify(pts, 1f)
        assertEquals(0f to 0f, s.first())
        assertEquals(100f to 50f, s.last())
        assertTrue(s.size <= 4)
    }

    @Test fun timeOfDayBoundaries() {
        val got = (0..23).map { StageAssets.timeOfDay(it) }
        assertEquals(listOf("night", "night", "night", "night", "night",
            "morning", "morning", "morning", "morning", "morning",
            "noon", "noon", "noon", "noon", "noon", "noon",
            "evening", "evening", "evening",
            "night", "night", "night", "night", "night"), got)
    }
}
