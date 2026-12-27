package jp.aimdrive.log

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.car.app.connection.CarConnection
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import jp.aimdrive.log.export.AutoExport
import jp.aimdrive.log.export.Exporter
import jp.aimdrive.log.location.Permissions
import jp.aimdrive.log.ui.LocalDrumHaptic
import jp.aimdrive.log.ui.MainScreen
import jp.aimdrive.log.ui.MainViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Permissions.hasLocation(this)) {
            vm.stopAmbientUpdates()
            vm.startAmbientUpdates()
        }
        vm.carBluetooth.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val settings by vm.settings.collectAsState()
                CompositionLocalProvider(LocalDrumHaptic provides settings.drumHaptic) {
                    MainScreen(vm)
                }
            }
        }
        if (!Permissions.hasLocation(this) || !vm.carBluetooth.hasPermission()) permissionLauncher.launch(Permissions.runtime)

        // 車両との Bluetooth 接続状態(コントローラー部の左上のアイコン)
        vm.carBluetooth.start()

        // Android Auto の接続状態(投影中なら接続中)
        runCatching {
            CarConnection(this).type.observe(this) { type ->
                vm.onAndroidAuto(type == CarConnection.CONNECTION_TYPE_PROJECTION)
            }
        }

        // 古いエクスポートファイルはアプリ起動時に削除する
        Exporter.cleanOldFiles(this)
        // 自動エクスポートの未送信があれば、もう一度予約する
        AutoExport.schedule(this)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.startAmbientUpdates()
                try {
                    kotlinx.coroutines.awaitCancellation()
                } finally {
                    vm.stopAmbientUpdates()
                }
            }
        }
    }
}
