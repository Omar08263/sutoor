package app.sutoor.admin.data

import app.sutoor.admin.net.Backend
import app.sutoor.admin.net.BackendException
import app.sutoor.admin.net.Canonical
import app.sutoor.admin.security.DeviceKey
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Offline / demo mode: an in-memory emulator of work/backend with SAMPLE data, so the whole admin app can be explored
 * and tested without any server or account. Same routes, same JSON shapes, same hash-chained audit log + rollback,
 * same agent-draft → owner-approval flow. Nothing here ever reaches real users.
 */
class DemoBackend(private val deviceId: String, private val publicKey: String) : Backend {
    override val demo = true
    companion object {
        /** 0 in screenshot tests so loads settle in one frame. */
        @Volatile var latencyMs = 180L
        /** The 17 UI locales (same list as L10N_LOCALES in backend/src/extra.ts). */
        val L10N = listOf("ar", "en", "fr", "es", "de", "pt-BR", "tr", "ru", "id", "ms", "hi", "zh-CN", "ja", "fa", "ur", "he", "ckb")
    }
    private val docs = HashMap<String, LinkedHashMap<String, JSONObject>>()
    private val audit = ArrayList<JSONObject>()
    private val day = 86_400_000L
    private fun now() = System.currentTimeMillis()
    private fun coll(c: String) = docs.getOrPut(c) { LinkedHashMap() }
    private fun get(c: String, id: String) = coll(c)[id]?.let { JSONObject(it.toString()) }
    private fun list(c: String) = coll(c).values.reversed().map { JSONObject(it.toString()) }

    init { seed() }

    // ------------------------------------------------------------------ audit chain (same algorithm as core.ts)
    private fun append(actor: String, action: String, c: String?, id: String?, reason: String, before: JSONObject?, after: JSONObject?, ref: Int? = null): Int {
        val seq = audit.size + 1
        val prev = audit.lastOrNull()?.getString("hash") ?: "GENESIS"
        val ts = now()
        val b = before?.let { Canonical.of(it) }
        val a = after?.let { Canonical.of(it) }
        val body = linkedMapOf<String, Any?>("seq" to seq, "ts" to ts, "actor" to actor, "action" to action, "coll" to c, "docId" to id, "reason" to reason, "before" to b, "after" to a, "ref" to ref)
        val hash = DeviceKey.sha256Hex(prev + "|" + Canonical.of(body))
        audit += JSONObject().put("seq", seq).put("ts", ts).put("actor", actor).put("action", action).put("coll", c ?: JSONObject.NULL).put("docId", id ?: JSONObject.NULL)
            .put("reason", reason).put("beforeS", b ?: JSONObject.NULL).put("afterS", a ?: JSONObject.NULL).put("ref", ref ?: JSONObject.NULL).put("prev", prev).put("hash", hash)
        return seq
    }

    private fun mutate(actor: String, action: String, c: String, id: String, after: JSONObject?, reason: String, ref: Int? = null): Int {
        val before = get(c, id)
        if (after == null) coll(c).remove(id) else { coll(c).remove(id); coll(c)[id] = JSONObject(after.toString()) }
        return append(actor, action, c, id, reason, before, after, ref)
    }

    private fun verifyChain(): JSONObject {
        var prev = "GENESIS"
        for (e in audit) {
            val body = linkedMapOf<String, Any?>("seq" to e.getInt("seq"), "ts" to e.getLong("ts"), "actor" to e.getString("actor"), "action" to e.getString("action"),
                "coll" to e.opt("coll").takeIf { it != JSONObject.NULL }, "docId" to e.opt("docId").takeIf { it != JSONObject.NULL }, "reason" to e.getString("reason"),
                "before" to e.opt("beforeS").takeIf { it != JSONObject.NULL }, "after" to e.opt("afterS").takeIf { it != JSONObject.NULL }, "ref" to e.opt("ref").takeIf { it != JSONObject.NULL })
            val h = DeviceKey.sha256Hex(prev + "|" + Canonical.of(body))
            if (e.getString("prev") != prev || e.getString("hash") != h) return JSONObject().put("ok", false).put("count", audit.size).put("brokenAt", e.getInt("seq"))
            prev = e.getString("hash")
        }
        return JSONObject().put("ok", true).put("count", audit.size).put("head", prev)
    }

    private fun auditOut(e: JSONObject) = JSONObject(e.toString()).apply {
        put("before", (opt("beforeS") as? String)?.let { JSONObject(it) } ?: JSONObject.NULL)
        put("after", (opt("afterS") as? String)?.let { JSONObject(it) } ?: JSONObject.NULL)
        remove("beforeS"); remove("afterS")
    }

