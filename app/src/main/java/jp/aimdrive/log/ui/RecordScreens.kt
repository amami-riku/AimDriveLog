package jp.aimdrive.log.ui

import android.Manifest
import android.graphics.BitmapFactory
import android.os.Build
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jp.aimdrive.log.bluetooth.BtDevice
import jp.aimdrive.log.data.Fuel
import jp.aimdrive.log.data.GasTypes
import jp.aimdrive.log.data.MAX_VEHICLES
import jp.aimdrive.log.data.Maintenance
import jp.aimdrive.log.data.ServiceHistory
import jp.aimdrive.log.data.ServiceRecord
import jp.aimdrive.log.data.Vehicle
import jp.aimdrive.log.export.AutoExport
import jp.aimdrive.log.export.OneDrive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
private fun RecordRow(title: String, sub: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .background(Color(0x12FFFFFF), RoundedCornerShape(10.dp))
            .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(title, color = Color.White, fontWeight = FontWeight.Bold)
        if (sub.isNotEmpty()) Text(sub, color = Color.White.copy(alpha = .75f), fontSize = 12.sp)
    }
}

/** 数字の入力欄の文字 → 数値 */
private fun String.toIntOrNullLoose() = replace(",", "").trim().toIntOrNull()
private fun String.toDoubleOrNullLoose() = replace(",", "").trim().toDoubleOrNull()

// ---------- 整備記録 ----------

