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
            .apply()
        state.value = n
    }

    companion object {
        @Volatile private var instance: Prefs? = null
        fun get(context: Context): Prefs = instance ?: synchronized(this) {
            instance ?: Prefs(context.applicationContext).also { instance = it }
        }
    }
}
