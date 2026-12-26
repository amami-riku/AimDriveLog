package jp.aimdrive.log.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import java.util.Locale
import jp.aimdrive.log.data.Drive
import jp.aimdrive.log.location.WeatherKinds
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** プルダウン */
@Composable
fun Choice(label: String, options: List<String>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier, note: String? = null) {
    var open by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        FieldLabel(label, note)
        Spacer(Modifier.height(3.dp))
        Box {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 46.dp)
                    .background(Color(0x14FFFFFF), RoundedCornerShape(8.dp))
                    .border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(8.dp))
                    .clickable { open = true }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) { Text(selected.ifEmpty { "未選択" } + "  ▾", color = if (selected.isEmpty()) Muted else Color.White, fontSize = 15.sp) }
            DropdownMenu(open, { open = false }) {
                options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { onSelect(o); open = false }) }
            }
        }
    }
}

/**
 * 運行開始記録・運行終了記録の入力画面(コントロール部に下から出る)。
 * editDriveId を渡すと、その運行の開始記録を編集する(鉛筆ボタン)。
 */
@Composable
fun DriveRecordForm(vm: MainViewModel, start: Boolean, editDriveId: Long?, thenFuel: Boolean = false) {
    var draft by remember { mutableStateOf<DriveDraft?>(null) }
    var editing by remember { mutableStateOf<Drive?>(null) }
    val running by vm.running.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(start, editDriveId) {
        if (editDriveId != null) {
            val d = vm.db.drives().get(editDriveId) ?: return@LaunchedEffect
            editing = d
            draft = DriveDraft(d.startAt, d.startLat, d.startLon, d.startAddress, d.startName, d.startWeather, d.startTemp, d.startOdo, loading = false)
        } else {
            val base = if (start) vm.startDraft() else vm.endDraft()
            draft = base
            draft = vm.fillLocation(base).let { filled ->
                // 取得中にユーザーが入力した値は残す
                val cur = draft ?: base
                filled.copy(at = cur.at, odo = cur.odo, name = cur.name.ifEmpty { filled.name })
            }
        }
    }
    val d = draft
    val w = if (start) "開始" else "終了"
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader("運行${w}記録" + if (editDriveId != null) "の編集" else "")
        if (thenFuel) Text("先に運行を終了します。続けて給油記録に進みます", color = Green, fontSize = 13.sp)
        if (d == null) {
            Text("読み込み中…", color = Muted)
            return@Column
        }
        FieldLabel("${w}日時", "初期値は運行${w}の時刻")
        DateTimeDrums(d.at, { draft = d.copy(at = it) })
        TextIn(
            "緯度経度(変更不可)",
            if (d.lat != null && d.lon != null) "%.5f, %.5f".format(Locale.US, d.lat, d.lon) else if (d.loading) "取得中…" else "取得できませんでした",
            {}, readOnly = true,
        )
        TextIn("住所", d.address, { v ->
            draft = d.copy(address = v)
        }, note = if (d.loading) "現在地から取得中…" else "現在地から自動取得")
        TextIn("名称", d.name, { draft = d.copy(name = it) }, note = "同じ住所で前回使った名称が初期値")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            Choice("天気", WeatherKinds.all.map { it.second }, d.weather, { draft = d.copy(weather = it) }, Modifier.weight(1f))
            Column {
                FieldLabel("気温")
                TempDrum(d.temp) { draft = d.copy(temp = it) }
            }
        }
        FieldLabel("ODO", if (start) "初期値は前回の終了ODO(なければ0)・最大999,999" else "初期値は開始ODO+走行した距離")
        OdoDrums(d.odo) { draft = d.copy(odo = it) }
        if (!start) {
            val r = running
            if (r != null) TextIn("運行時間", Fmt.minutes(((d.at - r.startAt) / 60000).coerceAtLeast(0)), {}, readOnly = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("キャンセル", BtnKind.Ng, Modifier.weight(1f)) { vm.show(null) }
            PillButton(if (editDriveId != null) "保存" else "運行$w", if (start) BtnKind.Ok else BtnKind.End, Modifier.weight(1f)) {
                val e = editing
                when {
                    e != null -> vm.updateDrive(
                        e.copy(
                            startAt = d.at, startAddress = d.address, startName = d.name, startWeather = d.weather,
                            startTemp = d.temp, startOdo = d.odo,
                        )
                    )
                    start -> vm.startDrive(d)
                    else -> scope.launch {
                        val r = running
                        if (r != null && d.odo < r.startOdo) vm.toast("終了ODOが開始ODOより小さくなっています")
                        else vm.endDrive(d, thenFuel)
                    }
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

// ---------- 運行履歴(カレンダー) ----------

/** 月は「年×12+月(0〜11)」の通し番号 ym で扱う */
fun monthLabel(ym: Int) = "${ym / 12}年${ym % 12 + 1}月"

/** その月の1日 0:00 */
fun monthStart(ym: Int): Long = Calendar.getInstance().apply { clear(); set(ym / 12, ym % 12, 1) }.timeInMillis

@Composable
fun CalendarPage(vm: MainViewModel, onBack: () -> Unit) {
    val vehicle by vm.vehicle.collectAsState()
    var ym by remember {
        val c = Calendar.getInstance()
        mutableIntStateOf(c.get(Calendar.YEAR) * 12 + c.get(Calendar.MONTH))
    }
    val y = ym / 12
    val m = ym % 12
    val drivesFlow = remember(vehicle?.id, ym) {
        vehicle?.let { vm.db.drives().observeRange(it.id, monthStart(ym), monthStart(ym + 1)) } ?: flowOf(emptyList())
    }
    val drives by drivesFlow.collectAsState(initial = emptyList())
    val days = drives.map { Calendar.getInstance().apply { timeInMillis = it.startAt }.get(Calendar.DAY_OF_MONTH) }.toSet()
    val today = Calendar.getInstance()

    Column(Modifier.fillMaxSize().padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SmallButton("◀", padding = 9.dp) { ym -= 12 }
            Spacer(Modifier.width(5.dp))
            Drum(monthLabel(ym), monthLabel(ym - 1), monthLabel(ym + 1), { ym += it }, width = 112.dp)
            Spacer(Modifier.width(5.dp))
            SmallButton("▶", padding = 9.dp) { ym += 12 }
            Spacer(Modifier.width(5.dp))
            // 表示中の月の運行履歴を一覧で見る
            SmallButton("一覧", padding = 10.dp) { vm.show(Sheet.MonthList(ym)) }
            Spacer(Modifier.weight(1f))
            SmallButton("メインへ ›", padding = 9.dp, onClick = onBack)
        }
        Spacer(Modifier.height(8.dp))
        val first = (Calendar.getInstance().apply { clear(); set(y, m, 1) }.get(Calendar.DAY_OF_WEEK) + 5) % 7 // 月曜始まり
        val nDays = Calendar.getInstance().apply { clear(); set(y, m, 1) }.getActualMaximum(Calendar.DAY_OF_MONTH)
        Row(Modifier.fillMaxWidth()) {
            "月火水木金土日".forEach { Text(it.toString(), color = Color.White.copy(alpha = .7f), fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) }
        }
        val cells = List(first) { 0 } + (1..nDays).toList()
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in 0 until 7) {
                    val day = week.getOrNull(i) ?: 0
                    Box(Modifier.weight(1f).aspectRatio(1.45f)) {
                        if (day > 0) {
                            val has = day in days
                            val isToday = today.get(Calendar.YEAR) == y && today.get(Calendar.MONTH) == m && today.get(Calendar.DAY_OF_MONTH) == day
                            val wd = (first + day - 1) % 7
                            Box(
                                Modifier.fillMaxSize()
                                    .background(if (has) Yellow.copy(alpha = .16f) else Color(0x0FFFFFFF), RoundedCornerShape(8.dp))
                                    .border(if (isToday) 2.dp else 1.5.dp, if (isToday) Color.White else if (has) Yellow else Color.Transparent, RoundedCornerShape(8.dp))
                                    .clickable(enabled = has) {
                                        vm.show(Sheet.DayList(Calendar.getInstance().apply { clear(); set(y, m, day) }.timeInMillis))
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    day.toString(), fontSize = 14.sp, fontWeight = if (has) FontWeight.Bold else FontWeight.Normal,
                                    color = when (wd) { 6 -> Color(0xFFFF9A9A); 5 -> Color(0xFF9AC4FF); else -> Color.White },
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("枠が黄色の日に運行履歴あり。右スワイプでメインに戻る", color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
    }
}

@Composable
fun DayListScreen(vm: MainViewModel, dayStart: Long) {
    val vehicle by vm.vehicle.collectAsState()
    val flow = remember(vehicle?.id, dayStart) {
        vehicle?.let { vm.db.drives().observeRange(it.id, dayStart, dayStart + 86_400_000L) } ?: flowOf(emptyList())
    }
    val list by flow.collectAsState(initial = emptyList())
    val c = Calendar.getInstance().apply { timeInMillis = dayStart }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SheetHeader("${c.get(Calendar.MONTH) + 1}月${c.get(Calendar.DAY_OF_MONTH)}日の運行履歴", "‹ 閉じる") { vm.show(null) }
        if (list.isEmpty()) Text("この日の運行履歴はありません", color = Muted)
        list.forEach { DriveRow(vm, it, Sheet.DayList(dayStart)) }
    }
}

/** 1か月分の運行履歴の一覧(新しい順。日付ごとに見出しを付ける) */
@Composable
fun MonthListScreen(vm: MainViewModel, ym: Int) {
    val vehicle by vm.vehicle.collectAsState()
    val flow = remember(vehicle?.id, ym) {
        vehicle?.let { vm.db.drives().observeRange(it.id, monthStart(ym), monthStart(ym + 1)) } ?: flowOf(emptyList())
    }
    val loaded by flow.collectAsState(initial = null)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SheetHeader("${monthLabel(ym)}の運行履歴", "‹ 閉じる") { vm.show(null) }
        val list = loaded ?: return@Column
        if (list.isEmpty()) {
            Text("この月の運行履歴はありません", color = Muted)
            return@Column
        }
        Text("${list.size}件・合計 ${Fmt.odo(list.sumOf { it.distanceKm ?: 0 })} km", color = Muted, fontSize = 12.sp)
        val byDay = list.sortedByDescending { it.startAt }.groupBy { Fmt.dayStart(it.startAt) }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            byDay.forEach { (day, drives) ->
                item(key = "day-$day") { Text(Fmt.dateWeek(day), color = Yellow, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                items(drives, key = { it.id }) { DriveRow(vm, it, Sheet.MonthList(ym)) }
            }
        }
    }
}

/** 運行履歴の1件(タップで編集、右に KML 共有とレポート)。here は編集やレポートから戻る一覧。 */
@Composable
private fun DriveRow(vm: MainViewModel, d: Drive, here: Sheet) {
    val vehicle by vm.vehicle.collectAsState()
    val scope = rememberCoroutineScope()
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(
            Modifier.weight(1f)
                .background(Color(0x12FFFFFF), RoundedCornerShape(10.dp))
                .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(10.dp))
                .clickable { vm.show(Sheet.EditDrive(d.id, here)) }
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${Fmt.time(d.startAt)}–${d.endAt?.let { Fmt.time(it) } ?: "運行中"}", color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(10.dp))
                Text(routeName(d), color = Color.White, modifier = Modifier.weight(1f), maxLines = 1)
                Text(d.distanceKm?.let { "$it km" } ?: "", color = Color.White)
            }
            Text("${vehicle?.name ?: ""}|タップで編集", color = Color.White.copy(alpha = .75f), fontSize = 12.sp)
        }
        if (!d.running) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SideAction("KML共有") { scope.launch { jp.aimdrive.log.export.Exporter.shareKmlOfDrive(vm, d) } }
                SideAction("レポート") { vm.show(Sheet.Report(d.id, here)) }
            }
        }
    }
}

@Composable
private fun SideAction(text: String, onClick: () -> Unit) {
    Box(
        Modifier.width(76.dp).heightIn(min = 40.dp)
            .background(Blue.copy(alpha = .22f), RoundedCornerShape(10.dp))
            .border(1.dp, Blue, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
}

fun routeName(d: Drive): String {
    val a = d.startName.ifEmpty { d.startAddress.take(12) }
    val b = d.endName.ifEmpty { d.endAddress.take(12) }
    return if (a.isEmpty() && b.isEmpty()) "" else "$a → $b"
}

/** 運行履歴の編集(開始・終了の両方) */
@Composable
fun DriveEditScreen(vm: MainViewModel, driveId: Long, back: Sheet?) {
    var d by remember { mutableStateOf<Drive?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(driveId) { d = vm.db.drives().get(driveId) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader("運行履歴の編集", "‹ 一覧") { vm.show(back) }
        val cur = d ?: run { Text("読み込み中…", color = Muted); return@Column }
        Text("運行開始", color = Green, fontWeight = FontWeight.Bold)
        DateTimeDrums(cur.startAt, { d = cur.copy(startAt = it) })
        TextIn("住所", cur.startAddress, { d = cur.copy(startAddress = it) })
        TextIn("名称", cur.startName, { d = cur.copy(startName = it) })
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            Choice("天気", WeatherKinds.all.map { it.second }, cur.startWeather, { d = cur.copy(startWeather = it) }, Modifier.weight(1f))
            Column { FieldLabel("気温"); TempDrum(cur.startTemp) { d = cur.copy(startTemp = it) } }
        }
        FieldLabel("開始ODO")
        OdoDrums(cur.startOdo) { d = cur.copy(startOdo = it) }
        if (cur.endAt != null) {
            Spacer(Modifier.height(6.dp))
            Text("運行終了", color = Blue, fontWeight = FontWeight.Bold)
            DateTimeDrums(cur.endAt, { d = cur.copy(endAt = it) })
            TextIn("住所", cur.endAddress, { d = cur.copy(endAddress = it) })
            TextIn("名称", cur.endName, { d = cur.copy(endName = it) })
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                Choice("天気", WeatherKinds.all.map { it.second }, cur.endWeather, { d = cur.copy(endWeather = it) }, Modifier.weight(1f))
                Column { FieldLabel("気温"); TempDrum(cur.endTemp) { d = cur.copy(endTemp = it) } }
            }
            FieldLabel("終了ODO")
            OdoDrums(cur.endOdo ?: cur.startOdo) { d = cur.copy(endOdo = it) }
            Text(
                "走行距離 ${cur.distanceKm ?: 0} km・運行時間 ${Fmt.minutes(cur.minutes ?: 0)}",
                color = Muted, fontSize = 13.sp,
            )
            PillButton("走行ルートをKMLで共有", BtnKind.Ng, Modifier.fillMaxWidth()) {
                scope.launch { jp.aimdrive.log.export.Exporter.shareKmlOfDrive(vm, cur) }
            }
            PillButton("走行レポート(JPG)を作る", BtnKind.Ng, Modifier.fillMaxWidth()) {
                vm.show(Sheet.Report(cur.id, Sheet.EditDrive(cur.id, back)))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("戻る", BtnKind.Ng, Modifier.weight(1f)) { vm.show(back) }
            PillButton("保存", BtnKind.Ok, Modifier.weight(1f)) {
                val e = cur.endOdo
                if (e != null && e < cur.startOdo) vm.toast("終了ODOが開始ODOより小さくなっています")
                else if (cur.endAt != null && cur.endAt < cur.startAt) vm.toast("終了日時が開始日時より前になっています")
                else vm.updateDrive(cur, back)
            }
        }
        if (!confirmDelete) {
            PillButton("この運行記録を削除", BtnKind.Danger, Modifier.fillMaxWidth()) { confirmDelete = true }
        } else {
            Text("走行ルートも一緒に削除されます。よろしいですか?", color = Color(0xFFFFB4A8), fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("やめる", BtnKind.Ng, Modifier.weight(1f)) { confirmDelete = false }
                PillButton("削除する", BtnKind.Danger, Modifier.weight(1f)) { vm.deleteDrive(cur, back) }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}
