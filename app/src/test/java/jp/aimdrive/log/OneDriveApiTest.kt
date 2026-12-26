package jp.aimdrive.log

import jp.aimdrive.log.export.OneDriveApi
import jp.aimdrive.log.export.OneDriveAuthException
import jp.aimdrive.log.export.OneDriveHttpException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.DataInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class OneDriveApiTest {
    private class Req(val method: String, val path: String, val auth: String?, val type: String?, val body: String)

    private lateinit var server: ServerSocket
    private lateinit var api: OneDriveApi
    private val requests = CopyOnWriteArrayList<Req>()
    @Volatile private var status = 200
    @Volatile private var reply = "{}"

    /** 受けた要求を記録し、決めた返事をするだけの HTTP サーバー */
    @Before
    fun start() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) {
                val socket = try { server.accept() } catch (e: SocketException) { break }
                socket.use { answer(it) }
            }
        }
        val base = "http://127.0.0.1:${server.localPort}"
        api = OneDriveApi("client-1", "$base/auth", "$base/graph")
    }

    private fun answer(socket: Socket) {
        val input = DataInputStream(socket.getInputStream().buffered())
        fun line() = buildString {
            while (true) {
                val c = input.read()
                if (c < 0 || c == '\n'.code) break
                if (c != '\r'.code) append(c.toChar())
            }
        }
        val (method, path) = line().split(" ")
        val headers = generateSequence { line().ifEmpty { null } }.associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0).also { input.readFully(it) }
        requests += Req(method, path, headers["authorization"], headers["content-type"], body.toString(Charsets.UTF_8))
        val b = reply.toByteArray()
        socket.getOutputStream().apply {
            write("HTTP/1.1 $status X\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(b)
            flush()
        }
    }

    @After fun stop() = server.close()

    /** RFC 7636 付録B の例 */
    @Test
    fun pkceChallenge() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", OneDriveApi.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        assertTrue(OneDriveApi.randomToken().matches(Regex("[A-Za-z0-9_-]{43}")))
    }

    @Test
    fun authorizeUrlAsksOnlyForAppFolder() {
        val url = api.authorizeUrl("st", "ver")
        assertTrue(url.contains("scope=https%3A%2F%2Fgraph.microsoft.com%2FFiles.ReadWrite.AppFolder%20offline_access"))
        assertTrue(url.contains("redirect_uri=jp.aimdrive.log%3A%2F%2Fonedrive-auth"))
        assertTrue(url.contains("code_challenge=${OneDriveApi.challenge("ver")}&code_challenge_method=S256"))
    }

    @Test
    fun exchangesCodeWithoutSecret() {
        reply = """{"access_token":"A","refresh_token":"R","expires_in":3599}"""
        val t = api.exchangeCode("c/1", "ver")
        assertEquals(listOf("A", "R", 3599L), listOf(t.access, t.refresh, t.expiresInSec))
        val r = requests.single()
        assertEquals("/auth/token", r.path)
        assertTrue(r.body.contains("code=c%2F1") && r.body.contains("code_verifier=ver"))
        assertTrue(!r.body.contains("client_secret"))
    }

    @Test
    fun expiredSignInIsDistinguishedFromTemporaryFailure() {
        status = 400
        reply = """{"error":"invalid_grant"}"""
        assertThrows(OneDriveAuthException::class.java) { api.refresh("R") }
        status = 503
        reply = "<html>"
        assertEquals(503, assertThrows(OneDriveHttpException::class.java) { api.refresh("R") }.status)
    }

    @Test
    fun uploadsIntoAppFolderByName() {
        val f = File(Files.createTempDirectory("od").toFile(), "運行 1.csv").apply { writeText("あ") }
        status = 201
        api.upload("A", f, "text/csv")
        val r = requests.single()
        assertEquals("PUT", r.method)
        assertEquals("/graph/me/drive/special/approot:/%E9%81%8B%E8%A1%8C%201.csv:/content", r.path)
        assertEquals(listOf("Bearer A", "text/csv", "あ"), listOf(r.auth, r.type, r.body))
        status = 507
        assertEquals(507, assertThrows(OneDriveHttpException::class.java) { api.upload("A", f, "text/csv") }.status)
        status = 401
        assertThrows(OneDriveAuthException::class.java) { api.upload("A", f, "text/csv") }
    }
}
