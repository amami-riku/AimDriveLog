package jp.aimdrive.log.ui

import android.graphics.BitmapFactory
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

val Ink = Color(0xFFE9EDF2)
val Muted = Color(0xFF9AA3AD)
val Panel = Color(0xFF12161E)
val Green = Color(0xFF2FD16B)
val Blue = Color(0xFF3D8BFF)
val Yellow = Color(0xFFFFD166)

private val bitmapCache = HashMap<String, ImageBitmap>()

/** assets/web/ の画像(ボタンなど)を読む。 */
@Composable
fun assetBitmap(path: String): ImageBitmap? {
    val ctx = LocalContext.current
    return remember(path) {
        bitmapCache[path] ?: runCatching {
            ctx.assets.open("web/$path").use { BitmapFactory.decodeStream(it) }.asImageBitmap()
        }.getOrNull()?.also { bitmapCache[path] = it }
    }
}

@Composable
fun AssetImage(path: String, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Fit) {
    val bm = assetBitmap(path) ?: return
    Image(bm, contentDescription = null, modifier = modifier, contentScale = contentScale)
}

/** 画面イメージの丸いボタン(画像)。 */
@Composable
fun ImageButton(path: String, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, onClickLabel = label, onClick = onClick)
    ) {
        AssetImage(path, Modifier.fillMaxSize())
    }
}

/** 黒い縁取りの小さなボタン(画面イメージの「‹ メインへ」など)。 */
@Composable
fun SmallButton(text: String, modifier: Modifier = Modifier, padding: Dp = 14.dp, onClick: () -> Unit) {
    Box(
        modifier
            .background(Color(0xFF2C2D30), RoundedCornerShape(12.dp))
            .border(1.dp, Color(0x29FFFFFF), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = padding),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color(0xFFF5F5F5), fontSize = 13.sp, maxLines = 1) }
}

enum class BtnKind { Ok, End, Ng, Danger }

@Composable
fun PillButton(text: String, kind: BtnKind, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val (bg, fg) = when (kind) {
        BtnKind.Ok -> Green to Color(0xFF0B2414)
        BtnKind.End -> Blue to Color(0xFF06172F)
        BtnKind.Ng -> Color(0x1FFFFFFF) to Color.White
        BtnKind.Danger -> Color(0x33FF6B5B) to Color(0xFFFFB4A8)
    }
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.4f)
            .background(bg, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 46.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fg, fontWeight = FontWeight.Bold, fontSize = 15.sp, textAlign = TextAlign.Center) }
}

@Composable
fun SheetHeader(title: String, back: String? = null, action: String? = null, onAction: (() -> Unit)? = null, onBack: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null && onBack != null) {
            SmallButton(back, onClick = onBack)
            Spacer(Modifier.width(12.dp))
        }
        Text(title, color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            Spacer(Modifier.width(12.dp))
            SmallButton(action, onClick = onAction)
        }
    }
}

@Composable
fun FieldLabel(text: String, note: String? = null) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(text, color = Ink, fontSize = 12.sp)
        if (note != null) {
            Spacer(Modifier.width(6.dp))
            Text(note, color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
fun TextIn(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
    readOnly: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
) {
    Column(modifier.fillMaxWidth()) {
        FieldLabel(label, note)
        Spacer(Modifier.height(3.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            readOnly = readOnly,
            singleLine = singleLine,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            modifier = Modifier.fillMaxWidth().alpha(if (readOnly) 0.65f else 1f),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0x88FFFFFF), unfocusedBorderColor = Color(0x40FFFFFF),
                focusedContainerColor = Color(0x14FFFFFF), unfocusedContainerColor = Color(0x14FFFFFF),
                cursorColor = Color.White,
            ),
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
        )
    }
}

/** 選択肢を横に並べたボタン(画面イメージの seg)。 */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(9.dp)),
    ) {
        options.forEach { (v, t) ->
            val on = v == selected
            Box(
                Modifier.weight(1f)
                    .background(if (on) Ink else Color.Transparent, RoundedCornerShape(8.dp))
                    .clickable { onSelect(v) }
                    .heightIn(min = 42.dp),
                contentAlignment = Alignment.Center,
            ) { Text(t, color = if (on) Color(0xFF111111) else Ink, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal) }
        }
    }
}