@Composable
fun MaintenanceScreen(vm: MainViewModel, item: String, editId: Long? = null, back: Sheet? = null) {
    val vehicle by vm.vehicle.collectAsState()
    val odoNow by vm.currentOdo.collectAsState()
    val flow = remember(vehicle?.id, item) { vehicle?.let { vm.db.maintenance().observeItem(it.id, item) } ?: flowOf(emptyList()) }
    val list by flow.collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<Maintenance?>(null) }
    var date by remember { mutableStateOf(Fmt.dayStart(System.currentTimeMillis())) }
    var odo by remember { mutableStateOf(odoNow) }
    var note by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun reset() { editing = null; date = Fmt.dayStart(System.currentTimeMillis()); odo = odoNow; note = "" }
    fun edit(m: Maintenance) { editing = m; date = m.date; odo = m.odo ?: 0; note = m.note }
    // 一覧から開いたときは、保存・削除したら一覧へ戻る
    fun finish() { if (editId != null) vm.show(back) else reset() }
    LaunchedEffect(editId) {
        if (editId != null) vm.db.maintenance().get(editId)?.let { edit(it) } ?: vm.show(back)
    }

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader("${item}の記録", if (editId == null) "‹ 閉じる" else "‹ 一覧") { vm.show(back) }
        if (editId != null && editing == null) { Text("読み込み中…", color = Muted); return@Column }
        Text(if (editing == null) "新しい記録" else "記録の編集", color = Green, fontWeight = FontWeight.Bold)
        FieldLabel("整備年月日")
        DateTimeDrums(date, { date = Fmt.dayStart(it) }, withTime = false)
        FieldLabel("整備時ODO")
        OdoDrums(odo) { odo = it }
        TextIn("備考", note, { note = it }, singleLine = false)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (editing != null) {
                PillButton("削除", BtnKind.Danger, Modifier.weight(1f)) {
                    val e = editing ?: return@PillButton
                    scope.launch { vm.db.maintenance().delete(e); finish(); vm.toast("削除しました") }
                }
            }
            PillButton(if (editing == null || editId != null) "キャンセル" else "新規に戻る", BtnKind.Ng, Modifier.weight(1f)) { if (editing == null || editId != null) vm.show(back) else reset() }
            PillButton("保存", BtnKind.Ok, Modifier.weight(1f)) {
                val v = vehicle ?: return@PillButton
                scope.launch {
                    val e = editing
                    if (e == null) vm.db.maintenance().insert(Maintenance(vehicleId = v.id, date = date, odo = odo, item = item, note = note))
                    else vm.db.maintenance().update(e.copy(date = date, odo = odo, note = note))
                    finish(); vm.toast("保存しました")
                }
            }
        }
        if (editId == null && list.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("これまでの記録(タップで編集)", color = Muted, fontSize = 12.sp)
            list.forEach { m ->
                RecordRow("${Fmt.date(m.date)}  ODO ${m.odo?.let { Fmt.odo(it) } ?: "-"} km", m.note) {
                    edit(m)
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

// ---------- 給油記録 ----------

@Composable
fun FuelScreen(vm: MainViewModel, editId: Long? = null, back: Sheet? = null, initialOdo: Int? = null) {
    val vehicle by vm.vehicle.collectAsState()
    val odoNow by vm.currentOdo.collectAsState()
    val flow = remember(vehicle?.id) { vehicle?.let { vm.db.fuel().observe(it.id) } ?: flowOf(emptyList()) }
    val list by flow.collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<Fuel?>(null) }
    var date by remember { mutableStateOf(Fmt.dayStart(System.currentTimeMillis())) }
    var place by remember { mutableStateOf("") }
    var odo by remember { mutableStateOf(initialOdo ?: odoNow) }
    var gas by remember { mutableStateOf(GasTypes.all.first()) }
    var liters by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(list.isEmpty()) {
        // 前回の給油場所・ガソリン種別を初期値に
        if (editing == null && place.isEmpty()) list.firstOrNull()?.let { place = it.place; gas = it.gasType }
    }
    fun reset() {
        editing = null; date = Fmt.dayStart(System.currentTimeMillis()); odo = odoNow; liters = ""; price = ""
        list.firstOrNull()?.let { place = it.place; gas = it.gasType }
    }
    fun edit(f: Fuel) {
        editing = f; date = f.date; place = f.place; odo = f.odo ?: 0; gas = f.gasType
        liters = f.liters?.let { "%.2f".format(Locale.US, it) } ?: ""
        price = f.unitPrice?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: ""
    }
    // 一覧から開いたときは、保存・削除したら一覧へ戻る
    fun finish() { if (editId != null) vm.show(back) else reset() }
    LaunchedEffect(editId) {
        if (editId != null) vm.db.fuel().get(editId)?.let { edit(it) } ?: vm.show(back)
    }
    val l = liters.toDoubleOrNullLoose()
    val p = price.toDoubleOrNullLoose()
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader("給油記録", if (editId == null) "‹ 閉じる" else "‹ 一覧") { vm.show(back) }
        if (editId != null && editing == null) { Text("読み込み中…", color = Muted); return@Column }
        Text(if (editing == null) "新しい記録" else "記録の編集", color = Green, fontWeight = FontWeight.Bold)
        FieldLabel("給油年月日")
        DateTimeDrums(date, { date = Fmt.dayStart(it) }, withTime = false)
        TextIn("給油場所", place, { place = it })
        FieldLabel("給油時ODO")
        OdoDrums(odo) { odo = it }
        Segmented(GasTypes.all.map { it to it }, gas, { gas = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextIn("給油量(L)", liters, { v -> liters = v.filter { it.isDigit() || it == '.' } }, Modifier.weight(1f), keyboard = KeyboardType.Decimal, note = "小数第2位まで")
            TextIn("単価(円/L)", price, { v -> price = v.filter { it.isDigit() || it == '.' } }, Modifier.weight(1f), keyboard = KeyboardType.Decimal)
        }
        Text("金額 " + if (l != null && p != null) "¥" + "%,d".format(Locale.US, Math.round(l * p)) else "-", color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (editing != null) {
                PillButton("削除", BtnKind.Danger, Modifier.weight(1f)) {
                    val e = editing ?: return@PillButton
                    scope.launch { vm.db.fuel().delete(e); finish(); vm.toast("削除しました") }
                }
            }
            PillButton(if (editing == null || editId != null) "キャンセル" else "新規に戻る", BtnKind.Ng, Modifier.weight(1f)) { if (editing == null || editId != null) vm.show(back) else reset() }
            PillButton("保存", BtnKind.Ok, Modifier.weight(1f)) {
                val v = vehicle ?: return@PillButton
                val lit = l?.let { Math.round(it * 100) / 100.0 }
                scope.launch {
                    val e = editing
                    val f = Fuel(id = e?.id ?: 0, vehicleId = v.id, date = date, place = place, odo = odo, gasType = gas, liters = lit, unitPrice = p)
                    if (e == null) vm.db.fuel().insert(f) else vm.db.fuel().update(f)
                    finish(); vm.toast("保存しました")
                }
            }
        }
        if (editId == null && list.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("これまでの記録(タップで編集)", color = Muted, fontSize = 12.sp)
            list.forEach { f ->
                RecordRow(
                    "${Fmt.date(f.date)}  ${f.liters?.let { "%.2f".format(Locale.US, it) } ?: "-"} L  ${f.amountYen?.let { "¥" + "%,d".format(Locale.US, it) } ?: ""}",
                    listOf(f.place, f.gasType, f.odo?.let { "ODO ${Fmt.odo(it)} km" } ?: "").filter { it.isNotEmpty() }.joinToString("・"),
                ) {
                    edit(f)
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

// ---------- 整備履歴の一覧 ----------

@Composable
fun ServiceHistoryScreen(vm: MainViewModel, here: Sheet.ServiceHistoryList) {
    val vehicle by vm.vehicle.collectAsState()
    val flow = remember(vehicle?.id) {
        vehicle?.let { v ->
            combine(vm.db.maintenance().observe(v.id), vm.db.fuel().observe(v.id)) { m, f -> ServiceHistory.merge(m, f) }
        } ?: flowOf(emptyList())
    }
    val all by flow.collectAsState(initial = null)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SheetHeader("整備履歴の一覧", "‹ 閉じる") { vm.show(null) }
        val years = (ServiceHistory.years(all.orEmpty()) + listOfNotNull(here.year)).distinct().sortedDescending()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(
                "年", listOf(ALL_ITEMS) + years.map { "${it}年" }, here.year?.let { "${it}年" } ?: ALL_ITEMS,
                { t -> vm.show(here.copy(year = years.firstOrNull { "${it}年" == t })) }, Modifier.weight(1f),
            )
            Choice(
                "表示する項目", listOf(ALL_ITEMS) + ServiceHistory.items, here.item ?: ALL_ITEMS,
                { t -> vm.show(here.copy(item = t.takeIf { it != ALL_ITEMS })) }, Modifier.weight(1f),
            )
        }
        val records = ServiceHistory.filter(all ?: return@Column, here.item, here.year)
        if (records.isEmpty()) {
            Text(if (all.isNullOrEmpty()) "整備・給油の記録はまだありません" else "条件に合う記録はありません", color = Muted)
            return@Column
        }
        Text(listOfNotNull(vehicle?.name?.ifEmpty { null }, "${records.size}件", "タップで編集").joinToString("・"), color = Muted, fontSize = 12.sp)
        LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(records, key = { "${it.item}-${it.id}" }) { r ->
                val odo = r.odo?.let { "ODO ${Fmt.odo(it)} km" }
                val sub = when (r) {
                    is ServiceRecord.Service -> listOf(odo, r.record.note)
                    is ServiceRecord.Refuel -> listOf(
                        odo, r.record.liters?.let { "%.2f L".format(Locale.US, it) },
                        r.record.amountYen?.let { "¥" + "%,d".format(Locale.US, it) }, r.record.place,
                    )
                }
                RecordRow("${Fmt.date(r.date)}  ${r.item}", sub.filterNot { it.isNullOrEmpty() }.joinToString("・")) {
                    vm.show(
                        when (r) {
                            is ServiceRecord.Service -> Sheet.MaintenanceForm(r.item, r.id, here)
                            is ServiceRecord.Refuel -> Sheet.FuelForm(r.id, here)
                        }
                    )
                }
            }
        }
    }
}

private const val ALL_ITEMS = "すべて"

// ---------- 車両 ----------

@Composable
fun VehiclesScreen(vm: MainViewModel) {
    val list by vm.vehicles.collectAsState()
    val cur by vm.vehicle.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SheetHeader("車両の管理", "‹ 設定") { vm.show(Sheet.Settings) }
        list.forEach { v ->
            RecordRow((if (v.id == cur?.id) "● " else "") + v.name.ifEmpty { "(名前なし)" }, listOf(v.maker, v.plate).filter { it.isNotEmpty() }.joinToString("・")) {
                vm.show(Sheet.VehicleEdit(v.id))
            }
        }
        if (list.size < MAX_VEHICLES) PillButton("車両を追加", BtnKind.Ok, Modifier.fillMaxWidth()) { vm.show(Sheet.VehicleEdit(null)) }
        else Text("車両は最大${MAX_VEHICLES}台まで登録できます", color = Muted, fontSize = 12.sp)
    }
}

@Composable
fun VehicleEditScreen(vm: MainViewModel, vehicleId: Long?) {
    val ctx = LocalContext.current
    var v by remember { mutableStateOf<Vehicle?>(if (vehicleId == null) Vehicle() else null) }
    var year by remember { mutableStateOf("") }
    var newImage by remember { mutableStateOf<Uri?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val count by vm.vehicles.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(vehicleId) {
        if (vehicleId != null) vm.db.vehicles().get(vehicleId)?.let { v = it; year = it.modelYear?.toString() ?: "" }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) newImage = uri }
    val preview = remember(newImage, v?.imageFile) {
        runCatching {
            newImage?.let { u -> ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it) } }
                ?: v?.imageFile?.let { BitmapFactory.decodeFile(File(StageAssets.vehicleDir(ctx), it).path) }
        }.getOrNull()?.asImageBitmap()
    }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader(if (vehicleId == null) "車両の追加" else "車両の編集", "‹ 車両一覧") { vm.show(Sheet.Vehicles) }
        val cur = v ?: run { Text("読み込み中…", color = Muted); return@Column }
        TextIn("車両メーカー", cur.maker, { v = cur.copy(maker = it) })
        TextIn("車両名", cur.name, { v = cur.copy(name = it) })
        TextIn("登録番号", cur.plate, { v = cur.copy(plate = it) })
        TextIn("車台番号", cur.chassisNo, { v = cur.copy(chassisNo = it) })
        TextIn("年式", year, { y -> year = y.filter { it.isDigit() }.take(4) }, keyboard = KeyboardType.Number)
        FieldLabel("車両画像", "JPG・PNG(透過対応)、1台につき1枚")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(120.dp, 90.dp).background(Color(0x14FFFFFF), RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                if (preview != null) Image(preview, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else AssetImage("car.webp", Modifier.fillMaxSize())
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallButton("画像を選ぶ") { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                if (preview != null) SmallButton("既定の画像に戻す") { newImage = null; v = cur.copy(imageFile = null) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Android Auto と紐づける", color = Color.White)
                Text("Android Auto 接続中は、Powerボタンを押すだけで入力画面なしに運行開始を記録します", color = Muted, fontSize = 11.sp)
            }
            Switch(cur.androidAutoLinked, { v = cur.copy(androidAutoLinked = it) })
        }
        BluetoothLinkRow(vm, cur.btAddress, cur.btName) { d -> v = cur.copy(btAddress = d?.address, btName = d?.name) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("キャンセル", BtnKind.Ng, Modifier.weight(1f)) { vm.show(Sheet.Vehicles) }
            PillButton("保存", BtnKind.Ok, Modifier.weight(1f)) {
                scope.launch {
                    var saved = cur.copy(modelYear = year.toIntOrNull())
                    val img = newImage
                    if (img != null) {
                        val name = withContext(Dispatchers.IO) { saveVehicleImage(ctx, img) }
                        if (name != null) {
                            cur.imageFile?.let { File(StageAssets.vehicleDir(ctx), it).delete() }
                            saved = saved.copy(imageFile = name)
                        }
                    }
                    if (saved.id == 0L) {
                        if (vm.db.vehicles().count() >= MAX_VEHICLES) { vm.toast("車両は最大${MAX_VEHICLES}台までです"); return@launch }
                        val id = vm.db.vehicles().insert(saved)
                        vm.updateSettings { it.copy(vehicleId = id) }
                    } else vm.db.vehicles().update(saved)
                    vm.toast("保存しました")
                    vm.show(Sheet.Vehicles)
                }
            }
        }
        if (cur.id != 0L && count.size > 1) {
            if (!confirmDelete) PillButton("この車両を削除", BtnKind.Danger, Modifier.fillMaxWidth()) { confirmDelete = true }
            else {
                Text("この車両の運行記録・整備記録・給油記録もすべて削除されます。よろしいですか?", color = Color(0xFFFFB4A8), fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("やめる", BtnKind.Ng, Modifier.weight(1f)) { confirmDelete = false }
                    PillButton("削除する", BtnKind.Danger, Modifier.weight(1f)) {
                        scope.launch {
                            if (vm.db.drives().running()?.vehicleId == cur.id) { vm.toast("運行中の車両は削除できません"); return@launch }
                            vm.db.vehicles().delete(cur)
                            cur.imageFile?.let { File(StageAssets.vehicleDir(ctx), it).delete() }
                            vm.toast("削除しました")
                            vm.show(Sheet.Vehicles)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

/** 選んだ画像をアプリ内にコピーする(PNG は透過を保つため PNG のまま)。 */
private fun saveVehicleImage(ctx: android.content.Context, uri: Uri): String? = runCatching {
    val type = ctx.contentResolver.getType(uri) ?: ""
    val ext = if (type.contains("png")) "png" else "jpg"
    val name = "vehicle_${System.currentTimeMillis()}.$ext"
    val out = File(StageAssets.vehicleDir(ctx), name)
    ctx.contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } } ?: return null
    name
}.getOrNull()

// ---------- 設定 ----------

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val s by vm.settings.collectAsState()
    val vehicles by vm.vehicles.collectAsState()
    val cur by vm.vehicle.collectAsState()
    val running by vm.running.collectAsState()
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SheetHeader("アプリ設定", "‹ 戻る") { vm.show(null) }
        FieldLabel("テイスト", "背景を左右にスワイプしても切り替わります")
        Segmented(listOf("real" to "リアル", "pop" to "ポップ", "modern" to "モダン", "fancy" to "ファンシー", "none" to "なし"), s.theme, { t -> vm.updateSettings { it.copy(theme = t) } })
        FieldLabel("道路")
        Segmented(
            listOf("left" to "左向き", "right" to "右向き", "hide" to "表示しない"),
            if (s.roadShown) s.roadDir else "hide",
            { v -> vm.updateSettings { if (v == "hide") it.copy(roadShown = false) else it.copy(roadShown = true, roadDir = v) } },
        )
        PillButton("道路の位置・傾きを調整", BtnKind.Ng, Modifier.fillMaxWidth()) {
            vm.updateSettings { it.copy(roadShown = true) }
            vm.show(null)
            vm.adjustingRoad.value = true
        }
        Choice(
            "表示する車両", vehicles.map { it.name.ifEmpty { "(名前なし)" } }, cur?.name?.ifEmpty { "(名前なし)" } ?: "",
            { name ->
                if (running != null) vm.toast("運行中は車両を切り替えられません")
                else vehicles.firstOrNull { it.name.ifEmpty { "(名前なし)" } == name }?.let { v -> vm.updateSettings { it.copy(vehicleId = v.id) } }
            },
        )
        PillButton("車両の管理(追加・編集・削除)", BtnKind.Ng, Modifier.fillMaxWidth()) { vm.show(Sheet.Vehicles) }
        ServiceGuideSettings(vm)
        PillButton("データのエクスポート", BtnKind.Ng, Modifier.fillMaxWidth()) { vm.show(Sheet.Export) }
        AutoExportSettings(vm)
        PillButton("ライセンス・出典", BtnKind.Ng, Modifier.fillMaxWidth()) { vm.show(Sheet.Licenses) }
        Text("白地図:「国土数値情報(行政区域データ)」(国土交通省)を加工して作成", color = Muted, fontSize = 12.sp)
        Text("AimDriveLog ${jp.aimdrive.log.BuildConfig.VERSION_NAME}", color = Muted, fontSize = 12.sp)
    }
}

/** 運行終了後の自動エクスポート(オン/オフ・保存先フォルダ・未送信) */
@Composable
private fun AutoExportSettings(vm: MainViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val pending by vm.prefs.autoExportPending.collectAsState()
    val error by vm.prefs.autoExportError.collectAsState()
    val scope = rememberCoroutineScope()
    val oneDriveFolder by OneDrive.get(ctx).folder.collectAsState()
    val toOneDrive = s.exportDest == AutoExport.DEST_ONEDRIVE
    fun connectOneDrive() {
        if (!OneDrive.available) vm.toast("このバージョンでは、まだ OneDrive に接続できません")
        else runCatching { OneDrive.get(ctx).startSignIn(ctx) }.onFailure { vm.toast("ブラウザを開けませんでした") }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) {
            if (s.exportFolderUri == null) vm.updateSettings { it.copy(autoExport = false) }
            return@rememberLauncherForActivityResult
        }
        runCatching { AutoExport.setFolder(ctx, uri) }
            .onSuccess { vm.toast("保存先フォルダを設定しました") }
            .onFailure { vm.toast("このフォルダは選べませんでした。別のフォルダを選んでください") }
    }
    Column(
        Modifier.fillMaxWidth().background(Color(0x0DFFFFFF), RoundedCornerShape(10.dp))
            .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(10.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("運行終了後に自動でエクスポート", color = Color.White)
                Text("運行終了記録を保存したら、運行記録のCSVと走行レポート(JPG)を出力先へ書き出します", color = Muted, fontSize = 11.sp)
            }
            Switch(s.autoExport, { on ->
                vm.updateSettings { it.copy(autoExport = on) }
                if (on) {
                    when {
                        AutoExport.isReady(ctx, s) -> AutoExport.schedule(ctx)
                        toOneDrive -> connectOneDrive()
                        else -> picker.launch(null)
                    }
                }
            })
        }
        FieldLabel("出力先")
        Segmented(
            listOf(AutoExport.DEST_FOLDER to "フォルダ", AutoExport.DEST_ONEDRIVE to "OneDrive"), s.exportDest,
            { AutoExport.setDest(ctx, it) },
        )
        if (toOneDrive) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("OneDrive", color = Color.White)
                Text(
                    oneDriveFolder?.let { "接続中(「アプリ」フォルダの中の「$it」に保存)" }
                        ?: "未接続(Microsoft アカウントでサインインします。アプリが読み書きするのは専用フォルダの中だけです)",
                    color = if (oneDriveFolder == null) Muted else Ink, fontSize = if (oneDriveFolder == null) 11.sp else 13.sp,
                )
            }
            if (oneDriveFolder == null || error != null) SmallButton(if (oneDriveFolder == null) "接続" else "接続し直す") { connectOneDrive() }
            if (oneDriveFolder != null) {
                Spacer(Modifier.width(8.dp))
                SmallButton("解除") {
                    // 送信中は終わるまで待つので、画面を止めないよう裏で行う
                    scope.launch {
                        withContext(Dispatchers.IO) { OneDrive.get(ctx).disconnect() }
                        vm.toast("OneDrive との接続を解除しました(保存したファイルは残ります)")
                    }
                }
            }
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("保存先フォルダ", color = Color.White)
                Text(
                    s.exportFolderName ?: "未設定(Google ドライブのフォルダも選べます)",
                    color = if (s.exportFolderUri == null) Muted else Ink, fontSize = if (s.exportFolderUri == null) 11.sp else 13.sp,
                )
            }
            SmallButton(if (s.exportFolderUri == null) "選ぶ" else "変更") { picker.launch(s.exportFolderUri?.let { Uri.parse(it) }) }
        }
        if (pending.isNotEmpty() || error != null) {
            Text(
                listOfNotNull(
                    if (pending.isNotEmpty()) "未送信 ${pending.size}件" + if (s.autoExport) "(ネットにつながったら自動で再送します)" else "(自動エクスポートがオフのため止めています)" else null,
                    error,
                ).joinToString("\n"),
                color = Color(0xFFFFB4A8), fontSize = 12.sp,
            )
        }
        if (pending.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("今すぐ再送") {
                    if (!s.autoExport) vm.toast("自動エクスポートをオンにしてください")
                    else if (!AutoExport.isReady(ctx, s)) vm.toast(if (toOneDrive) "OneDrive に接続してください" else "保存先フォルダを選んでください")
                    else { AutoExport.schedule(ctx, replace = true); vm.toast("再送を予約しました。ネットにつながると書き出します") }
                }
                SmallButton("未送信を消す") {
                    vm.prefs.updatePending { emptySet() }
                    vm.prefs.setAutoExportError(null)
                    vm.toast("未送信を消しました(記録はアプリ内に残っています)")
                }
            }
        }
    }
}

