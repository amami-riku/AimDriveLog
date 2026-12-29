package jp.aimdrive.log.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jp.aimdrive.log.location.WeatherKinds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MainScreen(vm: MainViewModel) {
    val settings by vm.settings.collectAsState()
    val running by vm.running.collectAsState()
    val ambient by vm.ambient.collectAsState()
    val vehicle by vm.vehicle.collectAsState()
    val sheet by vm.sheet.collectAsState()
    val adjusting by vm.adjustingRoad.collectAsState()
    val toast by vm.toast.collectAsState()

    BackHandler(enabled = sheet != null || adjusting) {
        if (adjusting) vm.adjustingRoad.value = false else vm.show(backOf(sheet))
    }

    val stage = StageState(
        hold = settings.theme != "none" && !ambient.resolved,
        theme = settings.theme,
        wx = ambient.weather?.key ?: "sunny",
        pref = ambient.prefCode,
        dir = settings.roadDir,
        roadShown = settings.roadShown,
        running = running != null,
        roadY = settings.roadY,
        roadTilt = settings.roadTilt,
        adjusting = adjusting,
        loc = ambient.address.ifEmpty { "位置情報なし" },
        temp = ambient.weather?.tempC,
        carUrl = StageAssets.vehicleImageUrl(vehicle?.imageFile),
    )
    val paneSheet = sheet is Sheet.StartForm || sheet is Sheet.EndForm

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF111111))) {
        val landscape = maxWidth > maxHeight
        val stageBox: @Composable (Modifier) -> Unit = { m ->
            Box(m) {
                StageView(stage, onSwipe = { if (!adjusting) vm.cycleTheme(it) }, modifier = Modifier.fillMaxSize())
                if (!adjusting) {
                    ImageButton(
                        "btn/settings.webp", "アプリ設定",
                        Modifier.statusBarsPadding().align(Alignment.TopEnd).padding(10.dp).size(54.dp),
                    ) { vm.show(Sheet.Settings) }
                } else {
                    RoadAdjustPanel(vm, Modifier.statusBarsPadding().align(Alignment.TopCenter).padding(10.dp))
                }
            }
        }
        val controlBox: @Composable (Modifier) -> Unit = { m ->
            Box(m) {
                ControlPane(vm)
                AnimatedVisibility(paneSheet, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                    Box(Modifier.fillMaxSize().background(Panel).padding(16.dp)) {
                        when (val s = sheet) {
                            is Sheet.StartForm -> DriveRecordForm(vm, start = true)
                            is Sheet.EndForm -> DriveRecordForm(vm, start = false, thenFuel = s.thenFuel)
                            else -> {}
                        }
                    }
                }
            }
        }
        if (landscape) {
            Row(Modifier.fillMaxSize()) {
                // 横画面: 背景は画面の端まで。ナビゲーションバー・カメラの切り欠きとは重ねない
                stageBox(Modifier.weight(1f).fillMaxHeight().navigationBarsPadding().displayCutoutPadding())
                controlBox(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF1D2A44)).systemBarsPadding().displayCutoutPadding())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                stageBox(Modifier.weight(1f).fillMaxWidth())
                // 縦画面: 下のホームボタン・ジェスチャーバーと重ならないよう、コントロール部の下に余白
                controlBox(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF1D2A44)).navigationBarsPadding())
            }
        }

        AnimatedVisibility(sheet != null && !paneSheet, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            Box(Modifier.fillMaxSize().background(Panel).systemBarsPadding().displayCutoutPadding().padding(16.dp)) {
                FullSheet(vm, sheet)
            }
        }

        AnimatedVisibility(toast != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
            Text(
                toast ?: "", color = Color.White, fontSize = 16.sp,
                modifier = Modifier.background(Color(0x99000000), RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        LaunchedEffect(toast) {
            if (toast != null) { delay(1400); vm.toastShown() }
        }
    }
}

/** 戻るボタンで戻る先 */
fun backOf(s: Sheet?): Sheet? = when (s) {
    is Sheet.EditDrive -> s.back
    is Sheet.Report -> s.back
    is Sheet.MaintenanceForm -> s.back
    is Sheet.FuelForm -> s.back
    is Sheet.Vehicles, is Sheet.Export, is Sheet.Licenses -> Sheet.Settings
    is Sheet.VehicleEdit -> Sheet.Vehicles
    else -> null
}

@Composable
private fun FullSheet(vm: MainViewModel, sheet: Sheet?) {
    when (sheet) {
        is Sheet.DayList -> DayListScreen(vm, sheet.dayStart)
        is Sheet.MonthList -> MonthListScreen(vm, sheet.ym)
        is Sheet.EditDrive -> DriveEditScreen(vm, sheet.driveId, sheet.back)
        is Sheet.Settings -> SettingsScreen(vm)
        is Sheet.Vehicles -> VehiclesScreen(vm)
        is Sheet.VehicleEdit -> VehicleEditScreen(vm, sheet.vehicleId)
        is Sheet.MaintenanceForm -> MaintenanceScreen(vm, sheet.item, sheet.editId, sheet.back)
        is Sheet.FuelForm -> FuelScreen(vm, sheet.editId, sheet.back, sheet.odo)
        is Sheet.ServiceHistoryList -> ServiceHistoryScreen(vm, sheet)
        is Sheet.Export -> ExportScreen(vm)
        is Sheet.Report -> ReportScreen(vm, sheet.driveId, sheet.back)
        is Sheet.Licenses -> LicensesScreen(vm)
        else -> {}
    }
}

@Composable
private fun RoadAdjustPanel(vm: MainViewModel, modifier: Modifier) {
    val s by vm.settings.collectAsState()
    Column(
        modifier.fillMaxWidth().background(Color(0xC70A0E14), RoundedCornerShape(12.dp))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text("道路の位置・傾きを調整", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("位置", color = Ink, fontSize = 13.sp, modifier = Modifier.width(40.dp))
            Slider(s.roadY, { v -> vm.updateSettings { it.copy(roadY = Math.round(v * 2) / 2f) } }, valueRange = -10f..10f, modifier = Modifier.weight(1f))
            Text("%+.1f".format(s.roadY), color = Ink, fontSize = 13.sp, modifier = Modifier.width(44.dp), textAlign = TextAlign.End)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("傾き", color = Ink, fontSize = 13.sp, modifier = Modifier.width(40.dp))
            Slider(s.roadTilt, { v -> vm.updateSettings { it.copy(roadTilt = Math.round(v * 2) / 2f) } }, valueRange = -6f..6f, modifier = Modifier.weight(1f))
            Text("%+.1f°".format(s.roadTilt), color = Ink, fontSize = 13.sp, modifier = Modifier.width(44.dp), textAlign = TextAlign.End)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
            PillButton("リセット", BtnKind.Ng, Modifier.width(96.dp)) { vm.updateSettings { it.copy(roadY = 0f, roadTilt = 0f) } }
            PillButton("完了", BtnKind.Ok, Modifier.width(96.dp)) { vm.adjustingRoad.value = false; vm.toast("道路の位置を保存しました") }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ControlPane(vm: MainViewModel) {
    val denim = assetBitmap("denim.webp")
    val pager = rememberPagerState(initialPage = 1) { 3 }
    val scope = rememberCoroutineScope()
    val bg = if (denim != null) ShaderBrush(ImageShader(denim, TileMode.Repeated, TileMode.Repeated)) else Brush.linearGradient(listOf(Color(0xFF1D2A44), Color(0xFF1D2A44)))
    Box(
        Modifier.fillMaxSize().background(Color(0xFF1D2A44)).background(bg)
            .background(Brush.verticalGradient(listOf(Color(0x40000000), Color(0x73000000))))
    ) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            when (page) {
                0 -> CalendarPage(vm) { scope.launch { pager.animateScrollToPage(1) } }
                1 -> MainControls(vm, onHistory = { scope.launch { pager.animateScrollToPage(0) } }, onMaintenance = { scope.launch { pager.animateScrollToPage(2) } })
                else -> MaintenancePage(vm) { scope.launch { pager.animateScrollToPage(1) } }
            }
        }
    }
}

@Composable
private fun MainControls(vm: MainViewModel, onHistory: () -> Unit, onMaintenance: () -> Unit) {
    val running by vm.running.collectAsState()
    val odo by vm.currentOdo.collectAsState()
    val trip by vm.trip.collectAsState()
    val driveTrip by vm.driveTrip.collectAsState()
    val aa by vm.androidAuto.collectAsState()
    val vehicle by vm.vehicle.collectAsState()
    var elapsed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(running?.id) {
        while (true) {
            elapsed = running?.let { (System.currentTimeMillis() - it.startAt) / 1000 }?.coerceAtLeast(0) ?: 0
            delay(500)
        }
    }
    // Android Auto 接続時: 縁が 青→緑→青 を3回
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(aa) {
        if (aa && running == null) repeat(3) {
            pulse.animateTo(1f, tween(500)); pulse.animateTo(0f, tween(500))
        }
    }
    // 運行開始直後: ODO を10秒間ゆっくり明滅させてから消す(1.25秒ずつ 現れる→薄く→…→消える)
    val startedOdo by vm.startedOdo.collectAsState()
    val odoBlink = remember { Animatable(0f) }
    LaunchedEffect(startedOdo) {
        if (startedOdo == null) return@LaunchedEffect
        odoBlink.snapTo(0f)
        val half = tween<Float>(1250, easing = FastOutSlowInEasing)
        repeat(3) { odoBlink.animateTo(1f, half); odoBlink.animateTo(0.2f, half) }
        odoBlink.animateTo(1f, half)
        odoBlink.animateTo(0f, half)
        vm.startedOdo.value = null
    }
    val ringColor = if (running != null) Green else lerpColor(Blue, Green, pulse.value)
    val bt by vm.bluetooth.collectAsState()

    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(14.dp)) {
            val s = if (maxWidth < maxHeight) maxWidth else maxHeight
            val side = s * 0.25f
            ImageButton("btn/records.webp", "運行履歴", Modifier.align(Alignment.TopStart).offset(x = maxWidth * 0.04f, y = maxHeight * 0.06f).size(side), onClick = onHistory)
            ImageButton("btn/double_wrench.webp", "整備記録", Modifier.align(Alignment.TopEnd).offset(x = -maxWidth * 0.04f, y = maxHeight * 0.06f).size(side), onClick = onMaintenance)
            // Android Auto 接続中でも、入力画面で内容を確かめてから運行を開始できる(Powerボタンは入力画面を省略する)
            ImageButton(
                "btn/pencil.webp", "運行開始記録の入力",
                Modifier.align(Alignment.BottomStart).offset(x = maxWidth * 0.04f, y = -maxHeight * 0.06f).size(side),
                enabled = running == null,
            ) { vm.show(Sheet.StartForm) }
            // 3段の表示とアイコンが Power ボタンに重ならないよう、右下の隅に寄せて右端をそろえる
            Column(
                Modifier.align(Alignment.BottomEnd).offset(x = 8.dp, y = 8.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ServiceIcons(vm, iconSize = (s * 0.075f).coerceAtLeast(22.dp))
                val fontSize = (s.value * 0.042f).coerceAtLeast(13f).sp
                // 2つの TRIP は広い方に幅をそろえ、項目名の先頭と値の末尾の位置を合わせる
                Column(Modifier.width(IntrinsicSize.Max), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    // 運行開始後に走った距離の概算。運行していないときは「-」
                    TripMeter("運行中TRIP", "${driveTrip?.let { Fmt.tripKm(it) } ?: "-"}km", fontSize)
                    // 前回給油後の走行距離。運行中も出し、走った分だけ増える
                    TripMeter("給油後TRIP", "${trip?.let { Fmt.odo(it) } ?: "-"}km", fontSize)
                }
                // 運行中は ODO を見せない。アイコンと TRIP の位置が動かないよう、場所は空けておく
                val odoShown = running == null || startedOdo != null
                MeterText(
                    "ODO ${Fmt.odo(startedOdo ?: odo)}km", fontSize,
                    Modifier
                        .graphicsLayer { alpha = if (!odoShown) 0f else if (startedOdo != null) odoBlink.value else 1f }
                        .then(if (odoShown) Modifier else Modifier.clearAndSetSemantics {}),
                )
            }
            // Power ボタン
            val pw = s * 0.5f
            Box(Modifier.align(Alignment.Center).size(pw)) {
                Box(Modifier.fillMaxSize().border(5.dp, ringColor, CircleShape))
                ImageButton("btn/power.webp", "運行開始・終了", Modifier.fillMaxSize().padding(6.dp).clip(CircleShape)) {
                    when {
                        running != null -> vm.show(Sheet.EndForm())
                        aa && vehicle?.androidAutoLinked == true -> vm.autoStart()
                        else -> vm.show(Sheet.StartForm)
                    }
                }
                Text(
                    Fmt.elapsed(elapsed), color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
                    fontSize = (s.value * 0.029f).coerceAtLeast(10f).sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter).offset(y = pw * 0.74f),
                )
            }
        }
        // 車両に紐付けた Bluetooth 機器との接続状態: 未接続は黒、接続中は青
        BluetoothBadge(bt, Modifier.align(Alignment.TopStart).padding(6.dp))
    }
}

