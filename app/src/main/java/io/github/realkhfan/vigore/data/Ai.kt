package io.github.realkhfan.vigore.data

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/** One food the AI saw: names, edible grams and how it was prepared. It never gives nutrients. */
data class AiItem(val nameEn: String, val nameDe: String, val grams: Int, val preparation: String, val confidence: Double?) {
    companion object {
        /** The bridge's answer (already cleaned there); items that still don't make sense are dropped. */
        fun parse(json: String): List<AiItem> {
            val a = JSONObject(json).getJSONArray("items")
            return List(a.length()) { a.getJSONObject(it) }.mapNotNull { o ->
                val grams = o.optDouble("grams", Double.NaN)
                val en = o.optString("name_en").trim().take(80)
                val de = o.optString("name_de").trim().take(80)
                if ((en.isEmpty() && de.isEmpty()) || grams.isNaN() || grams !in 1.0..3000.0) null
                else AiItem(en, de, grams.toInt(), o.optString("preparation", "other"), o.optDouble("confidence", Double.NaN).takeIf { !it.isNaN() }?.coerceIn(0.0, 1.0))
            }.take(20)
        }

        fun encode(items: List<AiItem>): String = JSONObject().put("items", JSONArray(items.map {
            JSONObject().put("name_en", it.nameEn).put("name_de", it.nameDe).put("grams", it.grams).put("preparation", it.preparation).put("confidence", it.confidence ?: JSONObject.NULL)
        })).toString()

        /** German words BLS names use for a preparation, to try first when matching. */
        val PREPARED = mapOf(
            "raw" to "roh", "cooked" to "gekocht", "boiled" to "gekocht", "fried" to "gebraten", "baked" to "gebacken",
            "grilled" to "gegrillt", "roasted" to "geröstet", "steamed" to "gedünstet",
        )

        /** How BLS's English names say some of them. */
        val ENGLISH = mapOf("steamed" to "stewed", "boiled" to "cooked", "cooked" to "boiled")
    }
}

/** Where the bridge on the Pi is, its token, and its certificate's SHA-256 as the bridge logs it ("AB:CD:…"). */
data class Pairing(val host: String, val port: Int, val token: String, val fingerprint: String)

data class BridgeStatus(val version: String, val provider: String, val model: String, val aiReachable: Boolean)

/** What sending a photo led to. */
sealed interface Analysis {
    data class Items(val items: List<AiItem>) : Analysis

    /** Not now, through no fault of the photo: it stays queued and goes again later. */
    data class Later(val why: String) : Analysis

    /** The bridge or the AI turned it down; trying again is up to you. */
    data class Failed(val why: String) : Analysis
}

/**
 * The phone's side of vigore-bridge: HTTPS to a self-signed certificate that is pinned by its SHA-256 instead of
 * checked against a certificate authority, and a Bearer token. Plain JVM code; call off the main thread.
 */
object Bridge {
    private const val CONNECT_MS = 5_000
    private const val ANALYZE_MS = 150_000 // the bridge waits up to 120 s for a slow local model

