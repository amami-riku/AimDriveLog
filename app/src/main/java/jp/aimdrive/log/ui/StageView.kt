package jp.aimdrive.log.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.webkit.WebViewCompat
import kotlinx.coroutines.delay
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

    /**
     * 端末の時計とタイムゾーンから時間帯を決める(朝5-10時・昼10-16時・夕16-19時・夜19-5時)。
     * WebView の中の JS の時計は端末によってタイムゾーンを正しく拾わないことがあるので、アプリ側で決めて渡す。
     */
    fun timeOfDay(hour: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)): String = when (hour) {
        in 5..9 -> "morning"
        in 10..15 -> "noon"
        in 16..18 -> "evening"
        else -> "night"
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
    // 背景を表示できないときの原因(画面に小さく出す)
    var problems by remember { mutableStateOf(listOf<String>()) }
    fun problem(m: String) { if (m !in problems) problems = (problems + m).takeLast(4) }
    val real = remember { StageAssets.realPhotoCounts(context) }
    val webView = remember {
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .addPathHandler("/vehicles/", WebViewAssetLoader.InternalStoragePathHandler(context, StageAssets.vehicleDir(context)))
            .build()
        WebView(context).apply {
            // 大きさを親いっぱいにする。WRAP_CONTENT のままだと、WebView はページの高さを
            // 中身の高さ(すべて絶対配置なので 0)として扱い、背景が高さ 0 で描かれて真っ暗になる。
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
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
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) problem("ページを読み込めません: ${error.description}")
                }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                    problem("読み込みエラー ${errorResponse.statusCode}: ${request.url.path}")
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    problem("背景の表示処理が止まりました。アプリを開き直してください")
                    return true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                    if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) problem("JS: ${m.message()} (${m.lineNumber()})")
                    return true
                }
            }
            val main = Handler(Looper.getMainLooper())
            addJavascriptInterface(object {
                @JavascriptInterface fun onSwipe(dir: String) { main.post { swipe(if (dir == "left") 1 else -1) } }
                @JavascriptInterface fun onReady() { main.post { ready = true } }
                @JavascriptInterface fun onError(msg: String) { main.post { problem(msg) } }
            }, "AimStage")
            loadUrl("${StageAssets.HOST}/assets/web/stage.html")
        }
    }
    LaunchedEffect(Unit) {
        delay(8000)
        if (!ready) {
            val ver = WebViewCompat.getCurrentWebViewPackage(context)?.versionName ?: "不明"
            problem("背景の準備ができません(WebView $ver)")
        }
    }
    Box(modifier) {
        AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
        if (problems.isNotEmpty()) {
            Text(
                problems.joinToString("\n"), color = ComposeColor.White, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.Center).padding(12.dp)
                    .background(ComposeColor(0xCCB3261E), RoundedCornerShape(8.dp)).padding(8.dp)
                    .clickable { problems = emptyList() },
            )
        }
    }
    // 時間帯は30秒ごとに見直し、変わったときだけ背景に知らせる
    var timeOfDay by remember { mutableStateOf(StageAssets.timeOfDay()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            timeOfDay = StageAssets.timeOfDay()
        }
    }
    LaunchedEffect(state, ready, timeOfDay) {
        if (!ready) return@LaunchedEffect
        val o = JSONObject().apply {
            put("theme", state.theme)
            put("time", timeOfDay)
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
