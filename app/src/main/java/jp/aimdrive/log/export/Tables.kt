package jp.aimdrive.log.export

import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 表の1マス。CSV と Excel で同じ値を書き分ける。 */
sealed interface Cell {
    data class Text(val v: String) : Cell
    /**
     * 数値。decimals を指定すると CSV で小数点以下の桁数をそろえる(例: 給油量 40.00)。
     * unit を指定すると Excel ではセルの書式で単位を付ける(値は数値のまま)。
     */
    data class Num(val v: Double, val decimals: Int? = null, val unit: NumUnit? = null) : Cell
    data class Day(val millis: Long) : Cell
    data class DateTime(val millis: Long) : Cell
    data object Empty : Cell
}

fun text(s: String?): Cell = if (s.isNullOrEmpty()) Cell.Empty else Cell.Text(s)
/** Excel のセルの書式で付ける単位。style は styles.xml の cellXfs の番号。 */
enum class NumUnit(val numFmtId: Int, val formatCode: String, val style: Int) {
    Km(166, "#,##0\"km\"", 5),
    Celsius(167, "0\"℃\"", 6),
    Liter(168, "00.00\"L\"", 7),
    UnitPrice(169, "\"¥\"000\"-\"", 8),
    Yen(170, "\"¥\"#,##0\"-\"", 9),
}

fun num(v: Number?, decimals: Int? = null, unit: NumUnit? = null): Cell =
    if (v == null) Cell.Empty else Cell.Num(v.toDouble(), decimals, unit)

data class Table(val name: String, val header: List<String>, val rows: List<List<Cell>>)

object Csv {
    private fun fmtNum(c: Cell.Num): String = when {
        c.decimals != null -> "%.${c.decimals}f".format(Locale.US, c.v)
        c.v == Math.rint(c.v) && kotlin.math.abs(c.v) < 1e15 -> c.v.toLong().toString()
        else -> c.v.toBigDecimal().stripTrailingZeros().toPlainString()
    }

    fun value(c: Cell): String = when (c) {
        is Cell.Text -> c.v
        is Cell.Num -> fmtNum(c)
        is Cell.Day -> SimpleDateFormat("yyyy/MM/dd", Locale.JAPAN).format(Date(c.millis))
        is Cell.DateTime -> SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.JAPAN).format(Date(c.millis))
        Cell.Empty -> ""
    }

    /** RFC 4180: カンマ・改行・ダブルクォートを含む値はダブルクォートで囲む */
    fun quote(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** UTF-8(BOM付き)、カンマ区切り、CRLF */
    fun write(file: File, t: Table) {
        file.outputStream().buffered().use { out ->
            out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
            val w = out.writer(Charsets.UTF_8)
            w.write(t.header.joinToString(",") { quote(it) }); w.write("\r\n")
            for (r in t.rows) { w.write(r.joinToString(",") { quote(value(it)) }); w.write("\r\n") }
            w.flush()
        }
    }
}

/**
 * 最小限の xlsx(Office Open XML)を自前で書く。Apache POI は使わない。
 * 数値は数値セル、日付・日時は日付セル(yyyy/mm/dd、yyyy/mm/dd hh:mm)。1行目は見出しでウィンドウ枠を固定。
 */
object Xlsx {
    private fun esc(s: String) = buildString {
        for (ch in s) when (ch) {
            '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;"); '"' -> append("&quot;")
            else -> if (ch.code < 0x20 && ch != '\n' && ch != '\t' && ch != '\r') append(' ') else append(ch)
        }
    }

    /** Excel の日付シリアル値(端末のタイムゾーンでの日時) */
    fun serial(millis: Long): Double {
        val local = millis + TimeZone.getDefault().getOffset(millis)
        return local / 86_400_000.0 + 25569.0
    }

    private fun colName(i: Int): String {
        var n = i + 1
        val sb = StringBuilder()
        while (n > 0) { val r = (n - 1) % 26; sb.insert(0, ('A' + r)); n = (n - 1) / 26 }
        return sb.toString()
    }