    fun fingerprint(cert: X509Certificate): String = MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }

    private fun same(a: String, b: String) = a.replace(":", "").equals(b.replace(":", ""), ignoreCase = true)

    private class Pinned(val pin: String?) : X509TrustManager {
        var seen: X509Certificate? = null
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("server only")
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) {
            seen = chain.firstOrNull() ?: throw CertificateException("no certificate")
            if (pin != null && !same(fingerprint(seen!!), pin)) throw CertificateException("pin")
        }
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private fun context(trust: X509TrustManager) = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }

    /**
     * The certificate the server at [host] shows, for you to compare with the bridge's log before anything is sent
     * to it. Null if nothing answers there with TLS.
     */
    fun fingerprintAt(host: String, port: Int): String? {
        val trust = Pinned(null)
        return try {
            (context(trust).socketFactory.createSocket() as SSLSocket).use { s ->
                s.connect(java.net.InetSocketAddress(host, port), CONNECT_MS)
                s.soTimeout = CONNECT_MS
                s.startHandshake()
            }
            trust.seen?.let(::fingerprint)
        } catch (e: IOException) {
            null
        }
    }

    private fun open(p: Pairing, path: String, readMs: Int): HttpsURLConnection =
        (URL("https", p.host, p.port, path).openConnection() as HttpsURLConnection).apply {
            sslSocketFactory = context(Pinned(p.fingerprint)).socketFactory
            hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true } // the pinned certificate is the check
            connectTimeout = CONNECT_MS
            readTimeout = readMs
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer ${p.token}")
            setRequestProperty("Accept", "application/json")
        }

    private fun body(c: HttpURLConnection): String = (if (c.responseCode < 400) c.inputStream else c.errorStream)
        ?.use { Backup.readLimited(it, 1024 * 1024) }?.let { String(it, Charsets.UTF_8) } ?: ""

    private fun error(text: String) = try { JSONObject(text).optString("error") } catch (e: JSONException) { "" }

    /** Why a connection failed, in words for the queue. */
    private fun why(p: Pairing, e: IOException) =
        if (generateSequence<Throwable>(e) { it.cause }.any { it is CertificateException }) "The bridge's certificate isn't the one you paired with. Pair again if you set the bridge up anew."
        else "Can't reach the bridge at ${p.host}. Photos wait until the phone is on your network or VPN."


    /** The bridge's status, or a reason it can't be had. */
    fun status(p: Pairing): Result<BridgeStatus> = try {
        val c = open(p, "/v1/status", CONNECT_MS * 2)
        try {
            val text = body(c)
            when (c.responseCode) {
                200 -> JSONObject(text).let { Result.success(BridgeStatus(it.optString("version"), it.optString("provider"), it.optString("model"), it.optBoolean("ai_reachable"))) }
                401 -> Result.failure(IOException("The bridge didn't accept the token. Copy it again from the bridge's log."))
                else -> Result.failure(IOException("The bridge answered ${c.responseCode}."))
            }
        } finally {
            c.disconnect()
        }
    } catch (e: IOException) {
        Result.failure(IOException(why(p, e)))
    } catch (e: JSONException) {
        Result.failure(IOException("That's not a Vigore bridge answering."))
    }

    fun analyze(p: Pairing, jpeg: ByteArray, note: String): Analysis {
        var sent = false
        return try {
        val c = open(p, "/v1/analyze", ANALYZE_MS)
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            val payload = JSONObject().put("image", Base64.getEncoder().encodeToString(jpeg)).put("note", note).toString().toByteArray()
            c.setRequestProperty("Content-Type", "application/json")
            c.setFixedLengthStreamingMode(payload.size)
            c.outputStream.use { it.write(payload) }
            sent = true
            val text = body(c)
            when (c.responseCode) {
                200 -> Analysis.Items(AiItem.parse(text))
                401 -> Analysis.Later("The bridge didn't accept the token. Pair again in More → AI bridge.")
                503 -> Analysis.Later("Your AI computer is off. The photo goes as soon as it's on again.")
                504 -> Analysis.Failed("The AI took too long to answer.")
                413 -> Analysis.Failed("The photo is too large for the bridge.")
                else -> Analysis.Failed(
                    when (error(text)) {
                        "invalid_answer", "provider_bad_response" -> "The AI's answer couldn't be read."
                        "provider_error" -> "The AI turned the photo down."
                        else -> "The bridge answered ${c.responseCode}."
                    },
                )
            }
        } finally {
            c.disconnect()
        }
    } catch (e: IOException) {
        // Once the photo is out, a timeout means the AI is too slow, not away.
        if (sent && e is java.net.SocketTimeoutException) Analysis.Failed("No answer within 2½ minutes.") else Analysis.Later(why(p, e))
    } catch (e: JSONException) {
        Analysis.Failed("The bridge's answer couldn't be read.")
    }
    }
}

/** The pairing, kept on this phone only: the token is a secret and stays out of the backup. */
class BridgeSettings(private val prefs: SharedPreferences?) {
    var pairing by mutableStateOf(load())
        private set

