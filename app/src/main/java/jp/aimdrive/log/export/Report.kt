package jp.aimdrive.log.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import jp.aimdrive.log.data.Drive
import jp.aimdrive.log.data.TrackPoint
import jp.aimdrive.log.data.Vehicle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tan

/** 地図の種類(地理院タイル)。NONE は地図なし(方眼の背景に経路だけ)。 */
enum class MapKind(val label: String, val layer: String?, val ext: String) {
    STD("標準", "std", "png"), PALE("淡色", "pale", "png"), PHOTO("写真", "seamlessphoto", "jpg"), NONE("地図なし", null, "")
}

class MapUnavailableException : Exception()

/** 地理院タイルの取得(アプリのキャッシュに保存し、同じ範囲は使い回す)。 */
object Tiles {
    fun cacheFile(context: Context, kind: MapKind, z: Int, x: Int, y: Int) =
        File(context.cacheDir, "tiles/${kind.layer}/$z/$x/$y.${kind.ext}")

    fun get(context: Context, kind: MapKind, z: Int, x: Int, y: Int): Bitmap? {
        val f = cacheFile(context, kind, z, x, y)
        if (f.exists()) BitmapFactory.decodeFile(f.path)?.let { return it }
        val url = URL("https://cyberjapandata.gsi.go.jp/xyz/${kind.layer}/$z/$x/$y.${kind.ext}")
        val con = url.openConnection() as HttpURLConnection
        con.connectTimeout = 8000
        con.readTimeout = 10000
        con.setRequestProperty("User-Agent", "AimDriveLog/1.0 (Android)")
        return try {
            when (con.responseCode) {
                200 -> {
                    val bytes = con.inputStream.use { it.readBytes() }
                    f.parentFile?.mkdirs()
                    f.writeBytes(bytes)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
                404 -> null // タイルがない場所(海など)
                else -> throw MapUnavailableException()
            }
        } catch (e: java.io.IOException) {
            throw MapUnavailableException()
        } finally {
            con.disconnect()
        }
    }
}

object Report {
    const val W = 1080
    const val H = 1440

    /** 書き出す JPG の大きさ。描画(W×H)の 2/3 に縮めて容量を減らす。 */
    private const val OUT_W = W * 2 / 3
    private const val OUT_H = H * 2 / 3

    /** JPG の品質 */
    private const val JPEG_QUALITY = 70

    private const val MAP_TOP = 250
    private const val MAP_H = 720

    // Web メルカトル(ズーム z の全体ピクセル座標)
    private fun px(lon: Double, z: Int) = (lon + 180.0) / 360.0 * 256.0 * 2.0.pow(z)
    private fun py(lat: Double, z: Int): Double {
        val r = Math.toRadians(lat)
        return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * 256.0 * 2.0.pow(z)
    }

    private fun inJapan(pts: List<Pair<Double, Double>>) = pts.all { (lat, lon) -> lat in 20.0..46.0 && lon in 122.0..154.0 }

    /** Douglas-Peucker 法で間引く(画面のピクセル座標で、許容誤差 eps) */
    fun simplify(pts: List<Pair<Float, Float>>, eps: Float): List<Pair<Float, Float>> {
        if (pts.size < 3) return pts
        val keep = BooleanArray(pts.size)
        keep[0] = true; keep[pts.size - 1] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(0 to pts.size - 1)
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast()
            val (ax, ay) = pts[a]; val (bx, by) = pts[b]
            val dx = bx - ax; val dy = by - ay
            val len = sqrt(dx * dx + dy * dy)
            var maxD = 0f; var idx = -1
            for (i in a + 1 until b) {
                val (x, y) = pts[i]
                val d = if (len == 0f) sqrt((x - ax) * (x - ax) + (y - ay) * (y - ay)) else abs(dy * x - dx * y + bx * ay - by * ax) / len
                if (d > maxD) { maxD = d; idx = i }
            }
            if (maxD > eps && idx > 0) { keep[idx] = true; stack.addLast(a to idx); stack.addLast(idx to b) }
        }
        return pts.filterIndexed { i, _ -> keep[i] }
    }