    private fun styleOf(c: Cell.Num) = when {
        c.unit != null -> " s=\"${c.unit.style}\""
        c.decimals == 2 -> " s=\"4\""
        else -> ""
    }

    /** セルの書式で単位を付けた列は、見出しから単位を外す(例: 開始ODO(km) → 開始ODO) */
    private val unitInHeader = Regex("\\((km|℃|L|円/L|円)\\)$")
    fun excelHeader(t: Table): List<String> = t.header.map { it.replace(unitInHeader, "") }

    fun write(out: OutputStream, tables: List<Table>) {
        ZipOutputStream(out).use { z ->
            fun put(name: String, body: String) {
                z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
                    tables.indices.joinToString("") { """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" } +
                    "</Types>",
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""",
            )
            put(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""" +
                    tables.mapIndexed { i, t -> """<sheet name="${esc(t.name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" }.joinToString("") +
                    "</sheets></workbook>",
            )
            put(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                    tables.indices.joinToString("") { """<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""" } +
                    """<Relationship Id="rId${tables.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""",
            )
            // スタイル: 0=標準 1=日付 2=日時 3=見出し(太字) 4=小数2桁 5〜9=単位付き(NumUnit)
            val units = NumUnit.entries
            put(
                "xl/styles.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><numFmts count="${2 + units.size}"><numFmt numFmtId="164" formatCode="yyyy/mm/dd"/><numFmt numFmtId="165" formatCode="yyyy/mm/dd hh:mm"/>""" +
                    units.joinToString("") { """<numFmt numFmtId="${it.numFmtId}" formatCode="${esc(it.formatCode)}"/>""" } +
                    """</numFmts><fonts count="2"><font><sz val="11"/><name val="Yu Gothic"/></font><font><b/><sz val="11"/><name val="Yu Gothic"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="${5 + units.size}"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="165" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/><xf numFmtId="2" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>""" +
                    units.joinToString("") { """<xf numFmtId="${it.numFmtId}" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>""" } +
                    """</cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>""",
            )
            tables.forEachIndexed { i, t ->
                z.putNextEntry(ZipEntry("xl/worksheets/sheet${i + 1}.xml"))
                val w = z.writer(Charsets.UTF_8)
                w.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews><cols>""")
                val header = excelHeader(t)
                header.forEachIndexed { c, h ->
                    val width = when {
                        h.contains("日時") -> 17; h.contains("住所") -> 36; h.contains("年月日") -> 12
                        else -> (h.length * 2 + 4).coerceIn(10, 24)
                    }
                    w.write("""<col min="${c + 1}" max="${c + 1}" width="$width" customWidth="1"/>""")
                }
                w.write("</cols><sheetData>")
                w.write("""<row r="1">""")
                header.forEachIndexed { c, h -> w.write("""<c r="${colName(c)}1" t="inlineStr" s="3"><is><t>${esc(h)}</t></is></c>""") }
                w.write("</row>")
                t.rows.forEachIndexed { ri, r ->
                    val rn = ri + 2
                    w.write("""<row r="$rn">""")
                    r.forEachIndexed { c, cell ->
                        val ref = "${colName(c)}$rn"
                        when (cell) {
                            is Cell.Text -> w.write("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">${esc(cell.v)}</t></is></c>""")
                            is Cell.Num -> w.write("""<c r="$ref"${styleOf(cell)}><v>${cell.v.toBigDecimal().stripTrailingZeros().toPlainString()}</v></c>""")
                            is Cell.Day -> w.write("""<c r="$ref" s="1"><v>${Math.floor(serial(cell.millis)).toLong()}</v></c>""")
                            is Cell.DateTime -> w.write("""<c r="$ref" s="2"><v>${"%.10f".format(Locale.US, serial(cell.millis))}</v></c>""")
                            Cell.Empty -> {}
                        }
                    }
                    w.write("</row>")
                }
                w.write("</sheetData></worksheet>")
                w.flush()
                z.closeEntry()
            }
        }
    }
}