/** ドラムの数字が変わるたびに小さく振動させるか(アプリ設定) */
val LocalDrumHaptic = staticCompositionLocalOf { true }

/** ドラムの1段の高さ。指をこれだけ動かすと数字が1つ変わる */
private val DrumStep = 24.dp

/** ドラッグ量 acc(px)を、変わる段数(上へ動かすと +)と残りの量に分ける。 */
fun drumSteps(acc: Float, stepPx: Float): Pair<Int, Float> {
    val n = -(acc / stepPx).toInt()
    return n to acc + n * stepPx
}

/**
 * ドラム。上下のスワイプで数字を変える(タップでは変わらない)。
 * 上へスワイプすると next、下へスワイプすると prev の側へ進む。その先がないときは prev・next を空にする。
 * 繰り上がり・繰り下がりは onStep 側で値をまとめて動かすことで表す。
 */
@Composable
fun Drum(
    value: String,
    prev: String,
    next: String,
    onStep: (Int) -> Unit,
    width: Dp = 48.dp,
    label: String? = null,
) {
    val stepPx = with(LocalDensity.current) { DrumStep.toPx() }
    var acc by remember { mutableFloatStateOf(0f) }
    val view = LocalView.current
    // ドラッグの処理は最初の1回だけ作られるので、いつも最新の値を見るようにする
    val haptic by rememberUpdatedState(LocalDrumHaptic.current)
    val step by rememberUpdatedState(onStep)
    val hasPrev by rememberUpdatedState(prev.isNotEmpty())
    val hasNext by rememberUpdatedState(next.isNotEmpty())
    var dragging by remember { mutableStateOf(false) }
    // 数字を動かした回数と、画面に反映し終えた回数。反映前に次を動かすと古い値から計算してしまうので、反映を待つ
    var sent by remember { mutableIntStateOf(0) }
    var shown by remember { mutableIntStateOf(0) }

    /** たまったドラッグ量の分だけ数字を動かす */
    fun settle() {
        if (sent != shown) return
        // 端まで来たら、それ以上は動かさない
        if (if (acc > 0) !hasPrev else !hasNext) acc = 0f
        val (n, rest) = drumSteps(acc, stepPx)
        acc = if (dragging) rest else 0f
        if (n != 0) {
            sent++
            step(n)
            if (haptic) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }
    LaunchedEffect(sent) { shown = sent; settle() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.width(width).height(66.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0x14FFFFFF))
                .border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(8.dp))
                .pointerInput(stepPx) {
                    detectVerticalDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = { dragging = false; settle() },
                        onDragCancel = { dragging = false; settle() },
                    ) { change, dy ->
                        change.consume()
                        acc += dy
                        settle()
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.fillMaxWidth().height(30.dp).background(Color(0x0FFFFFFF)))
            // 数字は指の動きに合わせて動く
            Box(Modifier.fillMaxSize().graphicsLayer { translationY = acc }, contentAlignment = Alignment.Center) {
                Text(prev, color = Color(0x66FFFFFF), fontSize = 12.sp, maxLines = 1, modifier = Modifier.offset(y = -DrumStep))
                Text(value, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(next, color = Color(0x66FFFFFF), fontSize = 12.sp, maxLines = 1, modifier = Modifier.offset(y = DrumStep))
            }
        }
        if (label != null) {
            Spacer(Modifier.width(3.dp))
            Text(label, color = Ink, fontSize = 13.sp)
        }
    }
}

