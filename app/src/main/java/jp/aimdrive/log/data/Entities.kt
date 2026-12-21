package jp.aimdrive.log.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** 車両情報(最大5件)。仕様: 機能詳細/車両情報の管理.md */
@Entity(tableName = "vehicles")
data class Vehicle(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val maker: String = "",
    val name: String = "",
    val plate: String = "",
    val chassisNo: String = "",
    val modelYear: Int? = null,
    /** アプリ内に保存した車両画像のファイル名(filesDir/vehicles/)。null は既定の画像。 */
    val imageFile: String? = null,
    /** Android Auto との紐づけ。true のとき、Android Auto 接続中は入力画面なしで運行開始を記録できる。 */
    val androidAutoLinked: Boolean = false,
    /** 紐付けた Bluetooth 機器(カーナビ・カーオーディオ)のアドレス。null は紐付けなし。 */
    val btAddress: String? = null,
    /** 紐付けた Bluetooth 機器の表示名 */
    val btName: String? = null,
)

/**
 * 運行情報(運行開始記録+運行終了記録で1件)。仕様: 機能詳細/運行情報の管理.md
 * 終了記録がない(endAt == null)のは運行中。
 */
@Entity(
    tableName = "drives",
    foreignKeys = [ForeignKey(entity = Vehicle::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId"), Index("startAt")],
)
data class Drive(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    // 運行開始記録
    val startAt: Long,
    val startLat: Double? = null,
    val startLon: Double? = null,
    val startAddress: String = "",
    val startName: String = "",
    val startWeather: String = "",
    val startTemp: Int? = null,
    val startOdo: Int = 0,
    // 運行終了記録
    val endAt: Long? = null,
    val endLat: Double? = null,
    val endLon: Double? = null,
    val endAddress: String = "",
    val endName: String = "",
    val endWeather: String = "",
    val endTemp: Int? = null,
    val endOdo: Int? = null,
    /** 運行中に取得した位置情報の直線距離の合計(m)。終了ODOの初期値に使う。 */
    @ColumnInfo(defaultValue = "0") val trackMeters: Double = 0.0,
    /** CSV・Excel に書き出した日時。null は未エクスポート。 */
    val exportedAt: Long? = null,
    /**
     * 運行終了後の自動エクスポートで保存先フォルダへ書き出した日時。null は未送信。
     * 手動の「未エクスポートの記録だけ」では書き出し済みとして扱うが、「前回分を戻す」の対象にはしない。
     */
    val autoExportedAt: Long? = null,
) {
    val running: Boolean get() = endAt == null
    val distanceKm: Int? get() = endOdo?.let { it - startOdo }
    val minutes: Long? get() = endAt?.let { (it - startAt) / 60000 }
}

/** 運行中に一定間隔で取得した位置情報(走行ルート)。 */
@Entity(
    tableName = "track_points",
    foreignKeys = [ForeignKey(entity = Drive::class, parentColumns = ["id"], childColumns = ["driveId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("driveId")],
)
data class TrackPoint(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val driveId: Long,
    val time: Long,
    val lat: Double,
    val lon: Double,
    val accuracy: Float? = null,
)

/** 整備記録。仕様: 機能詳細/整備情報の管理.md */
@Entity(
    tableName = "maintenance",
    foreignKeys = [ForeignKey(entity = Vehicle::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class Maintenance(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    /** 整備年月日(その日の 0:00 のエポックミリ秒) */
    val date: Long,
    val odo: Int? = null,
    val item: String,
    val note: String = "",
    /** CSV・Excel に書き出した日時。null は未エクスポート。 */
    val exportedAt: Long? = null,
)

/** 給油記録。仕様: 機能詳細/整備情報の管理.md */
@Entity(
    tableName = "fuel",
    foreignKeys = [ForeignKey(entity = Vehicle::class, parentColumns = ["id"], childColumns = ["vehicleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("vehicleId")],
)
data class Fuel(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: Long,
    val date: Long,
    val place: String = "",
    val odo: Int? = null,
    val gasType: String = "レギュラー",
    /** 給油量(L)。小数点第2位まで。 */
    val liters: Double? = null,
    /** ガソリン単価(円/L) */
    val unitPrice: Double? = null,
    /** CSV・Excel に書き出した日時。null は未エクスポート。 */
    val exportedAt: Long? = null,
) {
    /** 金額(円) = 給油量 × 単価、円未満四捨五入 */
    val amountYen: Long? get() = if (liters != null && unitPrice != null) Math.round(liters * unitPrice) else null
}

object MaintenanceItems {
    const val WASH = "洗車"
    const val OIL = "オイル交換"
    const val BATTERY = "バッテリー交換"
    const val TIRE = "タイヤ交換"
    const val OTHER = "その他の整備"
    val all = listOf(WASH, OIL, BATTERY, TIRE, OTHER)
}

object GasTypes {
    val all = listOf("レギュラー", "ハイオク")
}

const val MAX_VEHICLES = 5
const val MAX_ODO = 999_999
