package jp.aimdrive.log.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.File

/** 背景の表示に渡す値。 */
data class StageState(
    val theme: String,
    val wx: String,
    val pref: String,
    val dir: String,
    val roadShown: Boolean,
    val running: Boolean,
    val roadY: Float,
    val roadTilt: Float,
    val adjusting: Boolean,
    val loc: String,
    val temp: Int?,
    val carUrl: String,
)

object StageAssets {
    const val HOST = "https://appassets.androidplatform.net"

    /** pref/real/ にある写真の枚数(県コード→枚数)。表示のたびにこの中からランダムに1枚。 */
    fun realPhotoCounts(context: Context): Map<String, Int> {
        val files = context.assets.list("web/pref/real")?.toList() ?: emptyList()
        return files.mapNotNull { Regex("^(\\d{2}_[a-z]+)_\\d{2}\\.webp$").find(it)?.groupValues?.get(1) }
            .groupingBy { it }.eachCount()
    }

    fun vehicleImageUrl(file: String?): String =
        if (file == null) "car.webp" else "$HOST/vehicles/$file"

    fun vehicleDir(context: Context) = File(context.filesDir, "vehicles").apply { mkdirs() }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun StageView(state: StageState, onSwipe: (Int) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val swipe by rememberUpdatedState(onSwipe)
    var ready by remember { mutableStateOf(false) }
    val real = remember { StageAssets.realPhotoCounts(context) }
    val webView = remember {
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .addPathHandler("/vehicles/", WebViewAssetLoader.InternalStoragePathHandler(context, StageAssets.vehicleDir(context)))
            .build()
        WebView(context).apply {
            setBackgroundColor(Color.parseColor("#111111"))
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.mediaPlaybackRequiresUserGesture = true
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(request.url)
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            }
            val main = Handler(Looper.getMainLooper())
            addJavascriptInterface(object {
                @JavascriptInterface fun onSwipe(dir: String) { main.post { swipe(if (dir == "left") 1 else -1) } }
                @JavascriptInterface fun onReady() { main.post { ready = true } }
            }, "AimStage")
            loadUrl("${StageAssets.HOST}/assets/web/stage.html")
        }
    }
    AndroidView(factory = { webView }, modifier = modifier)
    LaunchedEffect(state, ready) {
        if (!ready) return@LaunchedEffect
        val o = JSONObject().apply {
            put("theme", state.theme)
            put("wx", state.wx)
            put("pref", state.pref)
            put("dir", state.dir)
            put("road", if (state.roadShown) "show" else "hide")
            put("running", state.running)
            put("ry", state.roadY.toDouble())
            put("rr", state.roadTilt.toDouble())
            put("adj", state.adjusting)
            put("loc", state.loc)
            put("temp", state.temp ?: JSONObject.NULL)
            put("car", state.carUrl)
            put("real", JSONObject(real as Map<*, *>))
        }
        webView.evaluateJavascript("window.stage&&stage.set($o)", null)
    }
}