    // ------------------------------------------------------------------ sample data
    private fun seed() {
        val t = now()
        coll("devices")[deviceId] = JSONObject().put("id", deviceId).put("publicKey", publicKey).put("label", "هذا الجهاز (تجريبي)").put("createdAt", t).put("revoked", false)
        append("pairing", "device.pair", "devices", deviceId, "demo: this device paired", null, get("devices", deviceId))
        coll("config")["global"] = defaultConfig()
        coll("plus")["global"] = JSONObject().put("trialDays", 7).put("billingLive", false).put("prices", JSONObject()
            .put("EG", JSONObject().put("monthly", 49).put("yearly", 349).put("lifetime", 699).put("currency", "EGP"))
            .put("US", JSONObject().put("monthly", 2.99).put("yearly", 19.99).put("lifetime", 39.99).put("currency", "USD")))
        mutate("owner:demo", "version.upsert", "versions", "old-builds", JSONObject().put("id", "old-builds").put("action", "warn").put("minVc", 1).put("maxVc", 3)
            .put("messageAr", "يتوفر إصدار أحدث من سطور بإصلاحات مهمة.").put("messageEn", "A newer Sutoor is available with important fixes.").put("url", "https://play.google.com/store/apps/details?id=app.sutoor.reader")
            .put("rolloutPct", 100).put("changelogAr", "").put("changelogEn", "").put("enabled", true), "demo: nudge old versions")
        mutate("owner:demo", "version.upsert", "versions", "vc4-crash", JSONObject().put("id", "vc4-crash").put("action", "force").put("minVc", 4).put("maxVc", 4)
            .put("messageAr", "هذا الإصدار به خلل في فتح ملفات MOBI، حدّث الآن.").put("messageEn", "This build fails on MOBI files, please update.").put("url", JSONObject.NULL)
            .put("rolloutPct", 100).put("changelogAr", "إصلاح فتح MOBI").put("changelogEn", "MOBI fix").put("enabled", true), "demo: broken converter build")
        mutate("owner:demo", "broadcast.upsert", "broadcasts", "welcome", broadcast("welcome", "live", "banner", "أهلًا بك في سطور", "Welcome to Sutoor", "اقرأ كل صيغ الكتب بالعربية، بلا إعلانات.", "Read every book format, no ads.", JSONObject().put("langs", JSONArray())), "demo: welcome banner")
        mutate("owner:demo", "broadcast.upsert", "broadcasts", "plus-intro", broadcast("plus-intro", "draft", "card", "سطور بلس", "Sutoor Plus", "مزامنة وإحصاءات وثيمات أكثر.", "Sync, stats and more themes.", JSONObject().put("tiers", JSONArray().put("free"))), "demo: plus card draft")
        val names = listOf("u_1001" to "reader.one@example.com", "u_1002" to "noura.demo@example.com", "u_1003" to "ahmed.demo@example.com", "u_1004" to "sara.demo@example.com", "u_1005" to "test.user@example.com", "u_1006" to "kareem.demo@example.com")
        names.forEachIndexed { i, (id, email) ->
            coll("users")[id] = JSONObject().put("id", id).put("email", email).put("tier", if (i % 3 == 0) "plus" else "free").put("devices", 1 + i % 2)
                .put("lastSeen", t - i * 7 * 3_600_000L).put("syncBytes", (i + 1) * 812_345L).put("suspended", i == 4).put("suspendReason", if (i == 4) "spam reports" else JSONObject.NULL).put("sessionsEpoch", 0)
        }
        coll("memberships")["u_1001"] = JSONObject().put("userId", "u_1001").put("plan", "yearly").put("until", t + 200 * day).put("source", "play")
        coll("memberships")["u_1004"] = JSONObject().put("userId", "u_1004").put("plan", "lifetime").put("until", JSONObject.NULL).put("source", "admin")
        coll("promos")["LAUNCH50"] = JSONObject().put("code", "LAUNCH50").put("plan", "monthly").put("days", 30).put("maxUses", 500).put("used", 37).put("expiresAt", t + 30 * day).put("active", true)
        coll("grants")["grant_demo_health"] = JSONObject().put("id", "grant_demo_health").put("agent", "health").put("scopes", JSONArray(listOf("draft:broadcast", "draft:flag", "read:dashboard")))
            .put("exp", t + 6 * day).put("issuedAt", t - day).put("deviceId", deviceId).put("revoked", false).put("note", "demo").put("createdAt", t - day)
        seedExtra(t)
        createDraft("agent:health", "grant_demo_health", "flag", JSONObject().put("flag", "converters").put("value", false),
            "فشل فتح ملفات MOBI ارتفع إلى 63 اليوم مقابل متوسط 6 يوميًا. اقتراح: إيقاف المحوّلات مؤقتًا حتى ينزل إصلاح (EPUB وPDF لا يتأثران).")
    }

