package jp.aimdrive.log.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles ORDER BY id")
    fun observeAll(): Flow<List<Vehicle>>

    @Query("SELECT * FROM vehicles ORDER BY id")
    suspend fun all(): List<Vehicle>

    @Query("SELECT * FROM vehicles WHERE id = :id")
    suspend fun get(id: Long): Vehicle?

    @Query("SELECT COUNT(*) FROM vehicles")
    suspend fun count(): Int

    @Insert
    suspend fun insert(v: Vehicle): Long

    @Update
    suspend fun update(v: Vehicle)

    /** 関連する運行記録・整備記録・給油記録は外部キーの CASCADE で一緒に消える。 */
    @Delete
    suspend fun delete(v: Vehicle)
}

@Dao
interface DriveDao {
    @Query("SELECT * FROM drives WHERE endAt IS NULL ORDER BY startAt DESC LIMIT 1")
    fun observeRunning(): Flow<Drive?>

    @Query("SELECT * FROM drives WHERE endAt IS NULL ORDER BY startAt DESC LIMIT 1")
    suspend fun running(): Drive?

    @Query("SELECT * FROM drives WHERE id = :id")
    suspend fun get(id: Long): Drive?

    @Query("SELECT * FROM drives WHERE id = :id")
    fun observe(id: Long): Flow<Drive?>

    @Query("SELECT * FROM drives WHERE vehicleId = :vehicleId AND endAt IS NOT NULL ORDER BY endAt DESC LIMIT 1")
    suspend fun lastFinished(vehicleId: Long): Drive?

    @Query("SELECT * FROM drives WHERE vehicleId = :vehicleId AND endAt IS NOT NULL ORDER BY endAt DESC LIMIT 1")
    fun observeLastFinished(vehicleId: Long): Flow<Drive?>

    @Query("SELECT * FROM drives WHERE vehicleId = :vehicleId AND startAt >= :from AND startAt < :to ORDER BY startAt")
    fun observeRange(vehicleId: Long, from: Long, to: Long): Flow<List<Drive>>

    /** 期間内の運行(終了済み)。vehicleId が null ならすべての車両。onlyNew なら未エクスポートだけ。 */
    @Query("SELECT * FROM drives WHERE (:vehicleId IS NULL OR vehicleId = :vehicleId) AND endAt IS NOT NULL AND startAt >= :from AND startAt < :to AND (:onlyNew = 0 OR (exportedAt IS NULL AND autoExportedAt IS NULL)) ORDER BY startAt")
    suspend fun finishedRange(vehicleId: Long?, from: Long, to: Long, onlyNew: Boolean): List<Drive>

    @Query("UPDATE drives SET exportedAt = :at WHERE id IN (:ids)")
    suspend fun markExported(ids: List<Long>, at: Long)

    /** 自動エクスポートで書き出した印(「前回分を戻す」では外さない) */
    @Query("UPDATE drives SET autoExportedAt = :at WHERE id = :id")
    suspend fun markAutoExported(id: Long, at: Long)

    @Query("SELECT MAX(exportedAt) FROM drives")
    suspend fun lastExportedAt(): Long?

    @Query("UPDATE drives SET exportedAt = NULL WHERE exportedAt = :at")
    suspend fun unmarkExported(at: Long)

    /** 同じ住所で最後に使った名称(開始・終了のどちらでも)。 */
    @Query(
        """SELECT name FROM (
            SELECT startName AS name, startAt AS t FROM drives WHERE startAddress = :address AND startName != ''
            UNION ALL
            SELECT endName AS name, endAt AS t FROM drives WHERE endAddress = :address AND endName != '' AND endAt IS NOT NULL
        ) ORDER BY t DESC LIMIT 1"""
    )
    suspend fun lastNameForAddress(address: String): String?

    @Insert
    suspend fun insert(d: Drive): Long

    @Update
    suspend fun update(d: Drive)

    @Delete
    suspend fun delete(d: Drive)

    @Query("UPDATE drives SET trackMeters = trackMeters + :meters WHERE id = :id")
    suspend fun addTrackMeters(id: Long, meters: Double)
}

@Dao
interface TrackDao {
    @Insert
    suspend fun insert(p: TrackPoint)

    @Query("SELECT * FROM track_points WHERE driveId = :driveId ORDER BY time")
    suspend fun forDrive(driveId: Long): List<TrackPoint>

    @Query("SELECT * FROM track_points WHERE driveId = :driveId ORDER BY time DESC LIMIT 1")
    suspend fun last(driveId: Long): TrackPoint?

    @Query("SELECT COUNT(*) FROM track_points WHERE driveId = :driveId")
    suspend fun count(driveId: Long): Int
}

