package jp.aimdrive.log.export

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import jp.aimdrive.log.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Microsoft のサインイン画面(ブラウザ)からの戻り先。接続を済ませてメイン画面に戻る。 */
class OneDriveAuthActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data
        if (uri == null) {
            finish()
            return
        }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { OneDrive.get(applicationContext).finishSignIn(uri) } }
            val msg = when (result.exceptionOrNull()) {
                null -> {
                    AutoExport.onOneDriveConnected(applicationContext)
                    "OneDrive に接続しました"
                }
                is OneDriveAuthException -> "OneDrive に接続しませんでした"
                else -> "OneDrive に接続できませんでした。通信を確かめて、もう一度お試しください"
            }
            Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
            startActivity(
                Intent(this@OneDriveAuthActivity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
            finish()
        }
    }
}
