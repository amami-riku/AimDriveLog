package jp.aimdrive.log

import jp.aimdrive.log.data.Fuel
import jp.aimdrive.log.data.Maintenance
import jp.aimdrive.log.data.MaintenanceItems
import jp.aimdrive.log.data.ServiceGuide
import jp.aimdrive.log.data.ServiceHistory
import jp.aimdrive.log.data.ServiceKind
import jp.aimdrive.log.data.ServiceLast
import jp.aimdrive.log.data.ServiceLimit
import jp.aimdrive.log.export.AutoExport
import jp.aimdrive.log.export.Cell
import jp.aimdrive.log.export.Csv
import jp.aimdrive.log.export.NumUnit
import jp.aimdrive.log.export.Table
import jp.aimdrive.log.export.Report
import jp.aimdrive.log.export.Xlsx
import jp.aimdrive.log.export.num
import jp.aimdrive.log.location.Ambient
import jp.aimdrive.log.location.Prefectures
import jp.aimdrive.log.ui.Fmt
import jp.aimdrive.log.ui.drumSteps
import jp.aimdrive.log.ui.monthLabel
import jp.aimdrive.log.ui.monthStart
import jp.aimdrive.log.ui.odoStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.TimeZone
import java.util.zip.ZipInputStream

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

    @Test fun excelUnitsAreCellFormats() {
        val t = Table(
            "給油記録",
            listOf("給油時ODO(km)", "給油量(L)", "単価(円/L)", "金額(円)", "開始気温(℃)"),
            listOf(listOf(num(48012, unit = NumUnit.Km), num(38.52, 2, NumUnit.Liter), num(158, unit = NumUnit.UnitPrice), num(6086, unit = NumUnit.Yen), num(12, unit = NumUnit.Celsius))),
        )
        assertEquals(listOf("給油時ODO", "給油量", "単価", "金額", "開始気温"), Xlsx.excelHeader(t))
        val bytes = ByteArrayOutputStream().also { Xlsx.write(it, listOf(t)) }.toByteArray()
        val files = mutableMapOf<String, String>()
        ZipInputStream(bytes.inputStream()).use { z ->
            while (true) { val e = z.nextEntry ?: break; files[e.name] = z.readBytes().toString(Charsets.UTF_8) }
        }
        val styles = files.getValue("xl/styles.xml")
        assertTrue(styles.contains("formatCode=\"#,##0&quot;km&quot;\""))
        assertTrue(styles.contains("formatCode=\"0&quot;℃&quot;\""))
        assertTrue(styles.contains("formatCode=\"00.00&quot;L&quot;\""))
        assertTrue(styles.contains("formatCode=\"&quot;¥&quot;000&quot;-&quot;\""))
        assertTrue(styles.contains("formatCode=\"&quot;¥&quot;#,##0&quot;-&quot;\""))
        val sheet = files.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("<c r=\"A2\" s=\"5\"><v>48012</v>"))
        assertTrue(sheet.contains("<c r=\"B2\" s=\"7\"><v>38.52</v>"))
        assertTrue(sheet.contains("<c r=\"D2\" s=\"9\"><v>6086</v>"))
        assertTrue(sheet.contains("<t>給油時ODO</t>"))
        // CSV は今まで通り見出しに単位、値は数値のみ
        assertEquals("38.52", Csv.value(num(38.52, 2, NumUnit.Liter)))
    }

    @Test
    fun autoExportFileNamesAreStablePerDrive() {
        val tz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
        try {
            // 2026-12-28 09:05 JST
            val (csv, jpg) = AutoExport.fileNames("マイ/カー", 1_798_416_300_000L)
            assertEquals("AimDriveLog_運行記録_マイ_カー_20261228-0905.csv", csv)
            assertEquals("AimDriveLog_走行レポート_マイ_カー_20261228-0905.jpg", jpg)
            assertEquals(csv to jpg, AutoExport.fileNames("マイ/カー", 1_798_416_300_000L))
            assertEquals("AimDriveLog_運行記録_車両_20261228-0905.csv", AutoExport.fileNames(null, 1_798_416_300_000L).first)
        } finally {
            TimeZone.setDefault(tz)
        }
    }

    private fun day(y: Int, m: Int, d: Int) = java.util.GregorianCalendar(y, m - 1, d).timeInMillis

    @Test
    fun serviceMonthsAreFullMonths() {
        assertEquals(5, ServiceGuide.monthsBetween(day(2026, 6, 24), day(2026, 12, 23)))
        assertEquals(6, ServiceGuide.monthsBetween(day(2026, 6, 23), day(2026, 12, 23)))
        assertEquals(6, ServiceGuide.monthsBetween(day(2026, 8, 31), day(2027, 2, 28)))
        assertEquals(0, ServiceGuide.monthsBetween(day(2027, 1, 1), day(2026, 12, 23)))
    }

    @Test
    fun tripIsDistanceSinceLastFuel() {
        val now = day(2026, 12, 23)
        fun trip(last: ServiceLast?, odo: Int) = ServiceGuide.status(ServiceKind.FUEL, last, odo, now, ServiceKind.FUEL.standard).km
        assertEquals(234, trip(ServiceLast(day(2026, 12, 1), 10_000), 10_234))
        // 給油時の ODO が今の ODO より大きいとき(給油記録を先に入れたとき)は 0
        assertEquals(0, trip(ServiceLast(day(2026, 12, 1), 10_050), 10_000))
        assertEquals(null, trip(null, 10_000))
        assertEquals(null, trip(ServiceLast(day(2026, 12, 1), null), 10_000))
    }

    @Test
    fun driveTripShowsOneDecimal() {
        assertEquals("0.0", Fmt.tripKm(0.0))
        assertEquals("0.0", Fmt.tripKm(99.9))
        assertEquals("0.1", Fmt.tripKm(100.0))
        assertEquals("12.3", Fmt.tripKm(12_399.0))
        assertEquals("1,234.5", Fmt.tripKm(1_234_567.0))
    }

    @Test
    fun serviceIsDueByDistanceOrPeriod() {
        val now = day(2026, 12, 23)
        fun due(k: ServiceKind, last: ServiceLast?, odo: Int, l: ServiceLimit = k.standard) = ServiceGuide.status(k, last, odo, now, l).due
        val recent = day(2026, 12, 1)
        assertEquals(false, due(ServiceKind.OIL, ServiceLast(recent, 10_000), 14_999))
        assertEquals(true, due(ServiceKind.OIL, ServiceLast(recent, 10_000), 15_000))
        assertEquals(true, due(ServiceKind.OIL, ServiceLast(day(2026, 6, 23), 10_000), 10_100))
        // 給油は期間では知らせない
        assertEquals(false, due(ServiceKind.FUEL, ServiceLast(day(2020, 1, 1), 10_000), 10_399, ServiceLimit(400, 1)))
        assertEquals(true, due(ServiceKind.FUEL, ServiceLast(recent, 10_000), 10_400))
        // 記録なし・前回の ODO なし・目安が空欄(0)なら、その条件では知らせない
        assertEquals(false, due(ServiceKind.TIRE, null, 90_000))
        assertEquals(false, due(ServiceKind.TIRE, ServiceLast(recent, null), 90_000))
        assertEquals(false, due(ServiceKind.BATTERY, ServiceLast(day(2010, 1, 1), 0), 200_000, ServiceLimit(0, 0)))
    }

    @Test
    fun serviceHistoryMergesNewestFirst() {
        val d1 = day(2026, 12, 1)
        val d2 = day(2026, 12, 2)
        val m = listOf(
            Maintenance(id = 1, vehicleId = 1, date = d1, odo = 100, item = MaintenanceItems.OIL),
            Maintenance(id = 2, vehicleId = 1, date = d2, odo = null, item = MaintenanceItems.WASH),
        )
        val f = listOf(
            Fuel(id = 1, vehicleId = 1, date = d2, odo = 200),
            Fuel(id = 2, vehicleId = 1, date = d1, odo = 150),
            Fuel(id = 3, vehicleId = 1, date = day(2025, 12, 31), odo = 50),
        )
        fun rows(item: String?, year: Int? = null) = ServiceHistory.filter(ServiceHistory.merge(m, f), item, year).map { it.item to it.id }
        assertEquals(
            listOf(ServiceHistory.FUEL to 1L, MaintenanceItems.WASH to 2L, ServiceHistory.FUEL to 2L, MaintenanceItems.OIL to 1L, ServiceHistory.FUEL to 3L),
            rows(null),
        )
        assertEquals(listOf(ServiceHistory.FUEL to 1L, ServiceHistory.FUEL to 2L), rows(ServiceHistory.FUEL, 2026))
        assertEquals(listOf(ServiceHistory.FUEL to 3L), rows(null, 2025))
        assertEquals(emptyList<Pair<String, Long>>(), rows(MaintenanceItems.OIL, 2025))
        assertEquals(listOf(2026, 2025), ServiceHistory.years(ServiceHistory.merge(m, f)))
        assertEquals(listOf(MaintenanceItems.OIL to 1L), rows(MaintenanceItems.OIL))
        assertEquals(emptyList<Pair<String, Long>>(), rows(MaintenanceItems.TIRE))
    }

    @Test
    fun drumSwipeMovesOneStepPerRow() {
        assertEquals(0 to 23f, drumSteps(23f, 24f))
        assertEquals(1 to -1f, drumSteps(-25f, 24f)) // 上へスワイプで次の数字
        assertEquals(-2 to 2f, drumSteps(50f, 24f)) // 下へ速くスワイプすると一度に2つ戻る
    }

    @Test
    fun odoStepCarriesAndStopsAtEnds() {
        assertEquals(1000, odoStep(999, 1, 1))
        assertEquals(900, odoStep(1000, 100, -1))
        assertEquals(5, odoStep(25, 10, -3))
        assertEquals(999_999, odoStep(999_998, 1, 4))
        assertEquals(999_998, odoStep(999_998, 10, 1))
    }

    @Test
    fun monthNumberCrossesYear() {
        val dec = 2026 * 12 + 11
        assertEquals("2026年12月", monthLabel(dec))
        assertEquals("2027年1月", monthLabel(dec + 1))
        assertEquals(day(2027, 1, 1), monthStart(dec + 1))
    }
}
