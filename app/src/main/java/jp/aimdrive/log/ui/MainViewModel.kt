package jp.aimdrive.log.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import jp.aimdrive.log.bluetooth.CarBluetooth
import jp.aimdrive.log.data.AppDatabase
import jp.aimdrive.log.data.AppSettings
import jp.aimdrive.log.data.Drive
import jp.aimdrive.log.data.Prefs
import jp.aimdrive.log.data.ServiceGuide
import jp.aimdrive.log.data.ServiceKind
import jp.aimdrive.log.data.ServiceLast
import jp.aimdrive.log.data.ServiceStatus
import jp.aimdrive.log.data.Vehicle
import jp.aimdrive.log.export.AutoExport
import jp.aimdrive.log.location.Ambient
import jp.aimdrive.log.location.DriveTrackingService
import jp.aimdrive.log.location.Prefectures
import jp.aimdrive.log.location.Weather
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 画面に重ねて出す入力画面・一覧など。 */
sealed interface Sheet {
    data object StartForm : Sheet
    /** thenFuel は、運行終了を記録したら続けて給油記録の入力画面を開く */
    data class EndForm(val thenFuel: Boolean = false) : Sheet
    data class DayList(val dayStart: Long) : Sheet
    /** 1か月分の運行履歴の一覧。ym は 年×12+月(0〜11) */
    data class MonthList(val ym: Int) : Sheet
    /** back は編集を終えたら戻る一覧 */
    data class EditDrive(val driveId: Long, val back: Sheet?) : Sheet
    data object Settings : Sheet
    data object Vehicles : Sheet
    data class VehicleEdit(val vehicleId: Long?) : Sheet
    /** 整備履歴の一覧。item は絞り込む項目名、year は絞り込む年(null はすべて)。 */
    data class ServiceHistoryList(val item: String? = null, val year: Int? = null) : Sheet
    /** editId を渡すと、その記録の編集だけをして back に戻る(整備履歴の一覧から開いたとき) */
    data class MaintenanceForm(val item: String, val editId: Long? = null, val back: Sheet? = null) : Sheet
    /** odo は新しい記録の給油時ODO の初期値(null は前回運行終了時の ODO) */
    data class FuelForm(val editId: Long? = null, val back: Sheet? = null, val odo: Int? = null) : Sheet
    data object Export : Sheet
    data class Report(val driveId: Long, val back: Sheet?) : Sheet
    data object Licenses : Sheet
}

/** 運行開始・終了記録の入力中の値。 */
data class DriveDraft(
    val at: Long = System.currentTimeMillis(),
    val lat: Double? = null,
    val lon: Double? = null,
    val address: String = "",
    val name: String = "",
    val weather: String = "",
    val temp: Int? = null,
    val odo: Int = 0,
    /** 住所・天気を取得中 */
    val loading: Boolean = true,
)