    /**
     * 走行レポートを描く。地図を取れないときは MapUnavailableException(kind が NONE なら投げない)。
     */
    suspend fun render(
        context: Context, d: Drive, v: Vehicle?, track: List<TrackPoint>, kind: MapKind, showAddress: Boolean,
    ): Bitmap = withContext(Dispatchers.IO) {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val normal = Typeface.DEFAULT
        val navy = Color.parseColor("#14233D")
        val gray = Color.parseColor("#5D6672")
        val endAt = d.endAt ?: d.startAt

        // 上部
        p.color = navy; c.drawRect(0f, 0f, W.toFloat(), MAP_TOP.toFloat(), p)
        p.color = Color.WHITE
        p.typeface = bold; p.textSize = 34f; c.drawText("走行レポート", 56f, 78f, p)
        val cal = Calendar.getInstance().apply { timeInMillis = d.startAt }
        val wd = "日月火水木金土"[cal.get(Calendar.DAY_OF_WEEK) - 1]
        val tf = SimpleDateFormat("HH:mm", Locale.JAPAN)
        p.textSize = 54f
        c.drawText("${SimpleDateFormat("yyyy/MM/dd", Locale.JAPAN).format(Date(d.startAt))}($wd)${tf.format(Date(d.startAt))}–${tf.format(Date(endAt))}", 56f, 160f, p)
        p.typeface = normal; p.textSize = 30f; p.alpha = 204
        c.drawText(listOfNotNull(v?.name, v?.plate).filter { it.isNotEmpty() }.joinToString(" "), 56f, 214f, p)
        p.alpha = 255

        // 地図
        val ll = track.map { it.lat to it.lon }.ifEmpty {
            listOfNotNull(
                if (d.startLat != null && d.startLon != null) d.startLat to d.startLon else null,
                if (d.endLat != null && d.endLon != null) d.endLat to d.endLon else null,
            )
        }
        c.save()
        c.clipRect(0, MAP_TOP, W, MAP_TOP + MAP_H)
        c.translate(0f, MAP_TOP.toFloat())
        val useMap = kind != MapKind.NONE && ll.isNotEmpty() && inJapan(ll)
        var screen: List<Pair<Float, Float>> = emptyList()
        var metersPerPx = 0.0
        if (ll.isNotEmpty()) {
            val minLat = ll.minOf { it.first }; val maxLat = ll.maxOf { it.first }
            val minLon = ll.minOf { it.second }; val maxLon = ll.maxOf { it.second }
            // 経路全体が収まり、上下左右に1割の余白が残る最大のズーム(5〜17)
            var z = 17
            while (z > 5) {
                val w = px(maxLon, z) - px(minLon, z)
                val h = py(minLat, z) - py(maxLat, z)
                if (w <= W * 0.8 && h <= MAP_H * 0.8) break
                z--
            }
            val cx = (px(minLon, z) + px(maxLon, z)) / 2
            val cy = (py(minLat, z) + py(maxLat, z)) / 2
            val left = cx - W / 2.0
            val top = cy - MAP_H / 2.0
            metersPerPx = 156543.03392 * cos(Math.toRadians((minLat + maxLat) / 2)) / 2.0.pow(z)
            if (useMap) {
                val tx0 = floor(left / 256).toInt(); val tx1 = floor((left + W) / 256).toInt()
                val ty0 = floor(top / 256).toInt(); val ty1 = floor((top + MAP_H) / 256).toInt()
                p.color = Color.parseColor("#F3F0E8"); c.drawRect(0f, 0f, W.toFloat(), MAP_H.toFloat(), p)
                val fp = Paint(Paint.FILTER_BITMAP_FLAG)
                for (tx in tx0..tx1) for (ty in ty0..ty1) {
                    val tile = Tiles.get(context, kind, z, tx, ty) ?: continue
                    val dx = (tx * 256 - left).toFloat(); val dy = (ty * 256 - top).toFloat()
                    c.drawBitmap(tile, Rect(0, 0, tile.width, tile.height), RectF(dx, dy, dx + 256, dy + 256), fp)
                }
                screen = ll.map { (lat, lon) -> (px(lon, z) - left).toFloat() to (py(lat, z) - top).toFloat() }
            } else {
                drawGrid(c, p)
                // 地図なし: 同じ投影でズームを決めずに枠いっぱい(8割)に描く
                val xs = ll.map { px(it.second, 20) }; val ys = ll.map { py(it.first, 20) }
                val bw = (xs.max() - xs.min()).coerceAtLeast(1.0); val bh = (ys.max() - ys.min()).coerceAtLeast(1.0)
                val s = min(W * 0.8 / bw, MAP_H * 0.8 / bh).coerceAtMost(1.0)
                val ox = (W - bw * s) / 2; val oy = (MAP_H - bh * s) / 2
                screen = ll.indices.map { i -> (ox + (xs[i] - xs.min()) * s).toFloat() to (oy + (ys[i] - ys.min()) * s).toFloat() }
                metersPerPx = 156543.03392 * cos(Math.toRadians(ll.map { it.first }.average())) / 2.0.pow(20) / s
            }
        } else drawGrid(c, p)

        if (screen.isNotEmpty()) {
            val line = if (screen.size > 1000) simplify(screen, 1f) else screen
            if (line.size > 1) {
                val path = Path().apply { moveTo(line[0].first, line[0].second); line.drop(1).forEach { lineTo(it.first, it.second) } }
                val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
                sp.color = Color.WHITE; sp.strokeWidth = 20f; c.drawPath(path, sp)
                sp.color = Color.parseColor("#2F6BFF"); sp.strokeWidth = 11f; c.drawPath(path, sp)
            }
            pin(c, p, screen.first(), Color.parseColor("#1D9A55"), "S", bold)
            pin(c, p, screen.last(), Color.parseColor("#D9342B"), "G", bold)
        }
        // 縮尺
        if (metersPerPx > 0) {
            val bar = listOf(50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000, 50000).firstOrNull { it / metersPerPx >= 90 } ?: 50000
            val bpx = (bar / metersPerPx).toFloat()
            p.color = Color.argb(217, 255, 255, 255); c.drawRect(24f, 640f, 24f + bpx + 40f, 700f, p)
            p.color = Color.parseColor("#222222")
            c.drawRect(44f, 684f, 44f + bpx, 689f, p); c.drawRect(44f, 672f, 48f, 689f, p); c.drawRect(44f + bpx - 4f, 672f, 44f + bpx, 689f, p)
            p.typeface = bold; p.textSize = 20f
            c.drawText(if (bar >= 1000) "${bar / 1000} km" else "$bar m", 44f, 664f, p)
        }
        val attr = if (useMap) "出典：国土地理院" else if (kind == MapKind.NONE) "地図なし(経路のみ)" else "日本国外のため地図なし(経路のみ)"
        p.typeface = normal; p.textSize = 20f
        val aw = p.measureText(attr)
        p.color = Color.argb(217, 255, 255, 255); c.drawRect(W - aw - 36f, 688f, W.toFloat() - 12f, 720f, p)
        p.color = Color.parseColor("#333333"); c.drawText(attr, W - aw - 24f, 711f, p)
        c.restore()

        // 数字
        p.color = Color.WHITE; c.drawRect(0f, 970f, W.toFloat(), H.toFloat(), p)
        val dist = (d.distanceKm ?: 0).toDouble()
        val mins = ((endAt - d.startAt) / 60000).coerceAtLeast(0)
        val speed = if (mins > 0) dist / (mins / 60.0) else 0.0
        val stats = listOf(
            Triple("走行距離", if (dist % 1.0 == 0.0) dist.toLong().toString() else "%.1f".format(Locale.US, dist), "km"),
            Triple("運行時間", if (mins >= 60) "${mins / 60}:%02d".format(mins % 60) else mins.toString(), if (mins >= 60) "時間" else "分"),
            Triple("平均速度", "%.1f".format(Locale.US, speed), "km/h"),
        )
        stats.forEachIndexed { k, (lb, value, unit) ->
            val cx = 180f + k * 360f
            p.textAlign = Paint.Align.CENTER; p.color = gray; p.typeface = normal; p.textSize = 26f
            c.drawText(lb, cx, 1026f, p)
            p.typeface = bold; p.textSize = 64f; val vw = p.measureText(value)
            p.textSize = 26f; val uw = p.measureText(unit)
            p.textAlign = Paint.Align.LEFT; p.color = navy
            val x0 = cx - (vw + uw + 6) / 2
            p.textSize = 64f; c.drawText(value, x0, 1102f, p)
            p.textSize = 26f; c.drawText(unit, x0 + vw + 6, 1102f, p)
            if (k > 0) c.drawRect(k * 360f, 1000f, k * 360f + 2, 1110f, p)
        }
        p.color = Color.parseColor("#E3E6EA"); c.drawRect(56f, 1140f, 1024f, 1142f, p)
        val gap = if (showAddress) 120f else 90f
        row(c, p, 1196f, Color.parseColor("#1D9A55"), "S", tf.format(Date(d.startAt)), d.startName, d.startAddress, weatherText(d.startWeather, d.startTemp), d.startOdo, showAddress, bold)
        row(c, p, 1196f + gap, Color.parseColor("#D9342B"), "G", tf.format(Date(endAt)), d.endName, d.endAddress, weatherText(d.endWeather, d.endTemp), d.endOdo, showAddress, bold)
        p.color = navy; c.drawRect(0f, 1392f, W.toFloat(), H.toFloat(), p)
        p.color = Color.WHITE; p.typeface = bold; p.textSize = 22f; p.textAlign = Paint.Align.LEFT
        c.drawText("AimDriveLog", 56f, 1424f, p)
        bmp
    }

