package jp.aimdrive.log.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.BatteryManager
import android.os.Build
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import jp.aimdrive.log.MainActivity
import jp.aimdrive.log.data.AppDatabase
import jp.aimdrive.log.data.TrackPoint
import kotlinx.coroutines.launch

object Permissions {
    fun hasLocation(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    val runtime: Array<String>
        get() = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
        }.toTypedArray()
}

/**
 * 運行中に位置情報を一定間隔で取得して保存する。
 * 充電中は1秒ごと(高精度)、バッテリー駆動中は5秒ごと(バランス)。充電状態が変わったら取得間隔を切り替える。
 */
class DriveTrackingService : LifecycleService() {
    private lateinit var client: FusedLocationProviderClient
    private var driveId: Long = 0
    private var charging: Boolean? = null
    private var lastGood: Location? = null

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val id = driveId
            if (id == 0L) return
            val db = AppDatabase.get(this@DriveTrackingService)
            val points = result.locations
            lifecycleScope.launch {
                for (loc in points) {
                    db.track().insert(TrackPoint(driveId = id, time = loc.time, lat = loc.latitude, lon = loc.longitude, accuracy = if (loc.hasAccuracy()) loc.accuracy else null))
                    // 精度の悪い点は距離の合計に入れない
                    if (loc.hasAccuracy() && loc.accuracy > 100f) continue
                    val prev = lastGood
                    if (prev != null) {
                        val d = prev.distanceTo(loc).toDouble()
                        if (d >= 3.0) {
                            db.drives().addTrackMeters(id, d)
                            lastGood = loc
                        }
                    } else {
                        lastGood = loc
                    }
                }
            }
        }
    }

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            applyRequest(intent.action == Intent.ACTION_POWER_CONNECTED)
        }
    }

    override fun onCreate() {
        super.onCreate()
        client = LocationServices.getFusedLocationProviderClient(this)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(this, powerReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            stopTracking()
            return START_NOT_STICKY
        }
        startInForeground()
        lifecycleScope.launch {
            val db = AppDatabase.get(this@DriveTrackingService)
            val running = db.drives().running()
            if (running == null) {
                stopTracking()
                return@launch
            }
            if (driveId != running.id) {
                driveId = running.id
                lastGood = db.track().last(running.id)?.let { p ->
                    Location("db").apply { latitude = p.lat; longitude = p.lon; time = p.time }
                }
                charging = null
            }
            applyRequest(isCharging())
        }
        return START_STICKY
    }

    private fun isCharging(): Boolean {
        val bm = getSystemService(BATTERY_SERVICE) as BatteryManager
        return bm.isCharging
    }

    @SuppressLint("MissingPermission")
    private fun applyRequest(nowCharging: Boolean) {
        if (driveId == 0L || !Permissions.hasLocation(this)) return
        if (charging == nowCharging) return
        charging = nowCharging
        val req = if (nowCharging) {
            LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L).setMinUpdateIntervalMillis(1000L).build()
        } else {
            LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 5000L)
                .setMinUpdateIntervalMillis(5000L)
                .setMinUpdateDistanceMeters(0f)
                .build()
        }
        client.removeLocationUpdates(callback)
        client.requestLocationUpdates(req, callback, Looper.getMainLooper())
        updateNotification()
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "運行中の記録", NotificationManager.IMPORTANCE_LOW))
        }
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
    }

    private fun notification(): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val mode = when (charging) {
            true -> "充電中・1秒ごとに記録"
            false -> "バッテリー駆動・5秒ごとに記録"
            null -> "位置情報を記録しています"
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("運行中")
            .setContentText(mode)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    private fun stopTracking() {
        client.removeLocationUpdates(callback)
        driveId = 0
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        client.removeLocationUpdates(callback)
        unregisterReceiver(powerReceiver)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "drive"
        private const val NOTIFICATION_ID = 1
        const val ACTION_STOP = "jp.aimdrive.log.STOP"

        fun start(context: Context) {
            if (!Permissions.hasLocation(context)) return
            ContextCompat.startForegroundService(context, Intent(context, DriveTrackingService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, DriveTrackingService::class.java))
        }
    }
}
