package jp.aimdrive.log.export

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import jp.aimdrive.log.data.AppDatabase
import jp.aimdrive.log.data.AppSettings
import jp.aimdrive.log.data.Prefs
import kotlinx.coroutines.CancellationException
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 運行終了後の自動エクスポート。
 *
 * 運行終了記録はアプリ内(Room)に先に保存し、運行の ID を「未送信」に積んでから、WorkManager で
 * 設定で選んだ出力先(端末のフォルダ選択で選んだフォルダ、または OneDrive のアプリ専用フォルダ)へ
 * 運行記録の CSV と走行レポートの JPG を書き出す。
 *
 * - ネットワークにつながっているときだけ動く(走行レポートの地図と、ドライブへの書き込みに要るため)。
 *   オフラインで運行を終えても、つながった時点で自動で書き出す。アプリを閉じていても、端末を再起動しても続く。
 * - 書き出せなかったら間隔を空けて再試行し、書き出せるまで未送信に残す。
 * - 書き出した運行には autoExportedAt の印を付ける(手動の「未エクスポートの記録だけ」から外れる。「前回分を戻す」では外さない)。
 * - 同じ名前のファイルがフォルダにあれば書き直さない。OneDrive では同じ名前を置き換える(途中で失敗してやり直したときに二重にしない)。
 */
object AutoExport {
    private const val WORK = "autoExport"
    const val DEST_FOLDER = "folder"
    const val DEST_ONEDRIVE = "onedrive"

    /** 運行終了記録を保存した直後に呼ぶ。自動エクスポートがオフなら何もしない。 */
    fun onDriveFinished(context: Context, driveId: Long) {
        val prefs = Prefs.get(context)
        if (!prefs.settings.value.autoExport) return
        prefs.updatePending { it + driveId }
        schedule(context)
    }

    /** 未送信があれば書き出しを予約する(アプリ起動時・設定変更時・「今すぐ再送」) */
    fun schedule(context: Context, replace: Boolean = false) {
        val prefs = Prefs.get(context)
        val s = prefs.settings.value
        if (!s.autoExport || !isReady(context, s) || prefs.autoExportPending.value.isEmpty()) return
        val req = OneTimeWorkRequestBuilder<AutoExportWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // 実行中なら、その後ろにもう一度つなぐ(実行中に増えた未送信も拾うため)
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE, req,
        )
    }

    /** 出力先が決まっているか(フォルダを選んである、または OneDrive に接続してある) */
    fun isReady(context: Context, s: AppSettings): Boolean =
        if (s.exportDest == DEST_ONEDRIVE) OneDrive.get(context).folder.value != null else s.exportFolderUri != null

    /** 出力先を切り替える。未送信は新しい出力先へ書き出す。 */
    fun setDest(context: Context, dest: String) {
        val prefs = Prefs.get(context)
        if (prefs.settings.value.exportDest == dest) return
        prefs.update { it.copy(exportDest = dest) }
        prefs.setAutoExportError(null)
        schedule(context, replace = true)
    }

    fun onOneDriveConnected(context: Context) {
        Prefs.get(context).setAutoExportError(null)
        schedule(context, replace = true)
    }

    /** フォルダ選択の結果を保存する(書き込み権限をアプリの再起動後も持ち続ける) */
    fun setFolder(context: Context, tree: Uri) {
        val cr = context.contentResolver
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val prefs = Prefs.get(context)
        // 前に選んでいたフォルダの権限は返す
        prefs.settings.value.exportFolderUri?.let { old ->
            if (old != tree.toString()) runCatching { cr.releasePersistableUriPermission(Uri.parse(old), flags) }
        }
        cr.takePersistableUriPermission(tree, flags)
        val name = folderName(context, tree)
        prefs.update { it.copy(exportFolderUri = tree.toString(), exportFolderName = name) }
        prefs.setAutoExportError(null)
        schedule(context, replace = true)
    }

    /** フォルダの表示名(取れなければ URI の末尾) */
    private fun folderName(context: Context, tree: Uri): String {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val name = runCatching {
            context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        val provider = when (tree.authority) {
            "com.google.android.apps.docs.storage" -> "Google ドライブ"
            "com.android.externalstorage.documents" -> "端末"
            else -> null
        }
        return listOfNotNull(provider, name ?: tree.lastPathSegment).joinToString(" / ")
    }

    fun hasPermission(context: Context, tree: String): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.uri.toString() == tree && it.isWritePermission }

    private fun stamp(t: Long) = SimpleDateFormat("yyyyMMdd-HHmm", Locale.JAPAN).format(Date(t))

    /** 書き出すファイル名(CSV・JPG)。同じ運行なら何度呼んでも同じ名前。 */
    fun fileNames(vehicleName: String?, startAt: Long): Pair<String, String> {
        val v = Exporter.safe(vehicleName ?: "車両")
        val st = stamp(startAt)
        return "AimDriveLog_運行記録_${v}_$st.csv" to "AimDriveLog_走行レポート_${v}_$st.jpg"
    }
}

class AutoExportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val prefs = Prefs.get(ctx)
        val s = prefs.settings.value
        if (!s.autoExport || !AutoExport.isReady(ctx, s)) return Result.success()
        val oneDrive = s.exportDest == AutoExport.DEST_ONEDRIVE
        val tree = if (oneDrive) null else Uri.parse(s.exportFolderUri)
        if (tree != null && !AutoExport.hasPermission(ctx, tree.toString())) {
            prefs.setAutoExportError("保存先フォルダに書き込めません。設定でフォルダを選び直してください")
            return Result.failure()
        }
        val parent = tree?.let { DocumentsContract.buildDocumentUriUsingTree(it, DocumentsContract.getTreeDocumentId(it)) }
        fun put(f: File, mime: String) = if (parent == null) OneDrive.get(ctx).upload(f, mime) else copyTo(parent, f, mime)
        val db = AppDatabase.get(ctx)
        val work = File(ctx.cacheDir, "autoexport").apply { mkdirs() }

        val existing = try {
            // OneDrive は同じ名前を置き換えるので、先に調べなくてよい
            if (tree == null) mutableSetOf() else childNames(tree)
        } catch (e: Exception) {
            return fail(prefs, "保存先フォルダを開けません(オフラインか、フォルダが消えた可能性があります)")
        }

        for (id in prefs.autoExportPending.value.sorted()) {
            val d = db.drives().get(id)
            if (d == null || d.endAt == null) { // 消された運行・運行中に戻された運行は送らない
                prefs.updatePending { it - id }
                continue
            }
            val v = db.vehicles().get(d.vehicleId)
            val (csvName, jpgName) = AutoExport.fileNames(v?.name, d.startAt)
            try {
                if (csvName !in existing) {
                    val f = File(work, csvName)
                    Csv.write(f, Exporter.drivesTable(listOf(d), listOfNotNull(v).associateBy { it.id }))
                    put(f, Exporter.MIME_CSV)
                    existing += csvName
                    f.delete()
                }
                if (jpgName !in existing) {
                    val track = db.track().forDrive(d.id)
                    val bmp = try {
                        Report.render(ctx, d, v, track, MapKind.PALE, showAddress = true)
                    } catch (e: MapUnavailableException) {
                        // 地図が取れないときは何度か待ってやり直し、それでもだめなら地図なしで作る
                        if (runAttemptCount < 3) return fail(prefs, "走行レポートの地図を取れませんでした。あとで再送します")
                        Report.render(ctx, d, v, track, MapKind.NONE, showAddress = true)
                    }
                    val f = File(work, jpgName)
                    f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    bmp.recycle()
                    put(f, Exporter.MIME_JPG)
                    existing += jpgName
                    f.delete()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: OneDriveAuthException) {
                // サインインし直すまで直らないので、再試行せず未送信に残す
                prefs.setAutoExportError("OneDrive のサインインが切れました。設定で OneDrive に接続し直してください")
                return Result.failure()
            } catch (e: Exception) {
                return fail(
                    prefs,
                    when {
                        !oneDrive -> "保存先フォルダに書き出せませんでした。あとで再送します"
                        e is OneDriveHttpException && e.status == 507 -> "OneDrive の空き容量が足りません。空きを作ると、あとで再送します"
                        e is OneDriveHttpException -> "OneDrive に書き出せませんでした(${e.status})。あとで再送します"
                        else -> "OneDrive に書き出せませんでした。あとで再送します"
                    },
                )
            }
            // 手動エクスポートの「未エクスポートの記録だけ」で二重に出さないよう印を付ける
            db.drives().markAutoExported(id, System.currentTimeMillis())
            prefs.updatePending { it - id }
        }
        prefs.setAutoExportError(null)
        return Result.success()
    }

    private fun fail(prefs: Prefs, msg: String): Result {
        prefs.setAutoExportError(msg)
        return Result.retry()
    }

    private fun childNames(tree: Uri): MutableSet<String> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val names = mutableSetOf<String>()
        applicationContext.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { c -> while (c.moveToNext()) c.getString(0)?.let { names += it } }
            ?: throw IllegalStateException("query failed")
        return names
    }

    private fun copyTo(parent: Uri, file: File, mime: String) {
        val cr = applicationContext.contentResolver
        val doc = DocumentsContract.createDocument(cr, parent, mime, file.name) ?: throw IllegalStateException("createDocument failed")
        try {
            (cr.openOutputStream(doc, "w") ?: throw IllegalStateException("openOutputStream failed")).use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
        } catch (e: Exception) {
            // 書きかけのファイルを残さない(残すと次回「もうある」と判断してしまう)
            runCatching { DocumentsContract.deleteDocument(cr, doc) }
            throw e
        }
    }
}