/** ODO の表示 */
@Composable
private fun MeterText(text: String, fontSize: TextUnit, modifier: Modifier = Modifier) {
    MeterLabel(text, fontSize, modifier.meterFrame())
}

/** TRIP の表示。項目名は左、値は右に寄せ、間は狭くても半角スペース1文字分空ける */
@Composable
private fun TripMeter(label: String, value: String, fontSize: TextUnit) {
    Row(
        Modifier.fillMaxWidth().meterFrame().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        MeterLabel(label, fontSize, Modifier.alignByBaseline())
        MeterLabel(" $value", fontSize, Modifier.alignByBaseline())
    }
}

@Composable
private fun MeterLabel(text: String, fontSize: TextUnit, modifier: Modifier = Modifier) {
    Text(text, modifier, color = Color.White, fontWeight = FontWeight.Bold, fontSize = fontSize, lineHeight = fontSize * 1.25f, maxLines = 1)
}

/** ODO・TRIP の枠(半透明の黒い角丸) */
private fun Modifier.meterFrame() = this
    .background(Color(0x59000000), RoundedCornerShape(10.dp))
    .border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(10.dp))
    .padding(horizontal = 10.dp, vertical = 1.dp)

/** Bluetooth のマーク(24×24) */
private val BluetoothMark: ImageVector by lazy {
    ImageVector.Builder("Bluetooth", 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(
            "M17.71,7.71L12,2h-1v7.59L6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 11,14.41V22h1l5.71,-5.71 -4.3,-4.29 4.3,-4.29z" +
                "M13,5.83l1.88,1.88L13,9.59V5.83zM14.88,16.29L13,18.17v-3.76l1.88,1.88z"
        ),
        fill = SolidColor(Color.Black),
    ).build()
}

