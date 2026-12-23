package jp.aimdrive.log.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jp.aimdrive.log.data.MAX_ODO
import jp.aimdrive.log.data.ServiceGuide
import jp.aimdrive.log.data.ServiceKind
import jp.aimdrive.log.data.ServiceLimit
import jp.aimdrive.log.data.ServiceStatus

/** 目安に達したときの色 */
private val DueOrange = Color(0xFFFF8A00)

private fun mark(name: String, path: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(path), pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.Black)).build()

/** 項目のマーク(24×24、穴は EvenOdd で抜く) */
private val marks: Map<ServiceKind, ImageVector> by lazy {
    mapOf(
        ServiceKind.FUEL to mark("Fuel", "M19.77,7.23l0.01,-0.01 -3.72,-3.72L15,4.56l2.11,2.11c-0.94,0.36 -1.61,1.26 -1.61,2.33 0,1.38 1.12,2.5 2.5,2.5 0.36,0 0.69,-0.08 1,-0.21v7.21c0,0.55 -0.45,1 -1,1s-1,-0.45 -1,-1V14c0,-1.1 -0.9,-2 -2,-2h-1V5c0,-1.1 -0.9,-2 -2,-2H6c-1.1,0 -2,0.9 -2,2v16h10v-7.5h1.5v5c0,1.38 1.12,2.5 2.5,2.5s2.5,-1.12 2.5,-2.5V9c0,-0.69 -0.28,-1.32 -0.73,-1.77zM12,10H6V5h6v5zM18,10c-0.55,0 -1,-0.45 -1,-1s0.45,-1 1,-1 1,0.45 1,1 -0.45,1 -1,1z"),
        ServiceKind.OIL to mark("Oil", "M7,6h5v1.6h-1.6v1.4h4.6l5.2,-2.6 0.8,1.5 -5.8,9.1h-10.2v-3.4l-3.6,-1.4v-4.2h3.6zM3,9.6v1.5l2,0.8v-2.3zM21.3,11.4c0.9,1.3 1.5,2.1 1.5,3a1.5,1.5 0,0 1,-3 0c0,-0.9 0.6,-1.7 1.5,-3z"),
        ServiceKind.TIRE to mark("Tire", "M12,2a10,10 0,1 0,0 20a10,10 0,1 0,0 -20zM12,6a6,6 0,1 1,0 12a6,6 0,1 1,0 -12zM12,7.4a4.6,4.6 0,1 0,0 9.2a4.6,4.6 0,1 0,0 -9.2zM12,10.6a1.4,1.4 0,1 1,0 2.8a1.4,1.4 0,1 1,0 -2.8z"),
        ServiceKind.BATTERY to mark("Battery", "M4,4h4v2h8v-2h4v2h2v14h-20v-14h2zM5,11.2v1.6h5v-1.6zM15.7,9.5v1.7h-1.7v1.6h1.7v1.7h1.6v-1.7h1.7v-1.6h-1.7v-1.7z"),
    )
}

/** ガソリン・オイル・タイヤ・バッテリーのアイコン。ふだんは黒、目安に達したらオレンジ。タップで内訳を出す。 */
@Composable
fun ServiceIcons(vm: MainViewModel, iconSize: Dp, modifier: Modifier = Modifier) {
    val list by vm.service.collectAsState()
    var open by remember { mutableStateOf(false) }
    Row(
        modifier.clickable(onClickLabel = "給油・交換の目安を見る") { open = true }.padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(iconSize * 0.25f),
    ) {
        ServiceKind.entries.forEach { k ->
            val due = list.firstOrNull { it.kind == k }?.due == true
            Icon(
                marks.getValue(k), contentDescription = k.label + if (due) "(目安に達しました)" else "",
                tint = if (due) DueOrange else Color.Black, modifier = Modifier.size(iconSize),
            )
        }
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("給油・交換の目安") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    list.forEach { st ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(marks.getValue(st.kind), null, tint = if (st.due) DueOrange else Muted, modifier = Modifier.size(28.dp))
                            Column {
                                Text(st.kind.label + if (st.due) "  目安に達しました" else "", color = if (st.due) DueOrange else Color.White, fontWeight = FontWeight.Bold)
                                Text(describe(st), color = Ink, fontSize = 13.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ open = false }) { Text("閉じる") } },
            dismissButton = { TextButton({ open = false; vm.show(Sheet.Settings) }) { Text("目安を変更") } },
        )
    }
}

private fun describe(st: ServiceStatus): String {
    val last = st.last ?: return "まだ記録がありません"
    val km = (st.km?.let { Fmt.odo(it) } ?: "-") + (if (st.limit.km > 0) " / ${Fmt.odo(st.limit.km)}" else "") + " km"
    val months = if (st.kind.usesMonths) "\n期間 ${st.months}" + (if (st.limit.months > 0) " / ${st.limit.months}" else "") + " か月" else ""
    return "前回 ${Fmt.date(last.date)}\n走行 $km$months"
}

/** 設定画面: 目安の距離・期間 */
@Composable
fun ServiceGuideSettings(vm: MainViewModel) {
    val s by vm.settings.collectAsState()
    fun set(k: ServiceKind, l: ServiceLimit) = vm.updateSettings { it.copy(serviceLimits = it.serviceLimits + (k to l)) }
    Column(
        Modifier.fillMaxWidth().background(Color(0x0DFFFFFF), RoundedCornerShape(10.dp))
            .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(10.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("給油・交換の目安", color = Color.White)
        Text("前回の記録から、距離か期間のどちらかが目安に達すると、メイン画面のアイコンがオレンジ色になります。空欄の条件では知らせません", color = Muted, fontSize = 11.sp)
        ServiceKind.entries.forEach { k ->
            val l = s.serviceLimits[k] ?: k.standard
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(marks.getValue(k), null, tint = Ink, modifier = Modifier.size(24.dp))
                Text(k.label, color = Color.White, fontSize = 13.sp, modifier = Modifier.width(72.dp))
                NumberIn("距離(km)", l.km, MAX_ODO, Modifier.weight(1f)) { set(k, l.copy(km = it)) }
                if (k.usesMonths) NumberIn("期間(か月)", l.months, 999, Modifier.weight(1f)) { set(k, l.copy(months = it)) }
            }
        }
        PillButton("標準値を入れる", BtnKind.Ng, Modifier.fillMaxWidth()) {
            vm.updateSettings { it.copy(serviceLimits = ServiceGuide.standards) }
            vm.toast("標準の距離・期間を入れました")
        }
    }
}

/** 0 を空欄で表す整数の入力欄。入力するとすぐに反映する。 */
@Composable
private fun NumberIn(label: String, value: Int, max: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    TextIn(
        label, if (value == 0) "" else value.toString(),
        { t -> onChange((t.filter { it in '0'..'9' }.take(9).toIntOrNull() ?: 0).coerceAtMost(max)) },
        modifier, keyboard = KeyboardType.Number,
    )
}
