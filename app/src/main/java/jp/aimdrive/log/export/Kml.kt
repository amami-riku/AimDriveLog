package jp.aimdrive.log.export

import jp.aimdrive.log.data.Drive
import jp.aimdrive.log.data.TrackPoint
import jp.aimdrive.log.data.Vehicle
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 走行ルートの KML 2.2(1運行=1ファイル)。XML を順に書き出すだけ。 */
object Kml {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun iso(t: Long) = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(t))
    private fun dt(t: Long) = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.JAPAN).format(Date(t))
    private fun coord(lon: Double, lat: Double) = "%.6f,%.6f".format(Locale.US, lon, lat)

    fun title(d: Drive): String {
        val a = d.startName.ifEmpty { d.startAddress }
        val b = d.endName.ifEmpty { d.endAddress }
        return "${dt(d.startAt)} $a → $b".trim()
    }

    fun write(w: Writer, d: Drive, v: Vehicle?, points: List<TrackPoint>) {
        val endAt = d.endAt ?: return
        val mins = (endAt - d.startAt) / 60000
        w.write("""<?xml version="1.0" encoding="UTF-8"?>
<kml xmlns="http://www.opengis.net/kml/2.2">
<Document>
<name>${esc(title(d))}</name>
<description>${esc(listOfNotNull(v?.name, v?.plate).filter { it.isNotEmpty() }.joinToString(" "))}</description>
<Style id="route"><LineStyle><color>ffff6b2f</color><width>5</width></LineStyle></Style>
<Style id="start"><IconStyle><color>ff559a1d</color></IconStyle></Style>
<Style id="goal"><IconStyle><color>ff2b34d9</color></IconStyle></Style>
""")
        if (points.size > 1) {
            w.write("<Placemark>\n<name>ルート</name>\n<styleUrl>#route</styleUrl>\n<TimeSpan><begin>${iso(d.startAt)}</begin><end>${iso(endAt)}</end></TimeSpan>\n<LineString><tessellate>1</tessellate><coordinates>\n")
            for (p in points) { w.write(coord(p.lon, p.lat)); w.write("\n") }
            w.write("</coordinates></LineString>\n</Placemark>\n")
        }
        val sLat = d.startLat ?: points.firstOrNull()?.lat
        val sLon = d.startLon ?: points.firstOrNull()?.lon
        if (sLat != null && sLon != null) {
            val desc = listOf(
                "住所: ${d.startAddress}", "天気: ${d.startWeather}", "気温: ${d.startTemp?.let { "$it℃" } ?: ""}", "開始ODO: ${d.startOdo} km",
            ).joinToString("\n")
            w.write("<Placemark>\n<name>出発: ${esc(d.startName.ifEmpty { "出発地" })}</name>\n<styleUrl>#start</styleUrl>\n<description>${esc(desc)}</description>\n<TimeStamp><when>${iso(d.startAt)}</when></TimeStamp>\n<Point><coordinates>${coord(sLon, sLat)}</coordinates></Point>\n</Placemark>\n")
        }
        val eLat = d.endLat ?: points.lastOrNull()?.lat
        val eLon = d.endLon ?: points.lastOrNull()?.lon
        if (eLat != null && eLon != null) {
            val desc = listOf(
                "住所: ${d.endAddress}", "天気: ${d.endWeather}", "気温: ${d.endTemp?.let { "$it℃" } ?: ""}",
                "終了ODO: ${d.endOdo ?: ""} km", "走行距離: ${d.distanceKm ?: ""} km", "運行時間: $mins 分",
            ).joinToString("\n")
            w.write("<Placemark>\n<name>到着: ${esc(d.endName.ifEmpty { "到着地" })}</name>\n<styleUrl>#goal</styleUrl>\n<description>${esc(desc)}</description>\n<TimeStamp><when>${iso(endAt)}</when></TimeStamp>\n<Point><coordinates>${coord(eLon, eLat)}</coordinates></Point>\n</Placemark>\n")
        }
        w.write("</Document>\n</kml>\n")
        w.flush()
    }
}