    private fun seedExtra(t: Long) {
        coll("config")["global"]!!.put("overrides", JSONArray().put(JSONObject().put("flag", "converters").put("value", false).put("minVc", 4).put("maxVc", 4).put("note", "MOBI crash on v4")))
            .put("aiQuota", JSONObject().put("free", 3).put("plus", 60))
        coll("experiments")["new_pager"] = JSONObject().put("id", "new_pager").put("name", "Smooth page turn").put("descriptionAr", "تقليب صفحات بانحناء أنعم").put("descriptionEn", "Smoother page-curl animation")
            .put("variants", JSONArray().put(JSONObject().put("name", "a").put("pct", 50)).put(JSONObject().put("name", "b").put("pct", 50))).put("status", "running")
            .put("autoStop", JSONObject().put("maxErrRate", 0.05).put("minSamples", 200)).put("stoppedReason", JSONObject.NULL).put("createdAt", t - 3 * day)
        coll("experiments")["ai_button"] = JSONObject().put("id", "ai_button").put("name", "AI button placement").put("descriptionAr", "زر الذكاء في الشريط العلوي").put("descriptionEn", "AI button in the top bar")
            .put("variants", JSONArray().put(JSONObject().put("name", "top").put("pct", 30)).put(JSONObject().put("name", "menu").put("pct", 70))).put("status", "stopped")
            .put("autoStop", JSONObject().put("maxErrRate", 0.05).put("minSamples", 200)).put("stoppedReason", "variant top error rate 7.9% > 5.0%").put("createdAt", t - 9 * day)
        coll("packs")["manifest"] = JSONObject().put("manifest", JSONObject().put("version", 3).put("packs", JSONArray()
            .put(pack("dict.ar-wiktionary", "dict", "معجم عربي (ويكاموس)", "ar", 18_400_000, "CC-BY-SA-4.0"))
            .put(pack("font.vazirmatn", "font", "Vazirmatn", "fa", 1_240_000, "OFL-1.1"))
            .put(pack("font.frank-ruhl", "font", "Frank Ruhl Libre", "he", 610_000, "OFL-1.1"))
            .put(pack("ocr.ara-fast", "ocr", "Tesseract Arabic (fast)", "ar", 1_900_000, "Apache-2.0"))))
            .put("sig", "demo-signature").put("deviceId", deviceId).put("signedAt", t - 2 * day)
        coll("i18n")["coverage"] = JSONObject().put("generatedAt", "2026-10-12").put("base", "ar").put("total", 457).put("locales", JSONArray().apply {
            listOf("en" to 457, "fr" to 457, "es" to 457, "de" to 457, "pt-rBR" to 457, "tr" to 457, "ru" to 457, "id" to 457, "ms" to 451, "hi" to 449, "zh-rCN" to 457, "ja" to 457, "fa" to 457, "ur" to 440, "iw" to 457, "ckb" to 431).forEach { (l, n) ->
                put(JSONObject().put("locale", l).put("translated", n).put("pct", Math.round(n * 1000.0 / 457) / 10.0).put("missing", JSONArray(if (n < 457) listOf("c_words_due", "d_ai_quota_left", "e_mode_focus").take(457 - n) else emptyList())))
            }
        })
        coll("releases")["vc5"] = JSONObject().put("id", "vc5").put("vc", 5).put("name", "0.5").put("date", t - 20 * day).put("notesAr", "إصلاح فتح ملفات MOBI وتحسين البحث العربي.").put("notesEn", "MOBI fix and better Arabic search.").put("i18n", JSONObject())
        coll("releases")["vc6"] = JSONObject().put("id", "vc6").put("vc", 6).put("name", "1.0").put("date", t - day).put("notesAr", "17 لغة، وضع الاستماع، ومزامنة WebDAV.").put("notesEn", "17 languages, listening mode and WebDAV sync.")
            .put("i18n", JSONObject().put("fr", JSONObject().put("notes", "17 langues, mode écoute et synchro WebDAV.")).put("tr", JSONObject().put("notes", "17 dil, dinleme modu ve WebDAV eşitleme.")))
        coll("releases")["vc111"] = JSONObject().put("id", "vc111").put("vc", 111).put("name", "1.1.1").put("date", t - day).put("notesAr", "النسخة المجانية الكاملة، الورق والحبر، إصلاحات الإقلاع والاستقرار.").put("notesEn", "Full Free Edition, Paper & Ink, startup fixes.").put("i18n", JSONObject())
        coll("releases")["vc200"] = JSONObject().put("id", "vc200").put("vc", 200).put("name", "2.0.0").put("date", t).put("notesAr", "تحديث سطور v2.0 Ultra: 38+ صيغة ملفات، 20 ميزة عبقرية، 12 ثيماً فاخراً، حساب Google وتراسل AES-256-GCM، درع الأمان، وحديقة الإنجازات.").put("notesEn", "Sutoor v2.0 Ultra: 38+ formats, 20 Genius features, 12 luxury themes, Google E2E messenger, Security Fortress & Reading Garden.").put("i18n", JSONObject())
        coll("gusers")["reader.one@gmail.com"] = JSONObject().put("email", "reader.one@gmail.com").put("displayName", "قارئ سطور").put("vc", 200).put("lastSeen", t - 120_000L)
        coll("gusers")["sara.books@gmail.com"] = JSONObject().put("email", "sara.books@gmail.com").put("displayName", "سارة").put("vc", 210).put("lastSeen", t - 600_000L)
        coll("cusers")["ahmed.reader@gmail.com"] = JSONObject().put("userId", "STR-100201").put("email", "ahmed.reader@gmail.com").put("displayName", "أحمد محمود").put("provider", "google").put("banned", false).put("lastSeen", t - 120_000L)
        coll("cusers")["sara.lit@gmail.com"] = JSONObject().put("userId", "STR-100348").put("email", "sara.lit@gmail.com").put("displayName", "سارة علي").put("provider", "google").put("banned", false).put("lastSeen", t - 300_000L)
        coll("mod_reports")["mod_demo_01"] = JSONObject().put("id", "mod_demo_01").put("userId", "STR-998120").put("category", "EXPLICIT_VISUAL").put("reason", "تم حظر صورة مخالفة تلقائياً على الجهاز قبل الرفع (نسبة التعرّي 78%).").put("strikeCount", 2).put("dHash", "e8c49a7f103b52d1").put("status", "open").put("createdAt", t - 900_000L)
        coll("cnotifs")["ntf_demo_01"] = JSONObject().put("id", "ntf_demo_01").put("target", "all").put("title", "مرحباً في مجتمع سطور v2.1").put("body", "يمكنك الآن إرسال الكتب والاقتباسات مباشرة لأصدقائك بتشفير كامل.").put("createdAt", t - 3_600_000L)
        coll("v2policy")["global"] = JSONObject().put("enforceE2e", true).put("forceScreenShield", false).put("showcaseVersion", 200)
            .put("showcaseHeadlineAr", "سطور v2.0 Ultra — 38+ صيغة و20 ميزة عبقرية")
            .put("celebrationBannerAr", "🎉 احتفل بكل كتاب تُنهيه مع حديقة القراءة وكبسولة الزمن!")
        listOf(
            Triple("ai_report", "إجابة غير دقيقة في تلخيص الفصل الثالث (بلاغ AI)", "epub"),
            Triple("bug", "ملف MOBI يتوقف عند الفتح على الإصدار 4", "mobi"), Triple("idea", "Please add a night timer for read aloud", "epub"),
            Triple("format", "أريد دعم ملفات DjVu الكبيرة", "djvu"), Triple("question", "كيف أنقل مكتبتي لهاتف جديد؟", ""),
        ).forEachIndexed { i, (cat, msg, fmt) ->
            val id = "fb_demo00$i"
            coll("feedback")[id] = JSONObject().put("id", id).put("ts", t - i * 5 * 3_600_000L).put("vc", 111 - (i % 3)).put("sdk", 31 + i % 4).put("model", listOf("SM-T505", "Pixel 8", "SM-A515F", "Redmi Note 12", "TECNO KI7")[i])
                .put("format", fmt).put("lang", if (i == 2) "en" else "ar").put("category", cat).put("message", msg).put("status", if (i == 4) "answered" else "new")
        }
        coll("members")["m_demo_gm"] = JSONObject().put("id", "m_demo_gm").put("name", "طارق (مدير عام تجريبي)").put("role", "gm").put("createdAt", t - 5 * day).put("revoked", false)
        coll("members")["m_demo_sup"] = JSONObject().put("id", "m_demo_sup").put("name", "سلمى (دعم فني)").put("role", "support").put("createdAt", t - 2 * day).put("revoked", false)
        coll("approvals")["ap_demo_01"] = JSONObject().put("id", "ap_demo_01").put("action", "config.kill_switch").put("requestedBy", "m_demo_gm").put("reason", "ارتفاع أخطاء صيغة MOBI على الإصدار القديم").put("status", "pending").put("expiresAt", t + 48 * 3_600_000L).put("payload", JSONObject().put("flag", "converters").put("value", false))
        coll("content")["quote"] = JSONObject().put("textAr", "القراءة حياةٌ تُضاف إلى حياتك، وكل كتابٍ نافذةٌ على عالمٍ جديد.").put("textEn", "Reading adds a life to your life; every book opens a new window.").put("author", "سطور").put("book", "مختارات سطور").put("updatedAt", t)
        coll("grants")["grant_demo_support"] = JSONObject().put("id", "grant_demo_support").put("agent", "support").put("scopes", JSONArray(listOf("read:feedback", "draft:support-reply")))
            .put("exp", t + 20 * day).put("issuedAt", t - day).put("deviceId", deviceId).put("revoked", false).put("note", "demo").put("createdAt", t - day)
        coll("alerts")["a1"] = JSONObject().put("id", "a1").put("ts", t - 40 * 60_000L).put("kind", "error_spike").put("key", "fail_mobi").put("today", 63).put("avg7", 6.1)
    }

    private fun pack(id: String, kind: String, name: String, lang: String, size: Long, license: String) = JSONObject().put("id", id).put("kind", kind).put("name", name).put("lang", lang)
        .put("url", "https://packs.sutoor.app/$id.zip").put("sha256", DeviceKey.sha256Hex(id)).put("size", size).put("license", license).put("source", "").put("minVc", 0)