    private fun load(): Pairing? {
        val p = prefs ?: return null
        val host = p.getString("host", null) ?: return null
        return Pairing(host, p.getInt("port", PORT), p.getString("token", "")!!, p.getString("fingerprint", "")!!)
    }

    fun save(p: Pairing?) {
        pairing = p
        prefs?.edit {
            clear()
            if (p != null) putString("host", p.host).putInt("port", p.port).putString("token", p.token).putString("fingerprint", p.fingerprint)
        }
    }

    companion object {
        const val HOST = "10.0.0.2"
        const val PORT = 8787
    }
}

/**
 * Food photos on their way to the AI: each is kept (shrunk, without EXIF) until you log or discard what the AI saw.
 * Photos wait while the bridge or the AI computer can't be reached, and go when the app is opened and both are back.
 */
class AiQueue(
    private val log: Log,
    val dir: File,
    val settings: BridgeSettings,
    private val io: CoroutineDispatcher,
    private val status: (Pairing) -> Result<BridgeStatus> = Bridge::status,
    private val analyze: (Pairing, ByteArray, String) -> Analysis = Bridge::analyze,
) {
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + io)

    /** Sends waiting photos in the background: leaving the screen doesn't stop an analysis half way. */
    fun send() {
        scope.launch { sendWaiting() }
    }

    /** The photo being analysed now, for "Analysing…". */
    var busy by mutableStateOf<Long?>(null)
        private set

    fun file(id: Long) = File(dir, "$id.jpg")

    /** Queues a photo taken for [day] at [minute] and sends it if it can. Returns its id. */
    suspend fun add(jpeg: ByteArray, day: Int, minute: Int, note: String, now: Long = System.currentTimeMillis()): Long = withContext(io) {
        dir.mkdirs()
        val id = log.insert(AiPhoto(day = day, minute = minute, note = note.trim().take(500), created = now))
        val tmp = File(dir, "$id.jpg.tmp")
        tmp.writeBytes(jpeg)
        check(tmp.renameTo(file(id))) { "Couldn't keep the photo" }
        id
    }

    /** Sends every waiting photo, oldest first, if the AI computer is on; otherwise notes why they wait. */
    suspend fun sendWaiting() = withContext(io) {
        lock.withLock {
            val waiting = log.aiPhotos().filter { it.items == null && !it.failed }
            if (waiting.isEmpty()) return@withLock
            val p = settings.pairing
            if (p == null) {
                waiting.forEach { log.update(it.copy(problem = "Pair Vigore with your AI bridge in More → AI bridge.")) }
                return@withLock
            }
            val s = status(p).getOrElse { e -> waiting.forEach { log.update(it.copy(problem = e.message)) }; return@withLock }
            if (!s.aiReachable) {
                waiting.forEach { log.update(it.copy(problem = "Your AI computer is off. Photos go as soon as it's on again.")) }
                return@withLock
            }
            for (photo in waiting) if (!send(p, photo)) break
        }
    }

    /** Sends one photo again, e.g. after it failed. */
    suspend fun retry(id: Long) = withContext(io) {
        log.aiPhoto(id)?.let { log.update(it.copy(failed = false, problem = null)) }
        sendWaiting()
    }

    /** False when the rest should wait too (the bridge or AI went away). */
    private suspend fun send(p: Pairing, photo: AiPhoto): Boolean {
        val jpeg = try { file(photo.id).readBytes() } catch (e: IOException) {
            log.update(photo.copy(failed = true, problem = "The photo file is gone."))
            return true
        }
        busy = photo.id
        val result = try { analyze(p, jpeg, photo.note) } finally { busy = null }
        when (result) {
            is Analysis.Items -> log.update(photo.copy(items = AiItem.encode(result.items), problem = null))
            is Analysis.Later -> { log.update(photo.copy(problem = result.why)); return false }
            is Analysis.Failed -> log.update(photo.copy(failed = true, problem = result.why))
        }
        return true
    }

    /** After logging or discarding: the photo and its record are gone. */
    suspend fun remove(id: Long) = withContext(io) {
        file(id).delete()
        log.deleteAiPhoto(id)
    }
}