@Dao
interface MaintenanceDao {
    @Query("SELECT * FROM maintenance WHERE vehicleId = :vehicleId AND item = :item ORDER BY date DESC, id DESC LIMIT 1")
    fun observeLatest(vehicleId: Long, item: String): Flow<Maintenance?>

    @Query("SELECT * FROM maintenance WHERE vehicleId = :vehicleId AND item = :item ORDER BY date DESC, id DESC")
    fun observeItem(vehicleId: Long, item: String): Flow<List<Maintenance>>

    @Query("SELECT * FROM maintenance WHERE vehicleId = :vehicleId ORDER BY date DESC, id DESC")
    fun observe(vehicleId: Long): Flow<List<Maintenance>>

    @Query("SELECT * FROM maintenance WHERE id = :id")
    suspend fun get(id: Long): Maintenance?

    @Query("SELECT * FROM maintenance WHERE (:vehicleId IS NULL OR vehicleId = :vehicleId) AND date >= :from AND date < :to AND (:onlyNew = 0 OR exportedAt IS NULL) ORDER BY date, id")
    suspend fun range(vehicleId: Long?, from: Long, to: Long, onlyNew: Boolean): List<Maintenance>

    @Query("UPDATE maintenance SET exportedAt = :at WHERE id IN (:ids)")
    suspend fun markExported(ids: List<Long>, at: Long)

    @Query("SELECT MAX(exportedAt) FROM maintenance")
    suspend fun lastExportedAt(): Long?

    @Query("UPDATE maintenance SET exportedAt = NULL WHERE exportedAt = :at")
    suspend fun unmarkExported(at: Long)

    @Insert
    suspend fun insert(m: Maintenance): Long

    @Update
    suspend fun update(m: Maintenance)

    @Delete
    suspend fun delete(m: Maintenance)
}

@Dao
interface FuelDao {
    @Query("SELECT * FROM fuel WHERE vehicleId = :vehicleId ORDER BY date DESC, id DESC LIMIT 1")
    fun observeLatest(vehicleId: Long): Flow<Fuel?>

    @Query("SELECT * FROM fuel WHERE vehicleId = :vehicleId ORDER BY date DESC, id DESC")
    fun observe(vehicleId: Long): Flow<List<Fuel>>

    @Query("SELECT * FROM fuel WHERE id = :id")
    suspend fun get(id: Long): Fuel?

    @Query("SELECT * FROM fuel WHERE (:vehicleId IS NULL OR vehicleId = :vehicleId) AND date >= :from AND date < :to AND (:onlyNew = 0 OR exportedAt IS NULL) ORDER BY date, id")
    suspend fun range(vehicleId: Long?, from: Long, to: Long, onlyNew: Boolean): List<Fuel>

    @Query("UPDATE fuel SET exportedAt = :at WHERE id IN (:ids)")
    suspend fun markExported(ids: List<Long>, at: Long)

    @Query("SELECT MAX(exportedAt) FROM fuel")
    suspend fun lastExportedAt(): Long?

    @Query("UPDATE fuel SET exportedAt = NULL WHERE exportedAt = :at")
    suspend fun unmarkExported(at: Long)

    @Insert
    suspend fun insert(f: Fuel): Long

    @Update
    suspend fun update(f: Fuel)

    @Delete
    suspend fun delete(f: Fuel)
}

@Database(
    entities = [Vehicle::class, Drive::class, TrackPoint::class, Maintenance::class, Fuel::class],
    version = 4,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun vehicles(): VehicleDao
    abstract fun drives(): DriveDao
    abstract fun track(): TrackDao
    abstract fun maintenance(): MaintenanceDao
    abstract fun fuel(): FuelDao

    companion object {
        /** 1→2: 車両に Bluetooth 機器の紐付けを追加 */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vehicles ADD COLUMN btAddress TEXT")
                db.execSQL("ALTER TABLE vehicles ADD COLUMN btName TEXT")
            }
        }

        /** 2→3: 運行・整備・給油に書き出し済みの日時を追加(未エクスポート分だけ書き出すため) */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE drives ADD COLUMN exportedAt INTEGER")
                db.execSQL("ALTER TABLE maintenance ADD COLUMN exportedAt INTEGER")
                db.execSQL("ALTER TABLE fuel ADD COLUMN exportedAt INTEGER")
            }
        }

        /** 3→4: 運行に自動エクスポートで書き出した日時を追加 */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE drives ADD COLUMN autoExportedAt INTEGER")
            }
        }

        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "aimdrivelog.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        db.execSQL("PRAGMA foreign_keys = ON")
                    }
                })
                .build().also { instance = it }
        }
    }
}