    private fun crashRows(days: Int): JSONArray {
        val k = if (days <= 1) 1 else if (days <= 7) 5 else 18
        val rows = listOf(listOf("mobi", 4, 33, "Pixel 8", "open_fail", 31), listOf("mobi", 4, 34, "SM-A515F", "open_fail", 22), listOf("mobi", 4, 31, "Redmi Note 12", "crash", 10),
            listOf("djvu", 6, 34, "TECNO KI7", "oom", 4), listOf("docx", 5, 33, "SM-A515F", "open_fail", 3), listOf("chm", 6, 30, "Nokia G21", "crash", 2), listOf("epub", 6, 35, "Pixel 9", "anr", 1))
        return JSONArray(rows.map { r -> JSONObject().put("format", r[0]).put("vc", r[1]).put("sdk", r[2]).put("model", r[3]).put("kind", r[4]).put("n", (r[5] as Int) * k) })
    }

    private fun group(rows: JSONArray, key: String) = JSONArray((0 until rows.length()).map { rows.getJSONObject(it) }.groupBy { it.get(key).toString() }
        .map { (k, v) -> JSONObject().put("key", k).put("n", v.sumOf { it.getInt("n") }) }.sortedByDescending { it.getInt("n") })

    private fun defaultConfig() = JSONObject()
        .put("maintenance", JSONObject().put("on", false).put("messageAr", "").put("messageEn", "").put("until", JSONObject.NULL))
        .put("flags", JSONObject().put("ai", true).put("sync", true).put("ocr", true).put("ttsVoices", true).put("broadcasts", true).put("converters", true).put("metrics", true).put("dictionary", true)
            .put("bionic", true).put("rsvp", true).put("srs", true).put("timeCapsule", true).put("messenger", true).put("googleSync", true).put("celebrations", true).put("ambientMixer", true).put("citations", true).put("allFormats", true).put("securityShield", true))
        .put("overrides", JSONArray()).put("minSupportedVc", 1).put("latestVc", 200).put("configTtlSec", 3600)

    private fun broadcast(id: String, status: String, style: String, tAr: String, tEn: String, bAr: String, bEn: String, target: JSONObject) = JSONObject()
        .put("id", id).put("status", status).put("style", style).put("titleAr", tAr).put("titleEn", tEn).put("bodyAr", bAr).put("bodyEn", bEn)
        .put("ctaLabel", JSONObject.NULL).put("ctaUrl", JSONObject.NULL).put("startAt", JSONObject.NULL).put("endAt", JSONObject.NULL).put("target", target)

    private fun createDraft(actor: String, grantId: String?, kind: String, payload: JSONObject, rationale: String): JSONObject {
        val id = "d_" + UUID.randomUUID().toString().replace("-", "").take(12)
        val d = JSONObject().put("id", id).put("kind", kind).put("payload", payload).put("rationale", rationale).put("agent", actor).put("grantId", grantId ?: JSONObject.NULL).put("status", "pending").put("createdAt", now())
        mutate(actor, "draft.create", "drafts", id, d, "agent draft ($kind)")
        return d
    }

    // ------------------------------------------------------------------ dashboard (sample metrics)
    private fun dashboard(): JSONObject {
        val failures = JSONObject().put("mobi", 63).put("djvu", 4).put("docx", 3).put("chm", 2)
        val alerts = JSONArray().put(JSONObject().put("kind", "error_spike").put("key", "fail_mobi").put("today", 63).put("avg7", 6.1))
        val plus = list("memberships").count { it.optString("plan") != "none" && (it.isNull("until") || it.optLong("until") > now()) }
        return JSONObject().put("ok", true).put("ts", now()).put("dau", 1240).put("wau", 5310)
            .put("byVersion", JSONArray().put(JSONObject().put("vc", 6).put("n", 812)).put(JSONObject().put("vc", 5).put("n", 301)).put(JSONObject().put("vc", 4).put("n", 88)).put(JSONObject().put("vc", 3).put("n", 39)))
            .put("opens", JSONObject().put("epub", 2210).put("pdf", 1830).put("mobi", 402).put("fb2", 121).put("docx", 96).put("txt", 77).put("cbz", 40))
            .put("failures", failures).put("ai", JSONObject().put("summarize", 310).put("explain", 522).put("translate", 140))
            .put("crashesToday", 38).put("newFeedback", list("feedback").count { it.optString("status") == "new" })
            .put("syncErrors", 3).put("requestsToday", 18_400).put("plusCount", plus).put("users", coll("users").size).put("alerts", alerts)
            .put("pendingDrafts", list("drafts").count { it.optString("status") == "pending" })
            .put("maintenance", get("config", "global")!!.getJSONObject("maintenance").optBoolean("on"))
            .put("auditHead", JSONObject().put("seq", audit.size).put("hash", audit.lastOrNull()?.getString("hash") ?: ""))
    }

