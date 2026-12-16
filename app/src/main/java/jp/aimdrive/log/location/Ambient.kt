package jp.aimdrive.log.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.os.Build
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume

/** 天気。key は背景素材の名前(sunny など)、label は記録に残す文字(晴 など)。 */
data class Weather(val key: String, val label: String, val tempC: Int?)

object WeatherKinds {
    val all = listOf(
        "sunny" to "晴", "partly" to "晴時々曇", "cloudy" to "曇", "rain" to "雨",
        "snow" to "雪", "thunder" to "雷", "fog" to "霧", "wind" to "強風",
    )
    fun keyOf(label: String): String = all.firstOrNull { it.second == label }?.first ?: "sunny"
}

object Ambient {
    /** 現在地を1回取得する。権限がないときや取れないときは null。 */
    @SuppressLint("MissingPermission")
    suspend fun currentLocation(context: Context, timeoutMs: Long = 15000): Location? {
        if (!Permissions.hasLocation(context)) return null
        val client = LocationServices.getFusedLocationProviderClient(context)
        val fresh = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Location?> { cont ->
                val cts = CancellationTokenSource()
                client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                    .addOnSuccessListener { cont.resume(it) }
                    .addOnFailureListener { cont.resume(null) }
                cont.invokeOnCancellation { cts.cancel() }
            }
        }
        if (fresh != null) return fresh
        return suspendCancellableCoroutine { cont ->
            client.lastLocation.addOnSuccessListener { cont.resume(it) }.addOnFailureListener { cont.resume(null) }
        }
    }

    /** 住所(APIキー不要の Android 標準 Geocoder)。取れないときは空文字。 */
    suspend fun address(context: Context, lat: Double, lon: Double): String = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext ""
        val geocoder = Geocoder(context, Locale.JAPAN)
        val list = try {
            if (Build.VERSION.SDK_INT >= 33) {
                withTimeoutOrNull(10000) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<android.location.Address>) = cont.resume(addresses)
                            override fun onError(errorMessage: String?) = cont.resume(emptyList())
                        })
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(lat, lon, 1)
            }
        } catch (e: Exception) {
            null
        }
        val a = list?.firstOrNull() ?: return@withContext ""
        cleanAddress(a.getAddressLine(0) ?: "")
    }

    /** 「日本、〒100-0005 東京都千代田区丸の内１丁目９」→「東京都千代田区丸の内1丁目9」 */
    fun cleanAddress(raw: String): String {
        var s = raw.trim()
        s = s.removePrefix("日本、").removePrefix("日本,").removePrefix("日本 ").trim()
        s = s.replace(Regex("^〒\\d{3}-?\\d{4}\\s*"), "")
        s = String(s.map { c -> if (c in '０'..'９') '0' + (c - '０') else c }.toCharArray())
        return s.trim()
    }

    /** Open-Meteo(APIキー不要)で現在の天気と気温を取る。 */
    suspend fun weather(lat: Double, lon: Double): Weather? = withContext(Dispatchers.IO) {
        try {
            val url = URL(
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code,wind_speed_10m&wind_speed_unit=ms&timezone=auto"
                    .format(Locale.US, lat, lon)
            )
            val con = url.openConnection() as HttpURLConnection
            con.connectTimeout = 8000
            con.readTimeout = 8000
            con.setRequestProperty("User-Agent", "AimDriveLog/1.0 (Android)")
            val body = con.inputStream.bufferedReader().use { it.readText() }
            val cur = JSONObject(body).getJSONObject("current")
            val code = cur.optInt("weather_code", 0)
            val wind = cur.optDouble("wind_speed_10m", 0.0)
            val temp = cur.optDouble("temperature_2m", Double.NaN)
            val key = weatherKey(code, wind)
            Weather(key, WeatherKinds.all.first { it.first == key }.second, if (temp.isNaN()) null else Math.round(temp).toInt())
        } catch (e: Exception) {
            null
        }
    }

    /** WMO の天気コード → 背景素材の天気 */
    fun weatherKey(code: Int, windMs: Double): String {
        val precip = code in 51..67 || code in 71..77 || code in 80..86 || code >= 95
        if (!precip && windMs >= 10.0) return "wind"
        return when (code) {
            0, 1 -> "sunny"
            2 -> "partly"
            3 -> "cloudy"
            45, 48 -> "fog"
            in 51..67, in 80..82 -> "rain"
            in 71..77, 85, 86 -> "snow"
            in 95..99 -> "thunder"
            else -> "cloudy"
        }
    }
}

object Prefectures {
    val list = listOf(
        "01_hokkaido" to "北海道", "02_aomori" to "青森県", "03_iwate" to "岩手県", "04_miyagi" to "宮城県",
        "05_akita" to "秋田県", "06_yamagata" to "山形県", "07_fukushima" to "福島県", "08_ibaraki" to "茨城県",
        "09_tochigi" to "栃木県", "10_gunma" to "群馬県", "11_saitama" to "埼玉県", "12_chiba" to "千葉県",
        "13_tokyo" to "東京都", "14_kanagawa" to "神奈川県", "15_niigata" to "新潟県", "16_toyama" to "富山県",
        "17_ishikawa" to "石川県", "18_fukui" to "福井県", "19_yamanashi" to "山梨県", "20_nagano" to "長野県",
        "21_gifu" to "岐阜県", "22_shizuoka" to "静岡県", "23_aichi" to "愛知県", "24_mie" to "三重県",
        "25_shiga" to "滋賀県", "26_kyoto" to "京都府", "27_osaka" to "大阪府", "28_hyogo" to "兵庫県",
        "29_nara" to "奈良県", "30_wakayama" to "和歌山県", "31_tottori" to "鳥取県", "32_shimane" to "島根県",
        "33_okayama" to "岡山県", "34_hiroshima" to "広島県", "35_yamaguchi" to "山口県", "36_tokushima" to "徳島県",
        "37_kagawa" to "香川県", "38_ehime" to "愛媛県", "39_kochi" to "高知県", "40_fukuoka" to "福岡県",
        "41_saga" to "佐賀県", "42_nagasaki" to "長崎県", "43_kumamoto" to "熊本県", "44_oita" to "大分県",
        "45_miyazaki" to "宮崎県", "46_kagoshima" to "鹿児島県", "47_okinawa" to "沖縄県",
    )

    /** 住所の先頭の都道府県名から背景素材のコードを返す。見つからなければ "none"。 */
    fun codeOf(address: String): String =
        list.firstOrNull { address.startsWith(it.second) }?.first ?: "none"
}
