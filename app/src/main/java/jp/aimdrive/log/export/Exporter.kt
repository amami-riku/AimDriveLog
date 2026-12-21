package jp.aimdrive.log.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import jp.aimdrive.log.data.AppDatabase
import jp.aimdrive.log.data.Drive
import jp.aimdrive.log.data.Vehicle
import jp.aimdrive.log.ui.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class DataKind(val label: String) { Drives("運行記録"), Maintenance("整備記録"), Fuel("給油記録"), Route("走行ルート") }

data class ExportOptions(
    /** null は すべての車両 */
    val vehicleId: Long?,
    val kinds: Set<DataKind>,
    /** null は すべての期間。to は終了日の翌日 0:00 */
    val from: Long?,
    val to: Long?,
    val excel: Boolean,
    /** true なら、まだ CSV・Excel に書き出していない記録だけ */
    val onlyNew: Boolean = false,
)

/** 条件に合う件数(画面の要約用) */
data class ExportCounts(val drives: Int, val maintenance: Int, val fuel: Int)

object Exporter {
    const val MIME_CSV = "text/csv"
    const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    const val MIME_KML = "application/vnd.google-earth.kml+xml"
    const val MIME_ZIP = "application/zip"
    const val MIME_JPG = "image/jpeg"

    fun dir(context: Context) = File(context.cacheDir, "exports").apply { mkdirs() }