    // ------------------------------------------------------------------ router
    override suspend fun call(method: String, path: String, body: JSONObject?, reason: String?, reauthAt: Long): JSONObject {
        if (latencyMs > 0) delay(latencyMs) // feel like a network call
        val b = body ?: JSONObject()
        val r = (reason ?: b.optString("reason")).trim()
        val actor = "owner:" + deviceId.take(8)
        val isWrite = method != "GET"
        if (isWrite && reauthAt <= 0) throw BackendException(401, "reauth_required", "Re-auth required")
        if (isWrite && r.length < 3 && !path.startsWith("/admin/agents/")) throw BackendException(400, "reason_required", "Reason required")
        val p = path.substringBefore('?')
        val q = path.substringAfter('?', "")
        fun ok() = JSONObject().put("ok", true)
        var m: MatchResult?

        if (p == "/admin/dashboard") return dashboard()
        if (p == "/admin/config" && method == "GET") return ok().put("config", get("config", "global")).put("plus", get("plus", "global"))
        if (p == "/admin/config" && method == "PUT") {
            val next = get("config", "global")!!
            val c = b.getJSONObject("config")
            for (k in listOf("maintenance", "flags", "overrides", "minSupportedVc", "latestVc", "configTtlSec", "aiQuota")) if (c.has(k)) next.put(k, c.get(k))
            return ok().put("config", next).put("seq", mutate(actor, "config.update", "config", "global", next, r))
        }
        if (p == "/admin/plus" && method == "PUT") {
            val next = get("plus", "global")!!
            val c = b.getJSONObject("plus")
            for (k in listOf("trialDays", "prices")) if (c.has(k)) next.put(k, c.get(k))
            next.put("billingLive", false)
            return ok().put("plus", next).put("seq", mutate(actor, "plus.update", "plus", "global", next, r))
        }
        if (p == "/admin/versions") return ok().put("rules", JSONArray(list("versions")))
        m = Regex("^/admin/versions/([\\w-]{1,48})$").find(p)
        if (m != null) {
            val id = m.groupValues[1]
            return if (method == "DELETE") ok().put("seq", mutate(actor, "version.delete", "versions", id, null, r))
            else ok().put("seq", mutate(actor, "version.upsert", "versions", id, b.getJSONObject("rule").put("id", id), r))
        }
        if (p == "/admin/broadcasts") return ok().put("broadcasts", JSONArray(list("broadcasts").map {
            val live = it.optString("status") == "live"
            it.put("stats", JSONObject().put("delivered", if (live) 3920 else 0).put("seen", if (live) 2875 else 0).put("clicked", if (live) 214 else 0).put("dismissed", if (live) 640 else 0))
        }))
        m = Regex("^/admin/broadcasts/([\\w-]{1,48})$").find(p)
        if (m != null) {
            val id = m.groupValues[1]
            return if (method == "DELETE") ok().put("seq", mutate(actor, "broadcast.delete", "broadcasts", id, null, r))
            else ok().put("seq", mutate(actor, "broadcast.upsert", "broadcasts", id, b.getJSONObject("broadcast").put("id", id), r))
        }
        if (p == "/admin/users") {
            val query = java.net.URLDecoder.decode(q.substringAfter("q=", "").substringBefore('&'), "UTF-8").lowercase()
            return ok().put("users", JSONArray(list("users").filter { query.isEmpty() || it.getString("id").lowercase().contains(query) || it.optString("email").lowercase().contains(query) }
                .map { it.put("membership", get("memberships", it.getString("id")) ?: JSONObject.NULL) }))
        }
        m = Regex("^/admin/users/([\\w@.+-]{1,96})(?:/(suspend|signout-all|reset-sync))?$").find(p)
        if (m != null) {
            val id = m.groupValues[1]; val op = m.groupValues[2]
            val u = get("users", id) ?: throw BackendException(404, "user_not_found", "User not found")
            return when {
                method == "GET" -> ok().put("user", u).put("membership", get("memberships", id) ?: JSONObject.NULL)
                op == "suspend" -> { val s = b.optBoolean("suspended", true); ok().put("seq", mutate(actor, if (s) "user.suspend" else "user.unsuspend", "users", id, u.put("suspended", s).put("suspendReason", if (s) r else JSONObject.NULL), r)) }
                op == "signout-all" -> ok().put("seq", mutate(actor, "user.signout_all", "users", id, u.put("sessionsEpoch", u.optInt("sessionsEpoch") + 1), r))
                op == "reset-sync" -> ok().put("seq", mutate(actor, "user.reset_sync", "users", id, u.put("syncEpoch", u.optInt("syncEpoch") + 1).put("syncBytes", 0), r))
                method == "DELETE" -> {
                    coll("users").remove(id); coll("memberships").remove(id)
                    ok().put("seq", append(actor, "user.delete", "users", id, r, JSONObject().put("emailHash", DeviceKey.sha256Hex(u.optString("email")).take(16)), null))
                }
                else -> throw BackendException(404, "not_found", "Not found")
            }
        }
        m = Regex("^/admin/memberships/([\\w@.+-]{1,96})$").find(p)
        if (m != null) {
            val id = m.groupValues[1]
            val cur = get("memberships", id) ?: JSONObject().put("userId", id).put("plan", "none").put("until", JSONObject.NULL)
            val op = b.optString("op", "grant")
            val next = if (op == "revoke") JSONObject(cur.toString()).put("plan", "none").put("until", JSONObject.NULL).put("source", "admin") else {
                val plan = b.optString("plan", "monthly").takeIf { it in listOf("monthly", "yearly", "lifetime") } ?: "monthly"
                val days = if (plan == "lifetime") null else b.optLong("days", if (plan == "yearly") 365 else 30).coerceIn(1, 3660)
                val base = if (op == "extend" && !cur.isNull("until") && cur.optLong("until") > now()) cur.optLong("until") else now()
                JSONObject().put("userId", id).put("plan", plan).put("until", days?.let { base + it * day } ?: JSONObject.NULL).put("source", "admin").put("note", b.optString("note"))
            }
            return ok().put("membership", next).put("seq", mutate(actor, "membership.$op", "memberships", id, next, r))
        }
        if (p == "/admin/promos") return ok().put("promos", JSONArray(list("promos")))
        m = Regex("^/admin/promos/([A-Z0-9_-]{3,32})$").find(p)
        if (m != null) {
            val code = m.groupValues[1]
            return if (method == "DELETE") ok().put("seq", mutate(actor, "promo.delete", "promos", code, null, r))
            else ok().put("seq", mutate(actor, "promo.upsert", "promos", code, b.getJSONObject("promo").put("code", code).put("used", get("promos", code)?.optInt("used") ?: 0), r))
        }
        if (p == "/admin/devices") return ok().put("devices", JSONArray(list("devices")))
        m = Regex("^/admin/devices/([A-Za-z0-9_-]{8,64})$").find(p)
        if (m != null && method == "DELETE") {
            val id = m.groupValues[1]
            if (id == deviceId) throw BackendException(400, "cannot_revoke_self", "You cannot revoke the device you are using")
            val d = get("devices", id) ?: throw BackendException(404, "not_found", "Not found")
            return ok().put("seq", mutate(actor, "device.revoke", "devices", id, d.put("revoked", true), r))
        }
        if (p == "/admin/audit") return ok().put("entries", JSONArray(audit.reversed().take(100).map { auditOut(it) })).put("chain", verifyChain())
        m = Regex("^/admin/audit/(\\d+)/rollback$").find(p)
        if (m != null) {
            val e = audit.getOrNull(m.groupValues[1].toInt() - 1) ?: throw BackendException(404, "entry_not_found", "Entry not found")
            val c = e.opt("coll") as? String
            if (c == null || c !in setOf("config", "versions", "broadcasts", "memberships", "promos", "plus", "users") || e.getString("action") == "user.delete")
                throw BackendException(400, "not_rollbackable", "This entry cannot be rolled back")
            val id = e.getString("docId")
            val cur = get(c, id)?.let { Canonical.of(it) }
            if (!b.optBoolean("force") && cur != (e.opt("afterS") as? String)) throw BackendException(409, "changed_since", "Changed since; roll back the newer entry first")
            val restored = (e.opt("beforeS") as? String)?.let { JSONObject(it) }
            return ok().put("restored", restored ?: JSONObject.NULL).put("seq", mutate(actor, "rollback", c, id, restored, r, e.getInt("seq")))
        }
        if (p == "/admin/grants" && method == "GET") return ok().put("grants", JSONArray(list("grants")))
        if (p == "/admin/grants" && method == "POST") {
            val g = b.getJSONObject("grant")
            if (b.optString("ownerSig").length < 40) throw BackendException(401, "bad_grant_signature", "Grant must be owner-signed")
            val doc = JSONObject(g.toString()).put("deviceId", deviceId).put("ownerSig", b.getString("ownerSig")).put("revoked", false).put("createdAt", now())
            val seq = mutate(actor, "grant.create", "grants", g.getString("id"), doc, r)
            return ok().put("grant", doc).put("token", "sgt_" + g.getString("id") + ".DEMO-" + UUID.randomUUID().toString().take(8)).put("seq", seq)
        }
        m = Regex("^/admin/grants/([\\w-]{8,64})$").find(p)
        if (m != null && method == "DELETE") {
            val g = get("grants", m.groupValues[1]) ?: throw BackendException(404, "not_found", "Not found")
            return ok().put("seq", mutate(actor, "grant.revoke", "grants", g.getString("id"), g.put("revoked", true).put("revokedAt", now()), r.ifEmpty { "revoked" }))
        }
        if (p == "/admin/drafts") return ok().put("drafts", JSONArray(list("drafts")))
        m = Regex("^/admin/drafts/([\\w-]{8,64})/(approve|reject)$").find(p)
        if (m != null) {
            val d = get("drafts", m.groupValues[1]) ?: throw BackendException(404, "not_found", "Not found")
            if (d.optString("status") != "pending") throw BackendException(409, "already_decided", "Already decided")
            val approve = m.groupValues[2] == "approve"
            var applied: Any = JSONObject.NULL
            if (approve) {
                val by = "$actor (draft ${d.getString("id")} by ${d.getString("agent")})"
                val pl = d.getJSONObject("payload")
                applied = when (d.getString("kind")) {
                    "broadcast" -> { val id = pl.optString("id").ifEmpty { "b_" + d.getString("id").drop(2) }; JSONObject().put("seq", mutate(by, "broadcast.upsert", "broadcasts", id, JSONObject(pl.toString()).put("id", id), r)) }
                    "version-rule" -> { val id = pl.optString("id").ifEmpty { "r_" + d.getString("id").drop(2) }; JSONObject().put("seq", mutate(by, "version.upsert", "versions", id, JSONObject(pl.toString()).put("id", id).put("enabled", true), r)) }
                    "flag" -> { val c = get("config", "global")!!; c.getJSONObject("flags").put(pl.getString("flag"), pl.getBoolean("value")); JSONObject().put("seq", mutate(by, "config.update", "config", "global", c, r)) }
                    "promo" -> { val code = pl.optString("code").uppercase(); JSONObject().put("seq", mutate(by, "promo.upsert", "promos", code, JSONObject(pl.toString()).put("code", code).put("used", 0).put("active", true), r)) }
                    "translation" -> {
                        val c = if (pl.optString("coll") == "releases") "releases" else "broadcasts"
                        val doc = get(c, pl.optString("id")) ?: throw BackendException(400, "bad_draft_payload", "Target gone")
                        val merged = doc.optJSONObject("i18n") ?: JSONObject()
                        pl.optJSONObject("i18n")?.let { src -> src.keys().forEach { k -> merged.put(k, src.get(k)) } }
                        JSONObject().put("seq", mutate(by, if (c == "releases") "release.translate" else "broadcast.translate", c, doc.getString("id"), doc.put("i18n", merged), r))
                    }
                    else -> JSONObject().put("note", "approved text; the owner sends it himself")
                }
            }
            val next = d.put("status", if (approve) "approved" else "rejected").put("decidedAt", now()).put("applied", applied)
            mutate(actor, "draft." + m.groupValues[2], "drafts", next.getString("id"), next, r)
            return ok().put("draft", next)
        }
        m = Regex("^/admin/agents/(health|release|support|growth)/run$").find(p)
        if (m != null) {
            val agent = m.groupValues[1]
            val g = list("grants").firstOrNull { it.optString("agent") == agent && !it.optBoolean("revoked") && it.optLong("exp") > now() }
                ?: throw BackendException(403, "no_active_grant", "Grant this agent first (owner-signed, scoped, expiring).")
            val scopes = g.getJSONArray("scopes").let { a -> (0 until a.length()).map { a.getString(it) } }
            val out = JSONArray()
            when (agent) {
                "health" -> if ("draft:broadcast" in scopes) out.put(createDraft("agent:health", g.getString("id"), "broadcast", broadcast("", "draft", "banner", "نعمل على إصلاح", "Fix on the way", "لاحظنا مشكلة في فتح بعض ملفات MOBI والإصلاح في الطريق.", "Some MOBI files fail to open; a fix is coming.", JSONObject().put("minVc", 4).put("maxVc", 4)).apply { remove("id") }, "ارتفاع فشل MOBI على الإصدار 4."))
                "release" -> if ("draft:version-rule" in scopes) out.put(createDraft("agent:release", g.getString("id"), "version-rule", JSONObject().put("action", "warn").put("minVc", 1).put("maxVc", 4).put("messageAr", "يتوفر إصدار أحدث من سطور.").put("messageEn", "A newer Sutoor is available.").put("rolloutPct", 100), "الإصدارات الأقدم من 5 تتلقى تذكيرًا لطيفًا."))
                "growth" -> if ("draft:broadcast" in scopes) out.put(createDraft("agent:growth", g.getString("id"), "broadcast", broadcast("", "draft", "card", "جرّب سطور بلس 7 أيام", "Try Sutoor Plus for 7 days", "مزامنة بين أجهزتك وإحصاءات قراءة.", "Sync and reading stats.", JSONObject().put("tiers", JSONArray().put("free"))).apply { remove("id") }, "بطاقة لطيفة للمستخدمين المجانيين فقط."))
                "support" -> if ("draft:support-reply" in scopes) out.put(createDraft("agent:support", g.getString("id"), "support-reply", JSONObject().put("question", b.optString("question")).put("replyAr", "أهلًا بك، شكرًا لتواصلك مع سطور. حدّث التطبيق لآخر إصدار، وإن استمرت المشكلة أرسل لنا نوع الملف وإصدار أندرويد.").put("replyEn", "Hi, thanks for contacting Sutoor. Please update to the latest version; if it persists send us the file type and Android version."), "ردّ مقترح؛ أنت تعدّله وترسله بنفسك."))
            }
            return ok().put("agent", agent).put("drafts", out)
        }
        // ---------------------------------------------------------------- 1.0 tools (#180-#186, #195, #197, #200)
        if (p == "/admin/alerts") return ok().put("alerts", JSONArray(list("alerts").filter { it.optLong("ts") > (q.substringAfter("since=", "0").substringBefore('&').toLongOrNull() ?: 0) }))
            .put("live", dashboard().getJSONArray("alerts")).put("pendingDrafts", list("drafts").count { it.optString("status") == "pending" }).put("newFeedback", list("feedback").count { it.optString("status") == "new" })
        if (p == "/admin/crashes") {
            val days = q.substringAfter("days=", "7").substringBefore('&').toIntOrNull() ?: 7
            val rows = crashRows(days)
            return ok().put("days", days).put("rows", rows).put("byFormat", group(rows, "format")).put("byVersion", group(rows, "vc")).put("bySdk", group(rows, "sdk")).put("byModel", group(rows, "model"))
        }
        if (p == "/admin/experiments") return ok().put("experiments", JSONArray(list("experiments").map { e ->
            val st = JSONObject()
            e.getJSONArray("variants").let { v -> (0 until v.length()).forEach { i -> val name = v.getJSONObject(i).getString("name"); val okN = 900 + i * 130; val errN = if (e.optString("status") == "stopped" && i == 0) 77 else 12 + i * 5; st.put(name, JSONObject().put("ok", okN).put("err", errN).put("rate", errN.toDouble() / (okN + errN))) } }
            e.put("stats", st)
        }))
        m = Regex("^/admin/experiments/([a-z0-9_]{2,32})$").find(p)
        if (m != null) {
            val id = m.groupValues[1]
            if (method == "DELETE") return ok().put("seq", mutate(actor, "experiment.delete", "experiments", id, null, r))
            val e = b.getJSONObject("experiment").put("id", id)
            val v = e.optJSONArray("variants") ?: JSONArray()
            val total = (0 until v.length()).sumOf { v.getJSONObject(it).optInt("pct") }
            if (v.length() < 2 || total > 100) throw BackendException(400, "bad_experiment", "2–6 variants with unique names, total ≤ 100%.")
            if (!e.has("createdAt")) e.put("createdAt", get("experiments", id)?.optLong("createdAt") ?: now())
            return ok().put("experiment", e).put("seq", mutate(actor, "experiment.upsert", "experiments", id, e, r))
        }
        if (p == "/admin/packs" && method == "GET") return ok().put("doc", get("packs", "manifest") ?: JSONObject.NULL)
        if (p == "/admin/packs" && method == "PUT") {
            val mf = b.getJSONObject("manifest")
            val prev = get("packs", "manifest")?.getJSONObject("manifest")?.optInt("version") ?: 0
            if (mf.optInt("version") <= prev) throw BackendException(409, "version_not_increasing", "Manifest version must grow")
            if (b.optString("sig").length < 40) throw BackendException(401, "bad_manifest_signature", "Manifest must be signed by this device")
            val doc = JSONObject().put("manifest", mf).put("sig", b.getString("sig")).put("deviceId", deviceId).put("signedAt", now())
            return ok().put("doc", doc).put("seq", mutate(actor, "packs.publish", "packs", "manifest", doc, r))
        }
        if (p == "/admin/i18n-coverage" && method == "GET") return ok().put("report", get("i18n", "coverage") ?: JSONObject.NULL)
        if (p == "/admin/i18n-coverage" && method == "PUT") return ok().put("seq", mutate(actor, "i18n.coverage", "i18n", "coverage", b.getJSONObject("report"), r))
        if (p == "/admin/releases") return ok().put("releases", JSONArray(list("releases").sortedByDescending { it.optInt("vc") }))
        m = Regex("^/admin/releases/(\\d{1,7})$").find(p)
        if (m != null) {
            val id = "vc" + m.groupValues[1]
            if (method == "DELETE") return ok().put("seq", mutate(actor, "release.delete", "releases", id, null, r))
            val x = b.getJSONObject("release")
            val rel = JSONObject().put("id", id).put("vc", m.groupValues[1].toInt()).put("name", x.optString("name")).put("date", x.opt("date") ?: JSONObject.NULL)
                .put("notesAr", x.optString("notesAr")).put("notesEn", x.optString("notesEn")).put("i18n", x.optJSONObject("i18n") ?: get("releases", id)?.optJSONObject("i18n") ?: JSONObject())
            return ok().put("release", rel).put("seq", mutate(actor, "release.upsert", "releases", id, rel, r))
        }
        if (p == "/admin/feedback") return ok().put("feedback", JSONArray(list("feedback").sortedByDescending { it.optLong("ts") }))
        m = Regex("^/admin/feedback/(fb_[\\w-]{6,40})$").find(p)
        if (m != null) {
            val f = get("feedback", m.groupValues[1]) ?: throw BackendException(404, "not_found", "Not found")
            val st = b.optString("status", "read")
            return ok().put("seq", mutate(actor, "feedback.$st", "feedback", m.groupValues[1], f.put("status", st), r))
        }
        if (p == "/admin/backup") {
            val docsArr = JSONArray()
            docs.keys.sorted().filter { it != "sessions" && it != "security" && it != "grant_tokens" }.forEach { c -> coll(c).keys.sorted().forEach { id -> docsArr.put(JSONObject().put("coll", c).put("id", id).put("updated", now()).put("v", get(c, id))) } }
            val snap = JSONObject().put("kind", "sutoor-backup").put("version", 1).put("ts", now()).put("docs", docsArr).put("audit", JSONArray(audit.map { auditOut(it) })).put("metrics", JSONArray()).put("chain", verifyChain())
            return ok().put("snapshot", snap).put("sha256", DeviceKey.sha256Hex(Canonical.of(snap)))
        }
        if (p == "/admin/agents/l10n/run") {
            val g = list("grants").firstOrNull { it.optString("agent") == "l10n" && !it.optBoolean("revoked") && it.optLong("exp") > now() }
                ?: throw BackendException(403, "no_active_grant", "Grant the localisation agent first (draft:translation).")
            val tg = b.optJSONObject("target") ?: JSONObject()
            val c = if (tg.optString("coll") == "releases") "releases" else "broadcasts"
            val doc = get(c, tg.optString("id")) ?: throw BackendException(404, "target_not_found", "Target not found")
            val src = if (c == "broadcasts") JSONObject().put("title", doc.optString("titleEn").ifEmpty { doc.optString("titleAr") }).put("body", doc.optString("bodyEn").ifEmpty { doc.optString("bodyAr") })
                else JSONObject().put("notes", doc.optString("notesEn").ifEmpty { doc.optString("notesAr") })
            val have = doc.optJSONObject("i18n") ?: JSONObject()
            val targets = L10N.filter { it != "ar" && it != "en" && !have.has(it) }
            val i18n = JSONObject(); targets.forEach { i18n.put(it, JSONObject(src.toString()).put("review", true)) }
            val d = createDraft("agent:l10n", g.getString("id"), "translation", JSONObject().put("coll", c).put("id", doc.getString("id")).put("i18n", i18n).put("machine", false).put("missing", JSONArray(targets)),
                "لا يوجد مزوّد ذكاء اصطناعي في الوضع التجريبي: ${targets.size} لغة معبأة بالإنجليزية ومعلَّمة للمراجعة.")
            return ok().put("agent", "l10n").put("drafts", JSONArray().put(d))
        }
        // ---------------------------------------------------------------- V2-1 RBAC + Daily Content + Audit Verify
        if (p == "/admin/me") return ok().put("role", "owner").put("deviceId", deviceId).put("perms", JSONArray(listOf("*")))
        if (p == "/admin/audit/verify") return ok().put("ok", true).put("verified", audit.size).put("chain", verifyChain())
        if (p == "/admin/members" && method == "GET") return ok().put("members", JSONArray(list("members")))
        m = Regex("^/admin/members/([\\w-]{3,64})$").find(p)
        if (m != null && method == "DELETE") {
            val mem = get("members", m.groupValues[1]) ?: throw BackendException(404, "not_found", "Not found")
            return ok().put("seq", mutate(actor, "member.revoke", "members", m.groupValues[1], mem.put("revoked", true), r.ifEmpty { "revoked" }))
        }
        if (p == "/admin/invites" && method == "GET") return ok().put("invites", JSONArray(list("invites")))
        if (p == "/admin/invites" && method == "POST") {
            val id = "inv_" + UUID.randomUUID().toString().take(8)
            val code = "STR-" + UUID.randomUUID().toString().uppercase().take(8)
            val ttlH = b.optInt("ttlHours", 24).coerceIn(1, 168)
            val inv = JSONObject().put("id", id).put("name", b.optString("name")).put("role", b.optString("role", "support")).put("expiresAt", now() + ttlH * 3_600_000L).put("used", false).put("revoked", false)
            val seq = mutate(actor, "invite.create", "invites", id, inv, r.ifEmpty { "invite" })
            return ok().put("invite", inv).put("code", code).put("seq", seq)
        }
        m = Regex("^/admin/invites/([\\w-]{3,64})$").find(p)
        if (m != null && method == "DELETE") {
            val inv = get("invites", m.groupValues[1]) ?: throw BackendException(404, "not_found", "Not found")
            return ok().put("seq", mutate(actor, "invite.revoke", "invites", m.groupValues[1], inv.put("revoked", true), r.ifEmpty { "revoked" }))
        }
        if (p == "/admin/staff-grants" && method == "GET") return ok().put("grants", JSONArray(list("staff_grants")))
        m = Regex("^/admin/staff-grants/([\\w-]{3,64})$").find(p)
        if (m != null && method == "DELETE") {
            val g = get("staff_grants", m.groupValues[1]) ?: throw BackendException(404, "not_found", "Not found")
            return ok().put("seq", mutate(actor, "staff_grant.revoke", "staff_grants", m.groupValues[1], g.put("revoked", true), r.ifEmpty { "revoked" }))
        }
        if (p == "/admin/approvals" && method == "GET") return ok().put("approvals", JSONArray(list("approvals")))
        m = Regex("^/admin/approvals/([\\w-]{3,64})/(approve|reject)$").find(p)
        if (m != null && method == "POST") {
            val ap = get("approvals", m.groupValues[1]) ?: throw BackendException(404, "not_found", "Not found")
            val nextSt = if (m.groupValues[2] == "approve") "approved" else "rejected"
            val next = ap.put("status", nextSt).put("decidedAt", now()).put("decidedBy", actor)
            return ok().put("approval", next).put("seq", mutate(actor, "approval.$nextSt", "approvals", m.groupValues[1], next, r.ifEmpty { nextSt }))
        }
        if (p == "/admin/content/quote" && method == "GET") return ok().put("content", get("content", "quote") ?: JSONObject())
        if (p == "/admin/content/quote" && method == "PUT") {
            val c = b.optJSONObject("content") ?: JSONObject()
            return ok().put("content", c).put("seq", mutate(actor, "content.quote", "content", "quote", c, r.ifEmpty { "quote" }))
        }
        if (p == "/admin/v2/overview" && method == "GET") {
            return ok()
                .put("googleUsersCount", coll("gusers").size)
                .put("googleUsers", JSONArray(list("gusers")))
                .put("encryptedMessagesCount", coll("e2emsgs").size)
                .put("recentMessages", JSONArray(list("e2emsgs")))
                .put("policy", get("v2policy", "global") ?: JSONObject())
        }
        if (p == "/admin/v2/policy" && method == "PUT") {
            val pol = b.optJSONObject("policy") ?: JSONObject()
            return ok().put("policy", pol).put("seq", mutate(actor, "v2.policy", "v2policy", "global", pol, r.ifEmpty { "policy" }))
        }
        if (p == "/admin/v2/message" && method == "POST") {
            val id = "adm_" + UUID.randomUUID().toString().take(8)
            val msg = JSONObject().put("id", id).put("from", "owner@sutoor.app").put("to", b.optString("to")).put("ciphertext", b.optString("ciphertext")).put("createdAt", now())
            return ok().put("id", id).put("seq", mutate(actor, "v2.message_send", "e2emsgs", id, msg, r.ifEmpty { "dispatch" }))
        }
        if (p == "/admin/community/overview" && method == "GET") {
            val reps = list("mod_reports")
            return ok()
                .put("membersCount", coll("cusers").size)
                .put("members", JSONArray(list("cusers")))
                .put("openReportsCount", reps.count { it.optString("status") == "open" })
                .put("reports", JSONArray(reps))
                .put("sharedBooksCount", coll("shared_books").size + 14)
                .put("notifications", JSONArray(list("cnotifs")))
        }
        if (p == "/admin/community/moderate" && method == "POST") {
            val uid = b.optString("userId")
            val rid = b.optString("reportId")
            val op = b.optString("op", "ban")
            list("cusers").firstOrNull { it.optString("userId") == uid }?.let { u ->
                val nextU = JSONObject(u.toString()).put("banned", op == "ban")
                coll("cusers")[u.getString("email")] = nextU
            }
            if (rid.isNotBlank()) get("mod_reports", rid)?.let { rep ->
                coll("mod_reports")[rid] = rep.put("status", "resolved").put("resolution", op)
            }
            return ok().put("seq", append(actor, "community.$op", "mod_reports", rid.ifBlank { uid }, r.ifEmpty { op }, null, JSONObject().put("userId", uid).put("op", op)))
        }
        if (p == "/admin/community/notify" && method == "POST") {
            val id = "ntf_" + UUID.randomUUID().toString().take(8)
            val n = JSONObject().put("id", id).put("target", b.optString("target", "all")).put("title", b.optString("title")).put("body", b.optString("body")).put("createdAt", now())
            return ok().put("id", id).put("seq", mutate(actor, "community.notify", "cnotifs", id, n, r.ifEmpty { "notify" }))
        }
        throw BackendException(404, "not_found", "Not found: $p")
    }
}
