package jp.aimdrive.log.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jp.aimdrive.log.data.Drive
import jp.aimdrive.log.data.Vehicle
import jp.aimdrive.log.export.DataKind
import jp.aimdrive.log.export.ExportCounts
import jp.aimdrive.log.export.ExportOptions
import jp.aimdrive.log.export.Exporter
import jp.aimdrive.log.export.MapKind
import jp.aimdrive.log.export.MapUnavailableException
import jp.aimdrive.log.export.Report
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/** データのエクスポート(設定 →「データのエクスポート」) */
@Composable
fun ExportScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val vehicles by vm.vehicles.collectAsState()
    val cur by vm.vehicle.collectAsState()
    var vehicleId by remember { mutableStateOf<Long?>(cur?.id) }
    var kinds by remember { mutableStateOf(setOf(DataKind.Drives, DataKind.Maintenance, DataKind.Fuel)) }
    var allPeriod by remember { mutableStateOf(true) }
    val now = System.currentTimeMillis()
    var from by remember { mutableStateOf(Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis.let { Fmt.dayStart(it) }) }
    var to by remember { mutableStateOf(Fmt.dayStart(now)) }
    var excel by remember { mutableStateOf(false) }
    var onlyNew by remember { mutableStateOf(true) }
    var lastExport by remember { mutableStateOf<Long?>(null) }
    /** 書き出し・取り消しのたびに増やして、件数と前回の書き出し日時を数え直す */
    var refresh by remember { mutableStateOf(0) }
    var counts by remember { mutableStateOf<ExportCounts?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun options() = ExportOptions(
        vehicleId = vehicleId, kinds = kinds,
        from = if (allPeriod) null else from,
        to = if (allPeriod) null else to + 86_400_000L,
        excel = excel,
        onlyNew = onlyNew,
    )
    LaunchedEffect(vehicleId, kinds, allPeriod, from, to, onlyNew, refresh) { counts = Exporter.counts(vm.db, options()) }
    LaunchedEffect(refresh) { lastExport = Exporter.lastExportedAt(vm.db) }

    val names = listOf<Pair<Long?, String>>(null to "すべての車両") + vehicles.map { it.id to it.name.ifEmpty { "(名前なし)" } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader("データのエクスポート", "‹ 設定") { vm.show(Sheet.Settings) }
        Choice("車両", names.map { it.second }, names.firstOrNull { it.first == vehicleId }?.second ?: "", { n -> vehicleId = names.first { it.second == n }.first })
        FieldLabel("データの種類")
        DataKind.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { k ->
                    Row(
                        Modifier.weight(1f).heightIn(min = 44.dp)
                            .background(Color(0x0FFFFFFF), RoundedCornerShape(8.dp))
                            .border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(8.dp))
                            .clickable { kinds = if (k in kinds) kinds - k else kinds + k }
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(k in kinds, { kinds = if (k in kinds) kinds - k else kinds + k }, colors = CheckboxDefaults.colors(checkedColor = Green))
                        Text(k.label + if (k == DataKind.Route) "(KML)" else "", color = Color.White, fontSize = 14.sp)
                    }
                }
            }
        }
        FieldLabel("期間")
        Segmented(listOf(true to "すべての期間", false to "期間を指定"), allPeriod, { allPeriod = it })
        if (!allPeriod) {
            FieldLabel("開始日"); DateTimeDrums(from, { from = Fmt.dayStart(it) }, withTime = false)
            FieldLabel("終了日"); DateTimeDrums(to, { to = Fmt.dayStart(it) }, withTime = false)
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp)
                .background(Color(0x0FFFFFFF), RoundedCornerShape(8.dp))
                .border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(8.dp))
                .clickable { onlyNew = !onlyNew }
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(onlyNew, { onlyNew = it }, colors = CheckboxDefaults.colors(checkedColor = Green))
            Column(Modifier.weight(1f)) {
                Text("未エクスポートの記録だけ", color = Color.White, fontSize = 14.sp)
                Text(
                    lastExport?.let { "前回の書き出し: ${Fmt.dateTime(it)}" } ?: "まだ一度も書き出していません",
                    color = Muted, fontSize = 11.sp,
                )
            }
            if (lastExport != null) {
                Text(
                    "前回分を戻す", color = Color(0xFF9FD3FF), fontSize = 12.sp,
                    modifier = Modifier.clickable(enabled = !busy) {
                        scope.launch {
                            if (Exporter.undoLastExport(vm.db)) vm.toast("前回の書き出し分を未エクスポートに戻しました")
                            refresh++
                        }
                    }.padding(6.dp),
                )
            }
        }
        FieldLabel("形式", "走行ルートは形式によらずKML")
        Segmented(listOf(false to "CSV", true to "Excel"), excel, { excel = it })

        val c = counts
        val total = if (c == null) 0 else listOf(
            if (DataKind.Drives in kinds) c.drives else 0,
            if (DataKind.Maintenance in kinds) c.maintenance else 0,
            if (DataKind.Fuel in kinds) c.fuel else 0,
            if (DataKind.Route in kinds) c.drives else 0,
        ).sum()
        Column(
            Modifier.fillMaxWidth().background(Color(0x0DFFFFFF), RoundedCornerShape(10.dp))
                .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(10.dp)).padding(12.dp)
        ) {
            when {
                kinds.isEmpty() -> Text("データの種類を1つ以上選んでください", color = Color(0xFFFFB4A8), fontSize = 13.sp)
                c == null -> Text("件数を数えています…", color = Muted, fontSize = 13.sp)
                total == 0 -> Text(if (onlyNew) "未エクスポートの記録はありません" else "書き出す記録がありません", color = Color(0xFFFFB4A8), fontSize = 13.sp)
                else -> {
                    Text(kinds.sortedBy { it.ordinal }.joinToString("、") {
                        "${it.label} ${when (it) { DataKind.Drives, DataKind.Route -> c.drives; DataKind.Maintenance -> c.maintenance; DataKind.Fuel -> c.fuel }}件"
                    }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    if (DataKind.Route in kinds && c.drives >= 21) Text("走行ルートが21件以上のため、KMLを1つのZIPにまとめます", color = Muted, fontSize = 12.sp)
                }
            }
        }
        PillButton(if (busy) "ファイルを作っています…" else "共有", BtnKind.Ok, Modifier.fillMaxWidth(), enabled = !busy && kinds.isNotEmpty() && total > 0) {
            busy = true
            scope.launch {
                try {
                    val files = Exporter.build(ctx, options())
                    if (files.isEmpty()) vm.toast("書き出す記録がありません") else Exporter.share(ctx, files)
                    refresh++
                } catch (e: Exception) {
                    vm.toast("ファイルを作れませんでした")
                } finally {
                    busy = false
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

/** 走行レポート(JPG)のプレビューと共有 */
@Composable
fun ReportScreen(vm: MainViewModel, driveId: Long, back: Sheet?) {
    val ctx = LocalContext.current
    var drive by remember { mutableStateOf<Drive?>(null) }
    var vehicle by remember { mutableStateOf<Vehicle?>(null) }
    var kind by remember { mutableStateOf(MapKind.PALE) }
    var showAddress by remember { mutableStateOf(true) }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var offline by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    var noMap by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(driveId) {
        val d = vm.db.drives().get(driveId)
        drive = d
        vehicle = d?.let { vm.db.vehicles().get(it.vehicleId) }
    }
    LaunchedEffect(drive, kind, showAddress, retry, noMap) {
        val d = drive ?: return@LaunchedEffect
        busy = true
        offline = false
        val track = withContext(Dispatchers.IO) { vm.db.track().forDrive(d.id) }
        image = try {
            Report.render(ctx, d, vehicle, track, if (noMap) MapKind.NONE else kind, showAddress)
        } catch (e: MapUnavailableException) {
            offline = true
            image
        }
        busy = false
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader("走行レポート", "‹ 戻る") { vm.show(back) }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(3f / 4f).background(Color(0xFF222222), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                val img = image
                if (img != null) Image(img.asImageBitmap(), "走行レポートのプレビュー", Modifier.fillMaxSize())
                if (busy) Text("作成中…", color = Color.White, modifier = Modifier.background(Color(0x99000000), RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp))
            }
        }
        FieldLabel("地図の種類", "国土地理院の地理院タイル")
        Segmented(listOf(MapKind.STD to "標準", MapKind.PALE to "淡色", MapKind.PHOTO to "写真"), kind, { kind = it; noMap = false })
        Row(
            Modifier.fillMaxWidth().background(Color(0x0FFFFFFF), RoundedCornerShape(8.dp)).clickable { showAddress = !showAddress },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(showAddress, { showAddress = it }, colors = CheckboxDefaults.colors(checkedColor = Green))
            Column {
                Text("住所を載せる", color = Color.White)
                Text("オフにすると場所名称だけになります", color = Muted, fontSize = 11.sp)
            }
        }
        if (offline) {
            Column(
                Modifier.fillMaxWidth().background(Color(0x1FFF7864), RoundedCornerShape(10.dp))
                    .border(1.dp, Color(0x80FF9682), RoundedCornerShape(10.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("地図を取得できませんでした", color = Color.White, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("再試行", BtnKind.Ng, Modifier.weight(1f)) { noMap = false; retry++ }
                    PillButton("地図なしで作る", BtnKind.Ng, Modifier.weight(1f)) { noMap = true }
                }
            }
        }
        PillButton("JPGで共有", BtnKind.Ok, Modifier.fillMaxWidth(), enabled = image != null && !busy && !offline) {
            val img = image ?: return@PillButton
            val d = drive ?: return@PillButton
            scope.launch {
                val f = withContext(Dispatchers.IO) { Exporter.cleanOldFiles(ctx); Report.save(ctx, img, d, vehicle) }
                Exporter.share(ctx, listOf(f))
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}