/** 日時のドラム(年・月・日・時・分)。 */
@Composable
fun DateTimeDrums(millis: Long, onChange: (Long) -> Unit, withTime: Boolean = true) {
    fun shifted(field: Int, n: Int): Calendar = Calendar.getInstance().apply { timeInMillis = millis; add(field, n) }
    val c = Calendar.getInstance().apply { timeInMillis = millis }
    val fields = buildList {
        add(Triple(Calendar.YEAR, "年", 62.dp))
        add(Triple(Calendar.MONTH, "月", 44.dp))
        add(Triple(Calendar.DAY_OF_MONTH, "日", 44.dp))
        if (withTime) {
            add(Triple(Calendar.HOUR_OF_DAY, "時", 44.dp))
            add(Triple(Calendar.MINUTE, "分", 44.dp))
        }
    }
    fun show(cal: Calendar, f: Int): String = when (f) {
        Calendar.MONTH -> (cal.get(f) + 1).toString()
        Calendar.HOUR_OF_DAY, Calendar.MINUTE -> "%02d".format(cal.get(f))
        else -> cal.get(f).toString()
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        fields.forEach { (f, lb, w) ->
            Drum(
                value = show(c, f), prev = show(shifted(f, -1), f), next = show(shifted(f, 1), f),
                onStep = { n -> onChange(shifted(f, n).timeInMillis) }, width = w, label = lb,
            )
        }
    }
}

/** ODO を p の位で n 段動かす。0〜999,999 を超える分は動かさない。 */
fun odoStep(odo: Int, p: Int, n: Int): Int {
    val k = n.coerceIn(-(odo / p), (jp.aimdrive.log.data.MAX_ODO - odo) / p)
    return odo + k * p
}

/** ODO のドラム(6桁・1桁ずつ、繰り上がりあり、0〜999,999)。 */
@Composable
fun OdoDrums(odo: Int, onChange: (Int) -> Unit) {
    fun pow(k: Int) = intArrayOf(1, 10, 100, 1000, 10000, 100000)[k]
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        for (k in 5 downTo 0) {
            val p = pow(k)
            fun ok(n: Int) = odo + n * p in 0..jp.aimdrive.log.data.MAX_ODO
            Drum(
                value = ((odo / p) % 10).toString(),
                prev = if (ok(-1)) (((odo - p) / p) % 10).toString() else "",
                next = if (ok(1)) (((odo + p) / p) % 10).toString() else "",
                onStep = { n -> onChange(odoStep(odo, p, n)) },
                width = 30.dp,
            )
            if (k == 3) Text(",", color = Ink.copy(alpha = .8f), fontSize = 15.sp)
        }
        Text("km", color = Ink.copy(alpha = .8f), fontSize = 15.sp)
    }
}

/** 気温のドラム(-40〜50℃) */
@Composable
fun TempDrum(temp: Int?, onChange: (Int) -> Unit) {
    val t = temp ?: 15
    Drum(
        value = if (temp == null) "--" else t.toString(),
        prev = if (t - 1 >= -40) (t - 1).toString() else "",
        next = if (t + 1 <= 50) (t + 1).toString() else "",
        onStep = { n -> onChange((t + n).coerceIn(-40, 50)) },
        width = 56.dp, label = "℃",
    )
}

object Fmt {
    private val loc = Locale.JAPAN
    fun date(t: Long): String = SimpleDateFormat("yyyy/MM/dd", loc).format(Date(t))
    fun dateTime(t: Long): String = SimpleDateFormat("yyyy/MM/dd HH:mm", loc).format(Date(t))
    fun time(t: Long): String = SimpleDateFormat("HH:mm", loc).format(Date(t))
    fun stamp(t: Long): String = SimpleDateFormat("yyyyMMdd-HHmm", loc).format(Date(t))
    fun dateWeek(t: Long): String {
        val wd = "日月火水木金土"[Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.DAY_OF_WEEK) - 1]
        return "${date(t)}($wd)"
    }
    fun odo(km: Int): String = "%,d".format(Locale.US, km)
    /** m を km の小数第1位までにする。メーターと同じく、0.1km に満たない分は切り捨てる。 */
    fun tripKm(meters: Double): String = "%,d.%d".format(Locale.US, (meters / 100).toLong() / 10, (meters / 100).toLong() % 10)
    fun elapsed(sec: Long): String = "%02d°%02d'%02d\"".format(sec / 3600, (sec / 60) % 60, sec % 60)
    fun minutes(min: Long): String = if (min >= 60) "${min / 60}時間${min % 60}分" else "${min}分"

    fun dayStart(t: Long): Long = Calendar.getInstance().apply {
        timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