@Composable
fun LicensesScreen(vm: MainViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SheetHeader("ライセンス・出典", "‹ 設定") { vm.show(Sheet.Settings) }
        listOf(
            "白地図" to "「国土数値情報(行政区域データ)」(国土交通省)を加工して作成。データ: smartnews-smri/japan-topography の都道府県ファイル。",
            "地図(走行レポート)" to "出典:国土地理院(地理院タイル 標準地図・淡色地図・写真)",
            "天気" to "Weather data by Open-Meteo.com (CC BY 4.0)",
            "住所" to "Android 標準の Geocoder を使っています。",
            "空の写真" to "Poly Haven(CC0)",
            "ソフトウェア" to "AndroidX、Jetpack Compose、Room、Kotlin コルーチン(Apache License 2.0)、Google Play services(位置情報)",
        ).forEach { (t, b) ->
            Column(Modifier.fillMaxWidth().background(Color(0x0DFFFFFF), RoundedCornerShape(10.dp)).padding(12.dp)) {
                Text(t, color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(4.dp))
                Text(b, color = Muted, fontSize = 13.sp)
            }
        }
    }
}

/** 車両と紐付ける Bluetooth 機器を選ぶ行。紐付けた機器と接続したときだけ、メイン画面のアイコンが青になる。 */
@Composable
private fun BluetoothLinkRow(vm: MainViewModel, address: String?, name: String?, onPick: (BtDevice?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { vm.carBluetooth.start(); open = true } else vm.toast("Bluetooth の許可がないため機器を選べません")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Bluetooth 機器と紐づける", color = Color.White)
            Text(
                if (address == null) "未設定。紐付けた機器と接続中は、メイン画面の Bluetooth アイコンが青になります"
                else name ?: address,
                color = if (address == null) Muted else Ink, fontSize = if (address == null) 11.sp else 13.sp,
            )
        }
        SmallButton(if (address == null) "選ぶ" else "変更") {
            if (vm.carBluetooth.hasPermission()) open = true
            else if (Build.VERSION.SDK_INT >= 31) permLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }
    if (open) {
        val list = remember { vm.carBluetooth.bondedDevices() }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Bluetooth 機器を選ぶ") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (list.isEmpty()) Text("ペアリング済みの機器がありません。端末の設定で車両と Bluetooth のペアリングをしてください。", color = Muted, fontSize = 13.sp)
                    list.forEach { d ->
                        Text(
                            (if (d.address == address) "● " else "") + d.name, color = Color.White, fontSize = 15.sp,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(d); open = false }.padding(vertical = 10.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton({ open = false }) { Text("閉じる") } },
            dismissButton = if (address != null) ({ TextButton({ onPick(null); open = false }) { Text("紐付けを外す") } }) else null,
        )
    }
}
