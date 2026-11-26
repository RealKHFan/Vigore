package io.github.realkhfan.vigore.data

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import kotlin.concurrent.thread

/**
 * The phone's bridge client against a stand-in bridge over real TLS with a fresh self-signed certificate: pinning,
 * the token, the answers and the errors. Robolectric only for org.json.
 */
@RunWith(RobolectricTestRunner::class)
class BridgeTest {
    private val token = "t".repeat(43)
    private var aiOn = true
    private val server: SSLServerSocket
    private val fingerprint: String

    init {
        val ks = File.createTempFile("bridge", ".p12").apply { delete() }
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val made = ProcessBuilder(
            keytool, "-genkeypair", "-alias", "b", "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=vigore-bridge",
            "-ext", "SAN=IP:127.0.0.1", "-validity", "3650", "-keystore", ks.path, "-storetype", "PKCS12", "-storepass", "testpass",
        ).redirectErrorStream(true).start().waitFor()
        check(made == 0) { "keytool failed" }
        val store = KeyStore.getInstance("PKCS12").apply { ks.inputStream().use { load(it, "testpass".toCharArray()) } }
        fingerprint = Bridge.fingerprint(store.getCertificate("b") as X509Certificate)
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "testpass".toCharArray()) }
        val tls = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
        server = tls.serverSocketFactory.createServerSocket(0, 50, InetAddress.getByName("127.0.0.1")) as SSLServerSocket
        thread(isDaemon = true) {
            while (true) {
                val s = try { server.accept() } catch (e: IOException) { break }
                thread(isDaemon = true) { try { s.use(::answer) } catch (e: IOException) { } } // the pairing check hangs up early
            }
        }
    }

    /** A bare HTTP/1.1 stand-in for the bridge's two routes. */
    private fun answer(s: Socket) {
        val input = BufferedInputStream(s.getInputStream())
        fun line() = buildString {
            while (true) {
                val c = input.read()
                if (c < 0 || c == '\n'.code) break
                if (c != '\r'.code) append(c.toChar())
            }
        }
        val request = line().split(' ')
        if (request.size < 2) return
        val headers = generateSequence { line().takeIf { it.isNotEmpty() } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0).also { b -> var o = 0; while (o < b.size) { val n = input.read(b, o, b.size - o); if (n < 0) break; o += n } }
        val (code, text) = when {
            headers["authorization"] != "Bearer $token" -> 401 to """{"error":"unauthorized"}"""
            request[1] == "/v1/status" -> 200 to """{"ok":true,"version":"0.3.0","provider":"ollama","model":"qwen3.5:4b","ai_reachable":$aiOn}"""
            !aiOn -> 503 to """{"error":"provider_unreachable"}"""
            JSONObject(String(body)).getString("note") == "bad" -> 502 to """{"error":"invalid_answer"}"""
            else -> 200 to """{"items":[{"name_en":"rolled oats","name_de":"Haferflocken","grams":60,"preparation":"raw","confidence":0.8},""" +
                """{"name_en":"milk","name_de":"Vollmilch","grams":200,"preparation":"other","confidence":null},""" +
                """{"name_en":"","name_de":"","grams":5,"preparation":"raw","confidence":1}]}"""
        }
        val bytes = text.toByteArray()
        s.getOutputStream().apply {
            write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes)
            flush()
        }
    }

    @After fun stop() = server.close()

    private val port get() = server.localPort
    private val paired get() = Pairing("127.0.0.1", port, token, fingerprint)

    @Test fun pairingShowsTheCertificateTheBridgeLogs() {
        assertEquals(fingerprint, Bridge.fingerprintAt("127.0.0.1", port))
        assertTrue(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}").matches(fingerprint))
        assertNull(Bridge.fingerprintAt("127.0.0.1", 1)) // nothing there
    }

    @Test fun statusAndPhotosWithThePinnedCertificate() {
        assertEquals(BridgeStatus("0.3.0", "ollama", "qwen3.5:4b", true), Bridge.status(paired).getOrThrow())
        val answer = Bridge.analyze(paired, byteArrayOf(1, 2, 3), "ate half") as Analysis.Items
        assertEquals(listOf(AiItem("rolled oats", "Haferflocken", 60, "raw", 0.8), AiItem("milk", "Vollmilch", 200, "other", null)), answer.items)
        assertEquals(answer.items, AiItem.parse(AiItem.encode(answer.items)))
    }

    @Test fun anotherCertificateIsRefusedBeforeTheTokenGoesOut() {
        val other = paired.copy(fingerprint = fingerprint.replaceRange(0, 2, if (fingerprint.startsWith("00")) "11" else "00"))
        assertTrue(Bridge.status(other).exceptionOrNull()!!.message!!.contains("certificate"))
        assertTrue((Bridge.analyze(other, byteArrayOf(1), "") as Analysis.Later).why.contains("certificate"))
    }

    @Test fun errorsBecomeWaitingOrFailed() {
        assertTrue(Bridge.status(paired.copy(token = "wrong")).exceptionOrNull()!!.message!!.contains("token"))
        assertTrue(Bridge.analyze(paired.copy(token = "wrong"), byteArrayOf(1), "") is Analysis.Later)
        assertTrue(Bridge.analyze(paired, byteArrayOf(1), "bad") is Analysis.Failed)
        aiOn = false
        assertEquals(false, Bridge.status(paired).getOrThrow().aiReachable)
        assertTrue((Bridge.analyze(paired, byteArrayOf(1), "") as Analysis.Later).why.contains("AI computer is off"))
        assertTrue((Bridge.analyze(paired.copy(port = 1), byteArrayOf(1), "") as Analysis.Later).why.contains("Can't reach"))
    }

    /** Against a real vigore-bridge: VIGORE_BRIDGE_TEST="host:port:token:fingerprint" (skipped without it). */
    @Test fun liveBridge() {
        val env = System.getenv("VIGORE_BRIDGE_TEST")
        assumeTrue(env != null)
        val (host, p, t) = env!!.split(':', limit = 4)
        val live = Pairing(host, p.toInt(), t, env.split(':', limit = 4)[3])
        assertEquals(live.fingerprint.uppercase(), Bridge.fingerprintAt(host, p.toInt()))
        println("live status: ${Bridge.status(live).getOrThrow()}")
        val jpeg = File(System.getenv("VIGORE_BRIDGE_PHOTO") ?: return).readBytes()
        println("live answer: ${Bridge.analyze(live, jpeg, "")}")
    }
}