/** 車両に紐付けた Bluetooth 機器との接続状態のアイコン。未接続は黒、接続中は青。 */
@Composable
private fun BluetoothBadge(connected: Boolean, modifier: Modifier = Modifier) {
    Icon(
        BluetoothMark,
        contentDescription = if (connected) "車両と Bluetooth 接続中" else "車両と Bluetooth 未接続",
        tint = if (connected) BluetoothBlue else Color.Black,
        modifier = modifier.size(28.dp),
    )
}

private val BluetoothBlue = Color(0xFF0A66FF)

private fun lerpColor(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t, green = a.green + (b.green - a.green) * t, blue = a.blue + (b.blue - a.blue) * t, alpha = 1f,
)

@Composable
private fun MaintenancePage(vm: MainViewModel, onBack: () -> Unit) {
    val items = listOf(
        Triple("btn/fuel.webp", "給油", null),
        Triple("btn/wash.webp", "洗車", jp.aimdrive.log.data.MaintenanceItems.WASH),
        Triple("btn/oil.webp", "オイル交換", jp.aimdrive.log.data.MaintenanceItems.OIL),
        Triple("btn/tire.webp", "タイヤ交換", jp.aimdrive.log.data.MaintenanceItems.TIRE),
        Triple("btn/battery.webp", "バッテリー交換", jp.aimdrive.log.data.MaintenanceItems.BATTERY),
        Triple("btn/garage.webp", "その他整備", jp.aimdrive.log.data.MaintenanceItems.OTHER),
    )
    Column(Modifier.fillMaxSize().padding(14.dp)) {
        SheetHeader("整備記録", "‹ メインへ", "履歴一覧 ›", { vm.show(Sheet.ServiceHistoryList()) }, onBack)
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val cell = minOf(maxWidth / 3.6f, maxHeight / 2.7f)
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                items.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        row.forEach { (img, label, item) ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                ImageButton(img, label, Modifier.size(cell)) {
                                    if (item == null) vm.openFuel() else vm.show(Sheet.MaintenanceForm(item))
                                }
                                Text(label, color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 天気の表示名 → 背景素材の名前(手入力された天気を背景に使うとき用) */
fun weatherKeyOf(label: String) = WeatherKinds.keyOf(label)