    /** 古いエクスポートファイルを消す(次のエクスポート時とアプリ起動時) */
    fun cleanOldFiles(context: Context) {
        dir(context).listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun stamp(t: Long = System.currentTimeMillis()) = SimpleDateFormat("yyyyMMdd-HHmm", Locale.JAPAN).format(Date(t))

    /** ファイル名に使えない文字を置き換える */
    fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), "_").trim().ifEmpty { "車両" }

    private fun vehicleLabel(vehicles: Map<Long, Vehicle>, id: Long?) =
        if (id == null) "全車両" else safe(vehicles[id]?.name ?: "車両")

    suspend fun counts(db: AppDatabase, o: ExportOptions): ExportCounts = withContext(Dispatchers.IO) {
        val from = o.from ?: 0L
        val to = o.to ?: Long.MAX_VALUE
        ExportCounts(
            db.drives().finishedRange(o.vehicleId, from, to, o.onlyNew).size,
            db.maintenance().range(o.vehicleId, from, to, o.onlyNew).size,
            db.fuel().range(o.vehicleId, from, to, o.onlyNew).size,
        )
    }

    /** いちばん新しい書き出しの日時(運行・整備・給油のどれか)。一度も書き出していなければ null。 */
    suspend fun lastExportedAt(db: AppDatabase): Long? = withContext(Dispatchers.IO) {
        listOfNotNull(db.drives().lastExportedAt(), db.maintenance().lastExportedAt(), db.fuel().lastExportedAt()).maxOrNull()
    }

    /** いちばん新しい書き出しで付けた「書き出し済み」を外し、未エクスポートに戻す(送り損ねたとき用) */
    suspend fun undoLastExport(db: AppDatabase): Boolean = withContext(Dispatchers.IO) {
        val at = lastExportedAt(db) ?: return@withContext false
        db.drives().unmarkExported(at)
        db.maintenance().unmarkExported(at)
        db.fuel().unmarkExported(at)
        true
    }

    /** SQLite の変数の上限(古い端末で 999)を超えないよう分けて更新する */
    private suspend fun mark(ids: List<Long>, at: Long, f: suspend (List<Long>, Long) -> Unit) {
        ids.chunked(500).forEach { f(it, at) }
    }

    /**
     * ファイルを作る。0件なら空のリスト。
     * CSV・Excel に入れた運行・整備・給油の記録には、書き出した日時の印を付ける(走行ルートの KML だけでは付けない)。
     */
    suspend fun build(context: Context, o: ExportOptions): List<File> = withContext(Dispatchers.IO) {
        val db = AppDatabase.get(context)
        cleanOldFiles(context)
        val out = dir(context)
        val vehicles = db.vehicles().all().associateBy { it.id }
        val from = o.from ?: 0L
        val to = o.to ?: Long.MAX_VALUE
        val vname = vehicleLabel(vehicles, o.vehicleId)
        val st = stamp()
        fun vcols(id: Long) = listOf(text(vehicles[id]?.name), text(vehicles[id]?.plate))

        val tables = mutableListOf<Table>()
        val drives = if (DataKind.Drives in o.kinds || DataKind.Route in o.kinds) db.drives().finishedRange(o.vehicleId, from, to, o.onlyNew) else emptyList()
        if (DataKind.Drives in o.kinds && drives.isNotEmpty()) tables += drivesTable(drives, vehicles)
        val maint = if (DataKind.Maintenance in o.kinds) db.maintenance().range(o.vehicleId, from, to, o.onlyNew) else emptyList()
        if (maint.isNotEmpty()) {
            tables += Table(
                DataKind.Maintenance.label,
                listOf("車両名", "登録番号", "整備年月日", "整備時ODO(km)", "整備項目", "備考"),
                maint.map { m -> vcols(m.vehicleId) + listOf(Cell.Day(m.date), num(m.odo, unit = NumUnit.Km), text(m.item), text(m.note)) },
            )
        }
        val fuels = if (DataKind.Fuel in o.kinds) db.fuel().range(o.vehicleId, from, to, o.onlyNew) else emptyList()
        if (fuels.isNotEmpty()) {
            tables += Table(
                DataKind.Fuel.label,
                listOf("車両名", "登録番号", "給油年月日", "給油場所", "給油時ODO(km)", "ガソリン種別", "給油量(L)", "単価(円/L)", "金額(円)"),
                fuels.map { f ->
                    vcols(f.vehicleId) + listOf(Cell.Day(f.date), text(f.place), num(f.odo, unit = NumUnit.Km), text(f.gasType), num(f.liters, 2, NumUnit.Liter), num(f.unitPrice, unit = NumUnit.UnitPrice), num(f.amountYen, unit = NumUnit.Yen))
                },
            )
        }

        val files = mutableListOf<File>()
        if (tables.isNotEmpty()) {
            if (o.excel) {
                val f = File(out, "AimDriveLog_${vname}_$st.xlsx")
                f.outputStream().buffered().use { Xlsx.write(it, tables) }
                files += f
            } else {
                for (t in tables) {
                    val f = File(out, "AimDriveLog_${t.name}_${vname}_$st.csv")
                    Csv.write(f, t)
                    files += f
                }
            }
            val at = System.currentTimeMillis()
            if (DataKind.Drives in o.kinds) mark(drives.map { it.id }, at) { ids, t -> db.drives().markExported(ids, t) }
            mark(maint.map { it.id }, at) { ids, t -> db.maintenance().markExported(ids, t) }
            mark(fuels.map { it.id }, at) { ids, t -> db.fuel().markExported(ids, t) }
        }
        if (DataKind.Route in o.kinds && drives.isNotEmpty()) {
            val kmlDir = File(out, "kml_$st").apply { mkdirs() }
            val kmls = drives.map { d -> writeKml(db, kmlDir, d, vehicles[d.vehicleId]) }
            if (kmls.size >= 21) {
                val zip = File(out, "AimDriveLog_走行ルート_${vname}_$st.zip")
                ZipOutputStream(zip.outputStream().buffered()).use { z ->
                    for (k in kmls) {
                        z.putNextEntry(ZipEntry(k.name)); k.inputStream().use { it.copyTo(z) }; z.closeEntry()
                    }
                }
                kmlDir.deleteRecursively()
                files += zip
            } else files += kmls
        }
        files
    }

    private fun Double.round6() = Math.round(this * 1e6) / 1e6

    /** 運行記録の表(CSV・Excel 共通。運行終了後の自動エクスポートでも使う) */
    fun drivesTable(drives: List<Drive>, vehicles: Map<Long, Vehicle>): Table {
        fun vcols(id: Long) = listOf(text(vehicles[id]?.name), text(vehicles[id]?.plate))
        return Table(
            DataKind.Drives.label,
            listOf(
                "車両名", "登録番号", "開始日時", "開始緯度", "開始経度", "開始住所", "開始場所名", "開始天気", "開始気温(℃)", "開始ODO(km)",
                "終了日時", "終了緯度", "終了経度", "終了住所", "終了場所名", "終了天気", "終了気温(℃)", "終了ODO(km)", "走行距離(km)", "運行時間(分)",
            ),
            drives.map { d ->
                vcols(d.vehicleId) + listOf(
                    Cell.DateTime(d.startAt), num(d.startLat?.round6()), num(d.startLon?.round6()), text(d.startAddress), text(d.startName),
                    text(d.startWeather), num(d.startTemp, unit = NumUnit.Celsius), num(d.startOdo, unit = NumUnit.Km),
                    d.endAt?.let { Cell.DateTime(it) } ?: Cell.Empty, num(d.endLat?.round6()), num(d.endLon?.round6()), text(d.endAddress), text(d.endName),
                    text(d.endWeather), num(d.endTemp, unit = NumUnit.Celsius), num(d.endOdo, unit = NumUnit.Km), num(d.distanceKm, unit = NumUnit.Km), num(d.minutes),
                )
            },
        )
    }

    /** 位置情報は運行ごとに読み出して書く(全件をメモリに載せない) */
    private suspend fun writeKml(db: AppDatabase, dir: File, d: Drive, v: Vehicle?): File {
        var f = File(dir, "AimDriveLog_${safe(v?.name ?: "車両")}_${stamp(d.startAt)}.kml")
        var n = 2
        while (f.exists()) f = File(dir, "AimDriveLog_${safe(v?.name ?: "車両")}_${stamp(d.startAt)}_${n++}.kml")
        val pts = db.track().forDrive(d.id)
        f.writer(Charsets.UTF_8).buffered().use { Kml.write(it, d, v, pts) }
        return f
    }

    /** 運行1件の KML を共有(運行履歴の一覧・編集画面から) */
    suspend fun shareKmlOfDrive(vm: MainViewModel, d: Drive) {
        val ctx = vm.getApplication<android.app.Application>()
        if (d.endAt == null) { vm.toast("運行中の運行は書き出せません"); return }
        val file = withContext(Dispatchers.IO) {
            val db = AppDatabase.get(ctx)
            cleanOldFiles(ctx)
            writeKml(db, dir(ctx), d, db.vehicles().get(d.vehicleId))
        }
        share(ctx, listOf(file))
    }

    fun mimeOf(f: File) = when (f.extension.lowercase()) {
        "csv" -> MIME_CSV; "xlsx" -> MIME_XLSX; "kml" -> MIME_KML; "zip" -> MIME_ZIP; "jpg", "jpeg" -> MIME_JPG
        else -> "application/octet-stream"
    }

    /** Android の共有シートを開く(Quick Share・Gmail・ドライブなどが出る) */
    fun share(context: Context, files: List<File>) {
        if (files.isEmpty()) return
        val auth = "${context.packageName}.files"
        val uris = files.map { FileProvider.getUriForFile(context, auth, it) }
        val mimes = files.map { mimeOf(it) }.distinct()
        val mime = if (mimes.size == 1) mimes[0] else "*/*"
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uris[0])
                clipData = ClipData.newRawUri(files[0].name, uris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(uris))
                clipData = ClipData.newRawUri(files[0].name, uris[0]).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } }
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(intent, "共有").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }
}
