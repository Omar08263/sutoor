package app.sutoor.reader.remote

import org.json.JSONArray
import org.json.JSONObject

/**
 * What the Sutoor backend tells the reader (GET /v1/config). Everything defaults to "on / nothing to show", so a
 * missing, stale or broken answer can never stop reading (fail-open, docs/ADMIN.md).
 */
data class RemoteState(
    val flags: Map<String, Boolean> = emptyMap(),
    val maintenance: Maintenance? = null,
    val update: UpdateRule? = null,
    val broadcasts: List<Broadcast> = emptyList(),
    val experiments: Map<String, String> = emptyMap(),
    val latestVc: Int = 0,
    val packsVersion: Int = 0,
    val ttlSec: Int = 3600,
    val fetchedAt: Long = 0,
) {
    /** Unknown flags are ON: only an explicit `false` from the owner turns a feature off. */
    fun enabled(flag: String): Boolean = flags[flag] != false
}

data class Maintenance(val message: String, val until: Long?)
data class UpdateRule(val action: String, val message: String, val url: String?, val ruleId: String) {
    val blocksOnline: Boolean get() = action == "block"
    val nonDismissable: Boolean get() = action == "force" || action == "block"
}
data class Broadcast(val id: String, val style: String, val title: String, val body: String, val ctaLabel: String?, val ctaUrl: String?, val endAt: Long?)

data class WhatsNew(val vc: Int, val name: String, val notes: String)

data class Pack(val id: String, val kind: String, val name: String, val lang: String, val url: String, val sha256: String, val size: Long, val license: String, val minVc: Int)
data class PackCatalog(val version: Int, val packs: List<Pack>, val signatureOk: Boolean?)

/** Kill-switch names shared with the backend (DEFAULT_CONFIG.flags in backend/src/core.ts). */
object Flags {
    const val AI = "ai"; const val SYNC = "sync"; const val OCR = "ocr"; const val TTS_VOICES = "ttsVoices"
    const val DICTIONARY = "dictionary"; const val CONVERTERS = "converters"; const val BROADCASTS = "broadcasts"; const val METRICS = "metrics"
    // Sutoor v2.0 Ultra flags (all fail-open = ON by default)
    const val BIONIC = "bionic"; const val RSVP = "rsvp"; const val SRS = "srs"; const val TIME_CAPSULE = "timeCapsule"
    const val MESSENGER = "messenger"; const val GOOGLE_SYNC = "googleSync"; const val CELEBRATIONS = "celebrations"
    const val AMBIENT_MIXER = "ambientMixer"; const val CITATIONS = "citations"; const val ALL_FORMATS = "allFormats"
    const val SECURITY_SHIELD = "securityShield"
}

object RemoteParser {
    fun parse(text: String, now: Long): RemoteState? = runCatching { parse(JSONObject(text), now) }.getOrNull()

    fun parse(j: JSONObject, now: Long): RemoteState? {
        if (!j.optBoolean("ok", false)) return null
        val flags = HashMap<String, Boolean>()
        j.optJSONObject("flags")?.let { f -> f.keys().forEach { k -> if (f.opt(k) is Boolean) flags[k] = f.getBoolean(k) } }
        val m = j.optJSONObject("maintenance")?.takeIf { it.optBoolean("on") }?.let { Maintenance(it.optString("message"), if (it.isNull("until") || !it.has("until")) null else it.optLong("until")) }
        val u = j.optJSONObject("update")?.let { o ->
            val a = o.optString("action")
            if (a !in listOf("warn", "force", "block")) null else UpdateRule(a, o.optString("message").ifEmpty { o.optString("messageAr").ifEmpty { o.optString("messageEn") } }, o.optString("url").takeIf { !o.isNull("url") && it.startsWith("https://") }, o.optString("ruleId"))
        }
        val b = (j.optJSONArray("broadcasts") ?: JSONArray()).let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
                val id = o.optString("id"); if (id.isEmpty()) return@mapNotNull null
                Broadcast(id, o.optString("style", "banner").takeIf { it in listOf("banner", "card", "dialog") } ?: "banner", o.optString("title"), o.optString("body"),
                    o.optString("ctaLabel").takeIf { !o.isNull("ctaLabel") && it.isNotBlank() }, o.optString("ctaUrl").takeIf { !o.isNull("ctaUrl") && it.startsWith("https://") },
                    if (o.isNull("endAt") || !o.has("endAt")) null else o.optLong("endAt"))
            }
        }
        val e = HashMap<String, String>()
        j.optJSONObject("experiments")?.let { x -> x.keys().forEach { k -> e[k] = x.optString(k) } }
        return RemoteState(flags, m, u, b, e, j.optInt("latestVc"), j.optInt("packsVersion"), j.optInt("ttlSec", 3600).coerceIn(300, 86_400), now)
    }

    /** Cache format (own prefs file): the raw server JSON plus fetchedAt. */
    fun encode(raw: String, fetchedAt: Long): String = JSONObject().put("raw", raw).put("at", fetchedAt).toString()
    fun decode(cache: String?): RemoteState? = cache?.let { runCatching { val c = JSONObject(it); parse(c.getString("raw"), c.getLong("at")) }.getOrNull() }

    fun whatsNew(text: String): List<WhatsNew> = runCatching {
        val a = JSONObject(text).optJSONArray("entries") ?: JSONArray()
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { WhatsNew(it.optInt("vc"), it.optString("name"), it.optString("notes")) }.filter { it.notes.isNotBlank() }
    }.getOrDefault(emptyList())

    fun packs(j: JSONObject): List<Pack> {
        val a = j.optJSONArray("packs") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
            Pack(it.optString("id"), it.optString("kind"), it.optString("name"), it.optString("lang"), it.optString("url"), it.optString("sha256"), it.optLong("size"), it.optString("license"), it.optInt("minVc"))
        }.filter { it.url.startsWith("https://") && it.sha256.length == 64 }
    }

    /** Stable JSON (sorted keys, JS escaping) — identical to canonicalJson() on the backend; used to verify the pack manifest signature. */
    fun canonical(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> v.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { quote(it) + ":" + canonical(v.opt(it)) }
        is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canonical(v.opt(it)) }
        is String -> quote(v)
        is Boolean, is Int, is Long -> v.toString()
        is Number -> { val d = v.toDouble(); if (d == Math.floor(d) && Math.abs(d) < 1e15) d.toLong().toString() else d.toString() }
        else -> quote(v.toString())
    }

    private fun quote(s: String): String {
        val b = StringBuilder("\"")
        for (ch in s) when {
            ch == '"' -> b.append("\\\""); ch == '\\' -> b.append("\\\\"); ch == '\n' -> b.append("\\n"); ch == '\r' -> b.append("\\r"); ch == '\t' -> b.append("\\t")
            ch == '\b' -> b.append("\\b"); ch == '\u000C' -> b.append("\\f"); ch.code < 0x20 -> b.append("\\u%04x".format(ch.code)); else -> b.append(ch)
        }
        return b.append('"').toString()
    }
}
