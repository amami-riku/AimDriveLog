package jp.aimdrive.log.export

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** サインインが切れた・取り消されたとき。もう一度サインインするまで直らない。 */
class OneDriveAuthException(message: String) : IOException(message)

/** それ以外の失敗。[status] は HTTP の状態コード。 */
class OneDriveHttpException(val status: Int, message: String) : IOException(message)

data class OneDriveTokens(val access: String, val refresh: String?, val expiresInSec: Long)

/**
 * Microsoft のサインイン(認可コード+PKCE)と Microsoft Graph の呼び出し。端末の機能には依存しない。
 *
 * 権限は Files.ReadWrite.AppFolder(OneDrive の中の、このアプリ専用フォルダだけ)に絞る。
 * スマホのアプリはクライアントシークレットを安全に持てないため、使わない。
 */
class OneDriveApi(
    private val clientId: String,
    private val authBase: String = "https://login.microsoftonline.com/consumers/oauth2/v2.0",
    private val graphBase: String = "https://graph.microsoft.com/v1.0",
) {
    fun authorizeUrl(state: String, verifier: String) = "$authBase/authorize?" + form(
        "client_id" to clientId,
        "response_type" to "code",
        "redirect_uri" to REDIRECT_URI,
        "response_mode" to "query",
        "scope" to SCOPE,
        "state" to state,
        "code_challenge" to challenge(verifier),
        "code_challenge_method" to "S256",
        "prompt" to "select_account",
    )

    fun exchangeCode(code: String, verifier: String) = token(
        "client_id" to clientId,
        "grant_type" to "authorization_code",
        "code" to code,
        "redirect_uri" to REDIRECT_URI,
        "code_verifier" to verifier,
        "scope" to SCOPE,
    )

    fun refresh(refreshToken: String) = token(
        "client_id" to clientId,
        "grant_type" to "refresh_token",
        "refresh_token" to refreshToken,
        "scope" to SCOPE,
    )

    /** アプリ専用フォルダの名前(なければこの呼び出しで作られる) */
    fun appFolderName(access: String): String =
        JSONObject(graph("GET", "/me/drive/special/approot", access)).optString("name").ifEmpty { "AimDriveLog" }

    /** アプリ専用フォルダに置く。同じ名前があれば置き換えるので、やり直しても二重にならない。 */
    fun upload(access: String, file: File, mime: String) {
        graph("PUT", "/me/drive/special/approot:/${encode(file.name)}:/content", access, file.readBytes(), mime)
    }

    private fun token(vararg params: Pair<String, String>): OneDriveTokens {
        val (status, body) = request("POST", "$authBase/token", form(*params).toByteArray(), "application/x-www-form-urlencoded", null)
        val json = runCatching { JSONObject(body) }.getOrNull()
        if (status !in 200..299) {
            val error = json?.optString("error").orEmpty()
            if (error == "invalid_grant" || error == "interaction_required") throw OneDriveAuthException(error)
            throw OneDriveHttpException(status, error)
        }
        val access = json?.optString("access_token").orEmpty()
        if (access.isEmpty()) throw OneDriveHttpException(status, "no access_token")
        return OneDriveTokens(access, json!!.optString("refresh_token").ifEmpty { null }, json.optLong("expires_in", 3600))
    }

    private fun graph(method: String, path: String, access: String, body: ByteArray? = null, mime: String? = null): String {
        val (status, text) = request(method, graphBase + path, body, mime, access)
        if (status == 401) throw OneDriveAuthException("401")
        if (status !in 200..299) throw OneDriveHttpException(status, "$method $status")
        return text
    }

    private fun request(method: String, url: String, body: ByteArray?, mime: String?, access: String?): Pair<Int, String> {
        val con = URL(url).openConnection() as HttpURLConnection
        try {
            con.requestMethod = method
            con.connectTimeout = 15_000
            con.readTimeout = 60_000
            con.setRequestProperty("Accept", "application/json")
            if (access != null) con.setRequestProperty("Authorization", "Bearer $access")
            if (body != null) {
                con.doOutput = true
                con.setRequestProperty("Content-Type", mime)
                con.outputStream.use { it.write(body) }
            }
            val status = con.responseCode
            val stream = if (status >= 400) con.errorStream else con.inputStream
            return status to (stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "")
        } finally {
            con.disconnect()
        }
    }

    companion object {
        /** Microsoft Entra のアプリ登録(モバイル アプリケーションとデスクトップ アプリケーション)にも同じものを登録する */
        const val REDIRECT_URI = "jp.aimdrive.log://onedrive-auth"
        private const val SCOPE = "https://graph.microsoft.com/Files.ReadWrite.AppFolder offline_access"

        private fun base64Url(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)

        /** state と PKCE の code_verifier に使う、推測できない文字列(43文字) */
        fun randomToken(): String = base64Url(ByteArray(32).also { SecureRandom().nextBytes(it) })

        fun challenge(verifier: String): String =
            base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

        fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        private fun form(vararg params: Pair<String, String>) =
            params.joinToString("&") { (k, v) -> "$k=${encode(v)}" }
    }
}
