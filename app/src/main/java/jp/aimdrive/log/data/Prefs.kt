package jp.aimdrive.log.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** アプリ設定(テイスト・道路・表示中の車両など)。 */
data class AppSettings(
    /** real / pop / modern / fancy / none */
    val theme: String = "pop",
    /** left / right */
    val roadDir: String = "left",
    val roadShown: Boolean = true,
    /** 道路の位置(%)と傾き(度)の調整値 */
    val roadY: Float = 0f,
    val roadTilt: Float = 0f,
    val vehicleId: Long = 0,
    /** 運行終了記録の保存後に、運行記録の CSV と走行レポートを保存先フォルダへ自動で書き出す */
    val autoExport: Boolean = false,
    /** 自動エクスポートの出力先。folder(端末のフォルダ選択で選んだフォルダ)/ onedrive */
    val exportDest: String = "folder",
    /** 自動エクスポートの保存先フォルダ(端末のフォルダ選択で選んだ tree URI)。null は未設定。 */
    val exportFolderUri: String? = null,
    /** 保存先フォルダの表示名 */
    val exportFolderName: String? = null,
    /** 給油・交換の目安(距離・期間)。初期値は標準値。 */
    val serviceLimits: Map<ServiceKind, ServiceLimit> = ServiceGuide.standards,
)

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = state.asStateFlow()

    private fun read() = AppSettings(
        theme = sp.getString("theme", "pop") ?: "pop",
        roadDir = sp.getString("roadDir", "left") ?: "left",
        roadShown = sp.getBoolean("roadShown", true),
        roadY = sp.getFloat("roadY", 0f),
        roadTilt = sp.getFloat("roadTilt", 0f),
        vehicleId = sp.getLong("vehicleId", 0),
        autoExport = sp.getBoolean("autoExport", false),
        exportDest = sp.getString("exportDest", "folder") ?: "folder",
        exportFolderUri = sp.getString("exportFolderUri", null),
        exportFolderName = sp.getString("exportFolderName", null),
        serviceLimits = ServiceKind.entries.associateWith { k ->
            ServiceLimit(sp.getInt("guide_${k.name}_km", k.standard.km), sp.getInt("guide_${k.name}_months", k.standard.months))
        },
    )

    fun update(f: (AppSettings) -> AppSettings) {
        val n = f(state.value)
        sp.edit()
            .putString("theme", n.theme)
            .putString("roadDir", n.roadDir)
            .putBoolean("roadShown", n.roadShown)
            .putFloat("roadY", n.roadY)
            .putFloat("roadTilt", n.roadTilt)
            .putLong("vehicleId", n.vehicleId)
            .putBoolean("autoExport", n.autoExport)
            .putString("exportDest", n.exportDest)
            .putString("exportFolderUri", n.exportFolderUri)
            .putString("exportFolderName", n.exportFolderName)
            .apply {
                n.serviceLimits.forEach { (k, l) ->
                    putInt("guide_${k.name}_km", l.km)
                    putInt("guide_${k.name}_months", l.months)
                }
            }
            .apply()
        state.value = n
    }

    // ---------- 自動エクスポートの未送信 ----------
    private val pendingState = MutableStateFlow(readPending())
    /** まだ保存先フォルダへ書き出せていない運行の ID */
    val autoExportPending: StateFlow<Set<Long>> = pendingState.asStateFlow()

    private fun readPending(): Set<Long> =
        sp.getStringSet("autoExportPending", emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()

    @Synchronized
    fun updatePending(f: (Set<Long>) -> Set<Long>) {
        val n = f(readPending())
        // getStringSet が返す Set は書き換えてはいけないので、新しい Set を渡す
        sp.edit().putStringSet("autoExportPending", n.map { it.toString() }.toHashSet()).commit()
        pendingState.value = n
    }

    private val errorState = MutableStateFlow(sp.getString("autoExportError", null))
    /** 自動エクスポートで最後に起きた問題(設定画面に出す)。null は問題なし。 */
    val autoExportError: StateFlow<String?> = errorState.asStateFlow()

    fun setAutoExportError(msg: String?) {
        if (errorState.value == msg) return
        sp.edit().putString("autoExportError", msg).apply()
        errorState.value = msg
    }

    companion object {
        @Volatile private var instance: Prefs? = null
        fun get(context: Context): Prefs = instance ?: synchronized(this) {
            instance ?: Prefs(context.applicationContext).also { instance = it }
        }
    }
}