    private fun weatherText(w: String, t: Int?) = listOfNotNull(w.ifEmpty { null }, t?.let { "$it℃" }).joinToString(" ")

    private fun drawGrid(c: Canvas, p: Paint) {
        p.color = Color.parseColor("#F7F7F5"); c.drawRect(0f, 0f, W.toFloat(), MAP_H.toFloat(), p)
        p.color = Color.parseColor("#E2E2DC"); p.strokeWidth = 1f
        var g = 0f
        while (g <= W) { c.drawLine(g, 0f, g, MAP_H.toFloat(), p); g += 40f }
        g = 0f
        while (g <= MAP_H) { c.drawLine(0f, g, W.toFloat(), g, p); g += 40f }
    }

    private fun pin(c: Canvas, p: Paint, at: Pair<Float, Float>, color: Int, t: String, bold: Typeface) {
        val (x, y) = at
        p.color = Color.argb(64, 0, 0, 0); c.drawCircle(x + 2, y + 3, 27f, p)
        p.color = Color.WHITE; c.drawCircle(x, y, 27f, p)
        p.color = color; c.drawCircle(x, y, 22f, p)
        p.color = Color.WHITE; p.typeface = bold; p.textSize = 24f; p.textAlign = Paint.Align.CENTER
        c.drawText(t, x, y + 9, p)
        p.textAlign = Paint.Align.LEFT
    }

