package app.sutoor.admin.net

import app.sutoor.admin.security.DeviceKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom

class BackendException(val status: Int, val code: String, message: String) : Exception(message)

/** One surface for the real Cloudflare backend and the built-in demo emulator, so every screen works in both. */
interface Backend {
    val demo: Boolean
    suspend fun call(method: String, path: String, body: JSONObject? = null, reason: String? = null, reauthAt: Long = 0L): JSONObject
}

/**
 * Talks to work/backend (Worker + Durable Object). Every admin request is signed with the owner device key over
 * SUTOOR-ADMIN-v1\nMETHOD\npath?query\nts\nnonce\nreauth\nsha256(body) — identical to canonicalRequest() in core.ts.
 */
class RemoteBackend(private val baseUrl: String, private val key: DeviceKey) : Backend {
    override val demo = false
    private val rnd = SecureRandom()

    override suspend fun call(method: String, path: String, body: JSONObject?, reason: String?, reauthAt: Long): JSONObject = withContext(Dispatchers.IO) {
        val raw = body?.toString() ?: ""
        val ts = System.currentTimeMillis()
        val nonce = DeviceKey.b64url(ByteArray(18).also { rnd.nextBytes(it) })
        val reauth = if (reauthAt > 0) reauthAt.toString() else ""
        val msg = listOf("SUTOOR-ADMIN-v1", method.uppercase(), path, ts.toString(), nonce, reauth, DeviceKey.sha256Hex(raw)).joinToString("\n")
        val c = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000; readTimeout = 20_000
            setRequestProperty("content-type", "application/json; charset=utf-8")
            setRequestProperty("x-sutoor-device", key.deviceId)
            setRequestProperty("x-sutoor-ts", ts.toString())
            setRequestProperty("x-sutoor-nonce", nonce)
            setRequestProperty("x-sutoor-reauth", reauth)
            setRequestProperty("x-sutoor-sig", key.sign(msg))
            // URL-encoded so Arabic reasons survive HTTP headers; the server decodes it (decodeReason in core.ts)
            if (reason != null) setRequestProperty("x-sutoor-reason", URLEncoder.encode(reason, "UTF-8"))
        }
        if (raw.isNotEmpty() && method != "GET" && method != "DELETE") { c.doOutput = true; c.outputStream.use { it.write(raw.toByteArray(Charsets.UTF_8)) } }
        val code = c.responseCode
        val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
        val j = runCatching { JSONObject(text) }.getOrElse { JSONObject().put("ok", false).put("error", "bad_response") }
        if (code >= 400 || !j.optBoolean("ok", false)) throw BackendException(code, j.optString("error", "error"), j.optString("message", j.optString("error", "HTTP $code")))
        j
    }

    /** One-time pairing of this device (unsigned; protected by the one-time code + lockout on the server). */
    suspend fun pair(code: String, label: String): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("code", code).put("deviceId", key.deviceId).put("publicKey", key.publicKeyB64).put("label", label).toString()
        val c = (URL(baseUrl.trimEnd('/') + "/admin/pair").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 10_000; readTimeout = 20_000
            setRequestProperty("content-type", "application/json; charset=utf-8")
        }
        c.outputStream.use { it.write(body.toByteArray()) }
        val status = c.responseCode
        val text = (if (status < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
        val j = runCatching { JSONObject(text) }.getOrElse { JSONObject().put("ok", false) }
        if (status >= 400 || !j.optBoolean("ok")) throw BackendException(status, j.optString("error", "error"), j.optString("message", "HTTP $status"))
        j
    }

    /** Automatic owner-app pairing using hardware Keystore Ed25519 key + owner handshake secret. */
    suspend fun autoPair(secret: String, label: String): JSONObject = withContext(Dispatchers.IO) {
        val body = JSONObject().put("secret", secret).put("deviceId", key.deviceId).put("publicKey", key.publicKeyB64).put("label", label).toString()
        val c = (URL(baseUrl.trimEnd('/') + "/admin/autopair").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 10_000; readTimeout = 20_000
            setRequestProperty("content-type", "application/json; charset=utf-8")
        }
        c.outputStream.use { it.write(body.toByteArray()) }
        val status = c.responseCode
        val text = (if (status < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
        val j = runCatching { JSONObject(text) }.getOrElse { JSONObject().put("ok", false) }
        if (status >= 400 || !j.optBoolean("ok")) throw BackendException(status, j.optString("error", "error"), j.optString("message", "HTTP $status"))
        j
    }

    suspend fun healthJson(): JSONObject? = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(baseUrl.trimEnd('/') + "/health").openConnection() as HttpURLConnection
            c.connectTimeout = 6_000; c.readTimeout = 6_000
            if (c.responseCode == 200) JSONObject(c.inputStream.bufferedReader().use { it.readText() }) else null
        }.getOrNull()
    }

    suspend fun health(): Boolean = healthJson()?.optBoolean("ok") == true
}

/** Stable JSON identical to canonicalJson() in backend/src/crypto.ts (sorted keys, JS-style escaping). */
object Canonical {
    fun of(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> v.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { quote(it) + ":" + of(v.opt(it)) }
        is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { of(v.opt(it)) }
        is Map<*, *> -> v.keys.map { it.toString() }.sorted().joinToString(",", "{", "}") { quote(it) + ":" + of(v[it]) }
        is List<*> -> v.joinToString(",", "[", "]") { of(it) }
        is String -> quote(v)
        is Boolean -> v.toString()
        is Int, is Long -> v.toString()
        is Number -> { val d = v.toDouble(); if (d == Math.floor(d) && !d.isInfinite() && Math.abs(d) < 1e15) d.toLong().toString() else d.toString() }
        else -> quote(v.toString())
    }

    fun quote(s: String): String {
        val b = StringBuilder("\"")
        for (ch in s) when {
            ch == '"' -> b.append("\\\"")
            ch == '\\' -> b.append("\\\\")
            ch == '\n' -> b.append("\\n")
            ch == '\r' -> b.append("\\r")
            ch == '\t' -> b.append("\\t")
            ch == '\b' -> b.append("\\b")
            ch == '\u000C' -> b.append("\\f")
            ch.code < 0x20 -> b.append("\\u%04x".format(ch.code))
            else -> b.append(ch)
        }
        return b.append('"').toString()
    }
}