/** 現在地まわりの情報(背景の都道府県・天気、画面下の住所と気温)。 */
data class AmbientState(
    val lat: Double? = null,
    val lon: Double? = null,
    val address: String = "",
    val prefCode: String = "none",
    val weather: Weather? = null,
    /** 現在地と天気を一度でも調べ終えたか(取れなかった場合も true)。false の間は背景を出さずに待つ。 */
    val resolved: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    val db = AppDatabase.get(app)
    val prefs = Prefs.get(app)
    val settings: StateFlow<AppSettings> = prefs.settings

    val vehicles: StateFlow<List<Vehicle>> = db.vehicles().observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 表示中の車両 */
    val vehicle: StateFlow<Vehicle?> = combine(vehicles, settings) { list, s ->
        list.firstOrNull { it.id == s.vehicleId } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** 選択中の車両に紐付けた Bluetooth 機器と接続しているか */
    val bluetooth: StateFlow<Boolean> by lazy {
        combine(vehicle, carBluetooth.connected) { v, set -> v?.btAddress != null && v.btAddress in set }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    }

    val running: StateFlow<Drive?> = db.drives().observeRunning()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** 停止中に表示する ODO(前回の運行終了時の ODO) */
    val currentOdo: StateFlow<Int> = vehicle.flatMapLatest { v ->
        if (v == null) flowOf(null) else db.drives().observeLastFinished(v.id)
    }.map { it?.endOdo ?: 0 }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /** 運行中も含めた今の ODO。運行中は開始 ODO + 走った距離。 */
    private val liveOdo = combine(vehicle, running, currentOdo) { v, r, odo ->
        if (r != null && r.vehicleId == v?.id) r.startOdo + (r.trackMeters / 1000).toInt() else odo
    }

    /** 給油・オイル・タイヤ・バッテリーの、前回からの走行距離・期間と目安の状態 */
    val service: StateFlow<List<ServiceStatus>> = combine(
        vehicle.flatMapLatest { v ->
            if (v == null) flowOf(emptyMap<ServiceKind, ServiceLast?>())
            else combine(ServiceKind.entries.map { k ->
                if (k.item == null) db.fuel().observeLatest(v.id).map { f -> k to f?.let { ServiceLast(it.date, it.odo) } }
                else db.maintenance().observeLatest(v.id, k.item).map { m -> k to m?.let { ServiceLast(it.date, it.odo) } }
            }) { it.toMap() }
        },
        liveOdo,
        settings,
        // 期間の判定は1時間ごとに見直す
        flow { while (true) { emit(Unit); delay(3_600_000L) } },
    ) { last, odo, s, _ ->
        val now = System.currentTimeMillis()
        ServiceKind.entries.map { k -> ServiceGuide.status(k, last[k], odo, now, s.serviceLimits[k] ?: k.standard) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 運行中TRIP: 運行開始後に走った距離の概算(m)。運行していないとき(ほかの車両の運行中も)は null。 */
    val driveTrip: StateFlow<Double?> = combine(vehicle, running) { v, r -> r?.takeIf { it.vehicleId == v?.id }?.trackMeters }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** 給油後TRIP: 前回給油後の走行距離(km)。今の ODO − 前回給油時の ODO。給油記録がないときは null。 */
    val trip: StateFlow<Int?> = service.map { list -> list.firstOrNull { it.kind == ServiceKind.FUEL }?.km }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _ambient = MutableStateFlow(AmbientState())
    val ambient: StateFlow<AmbientState> = _ambient.asStateFlow()

    private val _sheet = MutableStateFlow<Sheet?>(null)
    val sheet: StateFlow<Sheet?> = _sheet.asStateFlow()

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    private val _androidAuto = MutableStateFlow(false)
    /** Android Auto に接続中か */
    val androidAuto: StateFlow<Boolean> = _androidAuto.asStateFlow()

    /** 運行開始直後に明滅させて見せる開始 ODO(見せ終わったら null) */
    val startedOdo = MutableStateFlow<Int?>(null)

    /** Bluetooth の接続状態の見張り */
    val carBluetooth = CarBluetooth(app)

    /** 道路の位置・傾きを調整中か */
    val adjustingRoad = MutableStateFlow(false)

    private var ambientJob: Job? = null

    init {
        viewModelScope.launch {
            if (db.vehicles().count() == 0) {
                val id = db.vehicles().insert(Vehicle(name = "マイカー"))
                prefs.update { it.copy(vehicleId = id) }
            }
            if (db.drives().running() != null) DriveTrackingService.start(getApplication())
        }
    }

    override fun onCleared() {
        carBluetooth.stop()
        super.onCleared()
    }

    fun show(s: Sheet?) { _sheet.value = s }

    /**
     * Android Auto の接続状態が変わったとき。
     * 運行中に切れたら運行終了記録の入力画面を出す。その画面を出している間に再接続したら、入力をやめてコントロール画面に戻す。
     */
    fun onAndroidAuto(connected: Boolean) {
        val was = _androidAuto.value
        _androidAuto.value = connected
        if (was == connected) return
        if (!connected) {
            // 給油のために運行終了記録を入力しているところなら、そのまま続ける
            if (running.value != null && _sheet.value !is Sheet.EndForm) show(Sheet.EndForm())
        } else if (_sheet.value == Sheet.EndForm()) {
            show(null)
        }
    }
    fun toast(msg: String) { _toast.value = msg }
    fun toastShown() { _toast.value = null }

    /** 現在地・住所・天気を取り直す。運行中は5分ごとに繰り返す。 */
    fun startAmbientUpdates() {
        if (ambientJob?.isActive == true) return
        ambientJob = viewModelScope.launch {
            while (isActive) {
                refreshAmbient()
                delay(if (running.value != null) 5 * 60_000L else 15 * 60_000L)
            }
        }
    }

    fun stopAmbientUpdates() {
        ambientJob?.cancel()
        ambientJob = null
    }

    suspend fun refreshAmbient(): AmbientState {
        val ctx = getApplication<Application>()
        val loc = Ambient.currentLocation(ctx)
        if (loc == null) {
            _ambient.value = _ambient.value.copy(resolved = true)
            return _ambient.value
        }
        // 背景を早く出せるよう、住所と天気は同時に取る
        val (addr, wx) = coroutineScope {
            val a = async { Ambient.address(ctx, loc.latitude, loc.longitude) }
            val w = async { Ambient.weather(loc.latitude, loc.longitude) }
            a.await() to (w.await() ?: _ambient.value.weather)
        }
        val st = AmbientState(
            lat = loc.latitude, lon = loc.longitude,
            address = addr.ifEmpty { _ambient.value.address },
            prefCode = if (addr.isNotEmpty()) Prefectures.codeOf(addr) else _ambient.value.prefCode,
            weather = wx,
            resolved = true,
        )
        _ambient.value = st
        return st
    }

    // ---------- 運行開始・終了 ----------

    /** 運行開始記録の初期値。ODO は前回運行終了時の ODO(なければ 0)。 */
    suspend fun startDraft(): DriveDraft {
        val v = vehicle.value
        val odo = v?.let { db.drives().lastFinished(it.id)?.endOdo } ?: 0
        return DriveDraft(odo = odo)
    }

    /** 運行終了記録の初期値。ODO は開始 ODO + 運行中の直線距離の合計。 */
    suspend fun endDraft(): DriveDraft {
        val d = running.value ?: db.drives().running()
        val odo = if (d != null) d.startOdo + Math.round(d.trackMeters / 1000.0).toInt() else 0
        return DriveDraft(odo = odo.coerceAtMost(jp.aimdrive.log.data.MAX_ODO))
    }

    /** 現在地・住所・名称・天気・気温を取って draft を埋める。 */
    suspend fun fillLocation(d: DriveDraft): DriveDraft {
        val a = refreshAmbient()
        val name = if (a.address.isNotEmpty()) db.drives().lastNameForAddress(a.address) ?: "" else ""
        return d.copy(
            lat = a.lat, lon = a.lon, address = a.address,
            name = d.name.ifEmpty { name },
            weather = a.weather?.label ?: d.weather,
            temp = a.weather?.tempC ?: d.temp,
            loading = false,
        )
    }

    suspend fun lastNameFor(address: String): String? = db.drives().lastNameForAddress(address)

    fun startDrive(d: DriveDraft) {
        val v = vehicle.value ?: return
        viewModelScope.launch {
            if (db.drives().running() != null) return@launch
            db.drives().insert(
                Drive(
                    vehicleId = v.id, startAt = d.at, startLat = d.lat, startLon = d.lon,
                    startAddress = d.address, startName = d.name, startWeather = d.weather, startTemp = d.temp, startOdo = d.odo,
                )
            )
            DriveTrackingService.start(getApplication())
            show(null)
            startedOdo.value = d.odo
            stopAmbientUpdates(); startAmbientUpdates()
        }
    }

    /** Android Auto 接続中: 入力画面なしで運行開始を記録する。 */
    fun autoStart() {
        viewModelScope.launch {
            val draft = fillLocation(startDraft())
            startDrive(draft)
            toast("運行開始を自動で記録しました")
        }
    }

    /** 給油記録を付ける。表示中の車両で運行中なら、先に運行終了記録を入力してもらう。 */
    fun openFuel() {
        val r = running.value
        show(if (r != null && r.vehicleId == vehicle.value?.id) Sheet.EndForm(thenFuel = true) else Sheet.FuelForm())
    }

    /** 運行終了を記録する。thenFuel なら、続けて給油記録の入力画面を開く。 */
    fun endDrive(d: DriveDraft, thenFuel: Boolean = false) {
        viewModelScope.launch {
            val r = db.drives().running() ?: return@launch
            db.drives().update(
                r.copy(
                    endAt = d.at, endLat = d.lat, endLon = d.lon, endAddress = d.address, endName = d.name,
                    endWeather = d.weather, endTemp = d.temp, endOdo = d.odo,
                )
            )
            DriveTrackingService.stop(getApplication())
            startedOdo.value = null
            show(if (thenFuel) Sheet.FuelForm(odo = d.odo) else null)
            // 記録はアプリ内に保存済み。設定がオンなら CSV と走行レポートを保存先フォルダへ書き出す(オフラインなら後で)
            AutoExport.onDriveFinished(getApplication(), r.id)
        }
    }

    fun updateDrive(d: Drive, after: Sheet? = null) {
        viewModelScope.launch {
            db.drives().update(d)
            show(after)
            toast("保存しました")
        }
    }

    fun deleteDrive(d: Drive, after: Sheet?) {
        viewModelScope.launch {
            db.drives().delete(d)
            if (d.running) DriveTrackingService.stop(getApplication())
            show(after)
            toast("削除しました")
        }
    }

    // ---------- 設定 ----------
    fun updateSettings(f: (AppSettings) -> AppSettings) = prefs.update(f)

    fun cycleTheme(dir: Int) {
        val order = listOf("real", "pop", "modern", "none")
        val cur = order.indexOf(settings.value.theme).let { if (it < 0) 0 else it }
        val next = order[(cur + dir + order.size) % order.size]
        prefs.update { it.copy(theme = next) }
    }
}