    private fun ellipsize(p: Paint, s: String, maxW: Float): String {
        if (p.measureText(s) <= maxW) return s
        var e = s
        while (e.isNotEmpty() && p.measureText("$e…") > maxW) e = e.dropLast(1)
        return "$e…"
    }

    private fun row(
        c: Canvas, p: Paint, y: Float, col: Int, lb: String, time: String, name: String, addr: String, wx: String, odo: Int?, showAddr: Boolean, bold: Typeface,
    ) {
        p.color = col; c.drawCircle(78f, y - 12, 20f, p)
        p.color = Color.WHITE; p.typeface = bold; p.textSize = 22f; p.textAlign = Paint.Align.CENTER
        c.drawText(lb, 78f, y - 4, p); p.textAlign = Paint.Align.LEFT
        p.color = Color.parseColor("#14233D"); p.textSize = 34f
        // 住所を載せないときは、名称がなくても住所を出さない
        val title = name.ifEmpty { if (showAddr) "" else "(名称なし)" }
        c.drawText(ellipsize(p, "$time  $title", 900f), 118f, y, p)
        p.color = Color.parseColor("#5D6672"); p.typeface = Typeface.DEFAULT; p.textSize = 24f
        var yy = y + 38
        if (showAddr) { c.drawText(ellipsize(p, addr, 900f), 118f, yy, p); yy += 34 }
        c.drawText(listOf(wx, odo?.let { "ODO ${"%,d".format(Locale.US, it)} km" } ?: "").filter { it.isNotEmpty() }.joinToString("  "), 118f, yy, p)
    }

    fun save(context: Context, bmp: Bitmap, d: Drive, v: Vehicle?): File {
        val dir = Exporter.dir(context)
        val f = File(dir, "AimDriveLog_走行レポート_${Exporter.safe(v?.name ?: "車両")}_${SimpleDateFormat("yyyyMMdd-HHmm", Locale.JAPAN).format(Date(d.startAt))}.jpg")
        writeJpeg(bmp, f)
        return f
    }

    /** レポートの画像を縮小して JPG で書く(手動の共有と自動エクスポートで共通)。bmp は画面のプレビューでも使うので変えない。 */
    fun writeJpeg(bmp: Bitmap, f: File) {
        val out = Bitmap.createScaledBitmap(bmp, OUT_W, OUT_H, true)
        try {
            f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        } finally {
            out.recycle()
        }
    }
}

