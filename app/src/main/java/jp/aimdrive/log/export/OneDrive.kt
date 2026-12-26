package jp.aimdrive.log.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import jp.aimdrive.log.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * OneDrive との接続(サインインの状態)。
 *
 * 更新トークンは Android Keystore の鍵で暗号化して保存する。鍵は端末の外に出ないので、
 * バックアップから別の端末に復元したときは未接続に戻る。
 */
class OneDrive private constructor(context: Context) {
    private val sp = context.getSharedPreferences("onedrive", Context.MODE_PRIVATE)
    private val api = OneDriveApi(BuildConfig.ONEDRIVE_CLIENT_ID)
    private var access: String? = null
    private var accessUntil = 0L

    private val folderState = MutableStateFlow(if (loadRefresh() != null) sp.getString("folder", null) else null)
    /** 接続中なら保存先(アプリ専用フォルダ)の名前。null は未接続。 */
    val folder: StateFlow<String?> = folderState.asStateFlow()

    /** ブラウザで Microsoft のサインイン画面を開く。結果は [OneDriveAuthActivity] に戻る。 */
    fun startSignIn(from: Context) {
        val state = OneDriveApi.randomToken()
        val verifier = OneDriveApi.randomToken()
        // ブラウザを開いている間にアプリが終了しても続けられるよう保存しておく
        sp.edit().putString("state", state).putString("verifier", verifier).commit()
        from.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(api.authorizeUrl(state, verifier))))
    }

    /** サインイン画面から戻った URI を受けて接続する(通信するのでバックグラウンドで呼ぶ) */
    @Synchronized
    fun finishSignIn(uri: Uri) {
        val state = sp.getString("state", null)
        val verifier = sp.getString("verifier", null)
        // 自分が始めたサインインの続きでなければ受け付けない
        if (state == null || verifier == null || uri.getQueryParameter("state") != state) throw OneDriveAuthException("state")
        sp.edit().remove("state").remove("verifier").commit()
        val code = uri.getQueryParameter("code") ?: throw OneDriveAuthException(uri.getQueryParameter("error") ?: "no code")
        val t = api.exchangeCode(code, verifier)
        val refresh = t.refresh ?: throw OneDriveAuthException("no refresh_token")
        val name = api.appFolderName(t.access)
        sp.edit().putString("refresh", encrypt(refresh)).putString("folder", name).commit()
        keep(t)
        folderState.value = name
    }

    @Synchronized
    fun upload(file: File, mime: String) {
        try {
            api.upload(accessToken(), file, mime)
        } catch (e: OneDriveAuthException) {
            // 期限前に無効になったアクセストークンかもしれないので、1回だけ取り直す
            access = null
            api.upload(accessToken(), file, mime)
        }
    }

    @Synchronized
    fun disconnect() {
        access = null
        sp.edit().clear().commit()
        folderState.value = null
    }

    private fun accessToken(): String {
        access?.let { if (System.currentTimeMillis() < accessUntil) return it }
        val refresh = loadRefresh() ?: throw OneDriveAuthException("not connected")
        val t = api.refresh(refresh)
        t.refresh?.let { sp.edit().putString("refresh", encrypt(it)).commit() }
        keep(t)
        return t.access
    }

    private fun keep(t: OneDriveTokens) {
        access = t.access
        accessUntil = System.currentTimeMillis() + (t.expiresInSec - 120) * 1000
    }

    private fun loadRefresh(): String? = sp.getString("refresh", null)?.let { runCatching { decrypt(it) }.getOrNull() }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    private fun encrypt(s: String): String {
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(s.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(s: String): String {
        val b = Base64.decode(s, Base64.NO_WRAP)
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, IV_SIZE)) }
        return String(c.doFinal(b, IV_SIZE, b.size - IV_SIZE))
    }

    companion object {
        private const val KEY = "onedrive"
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val IV_SIZE = 12

        /** Microsoft のアプリ登録の ID がビルドに入っているか(gradle.properties の onedriveClientId) */
        val available: Boolean get() = BuildConfig.ONEDRIVE_CLIENT_ID.isNotEmpty()

        @Volatile private var instance: OneDrive? = null
        fun get(context: Context): OneDrive = instance ?: synchronized(this) {
            instance ?: OneDrive(context.applicationContext).also { instance = it }
        }
    }
}
