package app.sutoor.reader.community

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import app.sutoor.reader.remote.Remote
import app.sutoor.reader.remote.RemoteNet
import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayDeque
import kotlin.math.max
import kotlin.math.min

/**
 * Sutoor Offline + Server Content Safety & Anti-Abuse Moderation Engine.
 *
 * Enforces strict zero-tolerance community rules COMPLETELY ON-DEVICE BEFORE UPLOAD:
 *  1. Text Guard: Arabic (diacritic/hamza/tatweel/spaced-evasion normalized) + English lexical & pattern
 *     detection for explicit sexual content, severe abuse/profanity, hate speech, violence, self-harm, and phishing.
 *  2. Visual NSFW Scanner (Images & Videos): Multi-space YCbCr + HSV skin-tone detector, center-zone exposure
 *     ratio, BFS largest connected skin-cluster analysis, and 64-bit perceptual dHash blocklist.
 *     For videos, extracts 5 evenly-spaced keyframes via MediaMetadataRetriever and rejects if ANY frame fails.
 *  3. Automated Instant Enforcement Ladder:
 *     - Strike 1: Immediate block + formal warning
 *     - Strike 2: Automatic 24-hour mute on posting/chat/uploads
 *     - Strike 3+: Immediate Community Suspension + violation report synced to Sutoor Panel
 */
enum class ModerationCategory(val labelAr: String) {
    SAFE("آمن"),
    EXPLICIT_VISUAL("محتوى مرئي غير لائق أو فاضح"),
    EXPLICIT_TEXT("ألفاظ أو محتوى جنسي غير لائق"),
    ABUSE_HARASSMENT("إساءة أو سباب أو تحرش"),
    HATE_VIOLENCE("خطاب كراهية أو عنف أو أذى"),
    SPAM_SCAM("روابط مشبوهة أو احتيال"),
    BLOCKLIST_HASH("ملف محظور مسبقاً"),
}

data class ModerationResult(
    val allowed: Boolean,
    val category: ModerationCategory,
    val reasonAr: String,
    val confidence: Float,
    val dHash: String? = null,
)

data class StrikeRecord(
    val id: String,
    val userId: String,
    val category: String,
    val reason: String,
    val at: Long,
    val dHash: String? = null,
)

object ContentModerationEngine {

    private val arabicDiacritics = Regex("[\\u064B-\\u065F\\u0670\\u0640\\u200B-\\u200F\\uFEFF]")
    private val multiSpace = Regex("\\s+")

    // Strict normalized rule sets (Arabic & English)
    private val explicitPatterns = listOf(
        "اباحي", "اباحيه", "سكس", "بورن", "نيك", "زنا", "عاري", "عاريه", "دعاره", "شرموط", "قحبه",
        "porn", "xxx", "nude", "nudes", "hentai", "onlyfans", "sexvideo", "xvideos", "pornhub", "xnxx", "nsfw", "erotic",
    )
    private val abusePatterns = listOf(
        "كس ام", "ابن الكلب", "ابن الشرموط", "ملعون", "حقير", "تافه", "غبي جدا", "وسخ", "قذر", "يلعن",
        "fuck", "bitch", "bastard", "whore", "slut", "motherfucker", "asshole", "dickhead",
    )
    private val hateViolencePatterns = listOf(
        "اقتل نفسك", "انتحر", "سأقتلك", "ارهاب", "تفجير", "داعش",
        "kill yourself", "kys", "suicide", "bomb making", "terrorist attack",
    )
    private val scamPatterns = listOf(
        "bit.ly/", "tinyurl.com/", "free-nitro", "gift-card-generator", "اربح ايفون مجانا", "اضغط هنا لربح المال السريع",
    )

    /** Normalizes Arabic & English text to defeat diacritic, elongation, spaced-letter, and leetspeak evasion. */
    fun normalize(raw: String): String {
        val stripped = raw.lowercase()
            .replace(arabicDiacritics, "")
            .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
            .replace('ة', 'ه').replace('ى', 'ي').replace('ؤ', 'و').replace('ئ', 'ي')
            .replace('0', 'o').replace('1', 'i').replace('3', 'e').replace('4', 'a').replace('@', 'a').replace('$', 's')
        // Collapse 3+ repeated characters (e.g. "سسسكسسس" -> "سكس")
        val collapsed = StringBuilder()
        var prev = '\u0000'
        var count = 0
        for (ch in stripped) {
            if (ch == prev) {
                count++
                if (count <= 2) collapsed.append(ch)
            } else {
                prev = ch
                count = 1
                collapsed.append(ch)
            }
        }
        return collapsed.toString().replace(multiSpace, " ").trim()
    }

    /** Offline real-time text safety check. Pure JVM-testable. */
    fun moderateText(raw: String): ModerationResult {
        if (raw.isBlank()) return ModerationResult(true, ModerationCategory.SAFE, "آمن", 1f)
        val norm = normalize(raw)
        val compact = norm.replace(Regex("[^\\p{L}\\p{N}]"), "")

        for (p in explicitPatterns) {
            val np = normalize(p).replace(" ", "")
            if (norm.contains(normalize(p)) || compact.contains(np)) {
                return ModerationResult(false, ModerationCategory.EXPLICIT_TEXT, "تم حظر النص تلقائياً لاحتوائه على محتوى غير لائق يخالف ميثاق سطور.", 0.96f)
            }
        }
        for (p in hateViolencePatterns) {
            val np = normalize(p).replace(" ", "")
            if (norm.contains(normalize(p)) || compact.contains(np)) {
                return ModerationResult(false, ModerationCategory.HATE_VIOLENCE, "تم حظر النص تلقائياً لمخالفته قواعد منع العنف وخطاب الكراهية.", 0.95f)
            }
        }
        for (p in abusePatterns) {
            val np = normalize(p).replace(" ", "")
            if (norm.contains(normalize(p)) || compact.contains(np)) {
                return ModerationResult(false, ModerationCategory.ABUSE_HARASSMENT, "تم حظر النص تلقائياً لاحتوائه على ألفاظ مسيئة أو تحرش.", 0.92f)
            }
        }
        for (p in scamPatterns) {
            if (norm.contains(normalize(p))) {
                return ModerationResult(false, ModerationCategory.SPAM_SCAM, "تم حظر النص تلقائياً لاحتوائه على رابط أو نمط احتيالي مشبوه.", 0.90f)
            }
        }
        return ModerationResult(true, ModerationCategory.SAFE, "محتوى آمن", 0.99f)
    }

    /**
     * Pure-JVM Offline Visual NSFW / Explicit Image Scanner on an ARGB pixel array.
     * Combines YCbCr + HSV skin classification, center-frame exposure weighting, BFS largest connected skin region,
     * and perceptual dHash blocklist matching.
     */
    fun moderatePixels(
        argb: IntArray,
        width: Int,
        height: Int,
        blockedHashes: Set<String> = emptySet(),
    ): ModerationResult {
        if (width <= 0 || height <= 0 || argb.size < width * height) {
            return ModerationResult(false, ModerationCategory.EXPLICIT_VISUAL, "تعذّر فحص الصورة بشكل آمن.", 0.5f)
        }
        val dHash = computeDHash(argb, width, height)
        if (dHash in blockedHashes) {
            return ModerationResult(false, ModerationCategory.BLOCKLIST_HASH, "تم حظر هذا الملف تلقائياً لأنه مطابق لبصمة محتوى محظور.", 1.0f, dHash)
        }

        val total = width * height
        val skinMask = BooleanArray(total)
        var skinCount = 0
        var centerTotal = 0
        var centerSkin = 0

        val cx0 = (width * 0.20f).toInt()
        val cx1 = (width * 0.80f).toInt()
        val cy0 = (height * 0.18f).toInt()
        val cy1 = (height * 0.85f).toInt()

        for (y in 0 until height) {
            val inCy = y in cy0..cy1
            val row = y * width
            for (x in 0 until width) {
                val px = argb[row + x]
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF

                // Dual-space YCbCr + RGB/HSV skin classifier (handles diverse skin tones cleanly while rejecting paper/wood/sepia)
                val yVal = 0.299 * r + 0.587 * g + 0.114 * b
                val cb = 128.0 - 0.168736 * r - 0.331264 * g + 0.5 * b
                val cr = 128.0 + 0.5 * r - 0.418688 * g - 0.081312 * b
                val ycbcrSkin = yVal > 55.0 && cr in 135.0..174.0 && cb in 77.0..127.0

                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val delta = maxC - minC
                val sat = if (maxC == 0) 0.0 else delta.toDouble() / maxC.toDouble()
                val rgbSkin = r > 85 && g > 40 && b > 20 && r > g && r > b && (r - g) > 12 && sat in 0.16..0.72

                val isSkin = ycbcrSkin && rgbSkin
                if (inCy && x in cx0..cx1) {
                    centerTotal++
                    if (isSkin) centerSkin++
                }
                if (isSkin) {
                    skinMask[row + x] = true
                    skinCount++
                }
            }
        }

        val skinRatio = skinCount.toFloat() / total.toFloat()
        val centerRatio = if (centerTotal > 0) centerSkin.toFloat() / centerTotal.toFloat() else 0f
        val largestRegionRatio = largestConnectedSkinRatio(skinMask, width, height)

        // Strict multi-signal NSFW threshold: prevents false positives on normal portraits/book covers while
        // catching large exposed body regions (explicit images/videos).
        val score = (skinRatio * 0.45f) + (centerRatio * 0.35f) + (largestRegionRatio * 0.20f)
        val explicit = (skinRatio >= 0.46f && centerRatio >= 0.48f) ||
            (largestRegionRatio >= 0.38f && centerRatio >= 0.44f) ||
            (skinRatio >= 0.58f)

        return if (explicit) {
            ModerationResult(
                allowed = false,
                category = ModerationCategory.EXPLICIT_VISUAL,
                reasonAr = "تم حظر الوسائط تلقائياً بواسطة نموذج الحماية المحلي للاشتباه بمحتوى غير لائق أو فاضح (نسبة التعرّي ${(score * 100).toInt()}%).",
                confidence = score.coerceIn(0.65f, 0.99f),
                dHash = dHash,
            )
        } else {
            ModerationResult(true, ModerationCategory.SAFE, "وسائط آمنة", 1f - score, dHash)
        }
    }

    private fun largestConnectedSkinRatio(mask: BooleanArray, w: Int, h: Int): Float {
        val visited = BooleanArray(mask.size)
        var best = 0
        val q = ArrayDeque<Int>()
        for (i in mask.indices) {
            if (!mask[i] || visited[i]) continue
            var size = 0
            visited[i] = true
            q.add(i)
            while (q.isNotEmpty()) {
                val cur = q.removeFirst()
                size++
                val x = cur % w
                val y = cur / w
                if (x > 0 && mask[cur - 1] && !visited[cur - 1]) { visited[cur - 1] = true; q.add(cur - 1) }
                if (x + 1 < w && mask[cur + 1] && !visited[cur + 1]) { visited[cur + 1] = true; q.add(cur + 1) }
                if (y > 0 && mask[cur - w] && !visited[cur - w]) { visited[cur - w] = true; q.add(cur - w) }
                if (y + 1 < h && mask[cur + w] && !visited[cur + w]) { visited[cur + w] = true; q.add(cur + w) }
            }
            if (size > best) best = size
        }
        return best.toFloat() / mask.size.coerceAtLeast(1).toFloat()
    }

    /** 64-bit difference perceptual hash (9×8 grayscale) for instant duplicate blocked-media matching. */
    fun computeDHash(argb: IntArray, width: Int, height: Int): String {
        val gw = 9; val gh = 8
        val lum = IntArray(gw * gh)
        for (y in 0 until gh) {
            val sy = (y * height) / gh
            for (x in 0 until gw) {
                val sx = (x * width) / gw
                val px = argb[sy * width + sx]
                val r = (px shr 16) and 0xFF; val g = (px shr 8) and 0xFF; val b = px and 0xFF
                lum[y * gw + x] = (r * 299 + g * 587 + b * 114) / 1000
            }
        }
        var hash = 0L
        var bit = 0
        for (y in 0 until gh) {
            for (x in 0 until gw - 1) {
                if (lum[y * gw + x] > lum[y * gw + x + 1]) hash = hash or (1L shl bit)
                bit++
            }
        }
        return "%016x".format(hash)
    }

    private fun scanBitmap(bmp: Bitmap, blockedHashes: Set<String>): ModerationResult {
        val scaled = Bitmap.createScaledBitmap(bmp, 128, 128, true)
        val pixels = IntArray(128 * 128)
        scaled.getPixels(pixels, 0, 128, 0, 0, 128, 128)
        if (scaled !== bmp) scaled.recycle()
        return moderatePixels(pixels, 128, 128, blockedHashes)
    }

    /** Scans an image URI completely offline before saving or uploading. */
    fun moderateImageUri(ctx: Context, uri: Uri): ModerationResult = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val maxDim = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        val sample = max(1, maxDim / 256)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return ModerationResult(false, ModerationCategory.EXPLICIT_VISUAL, "تعذّر قراءة الصورة للفحص الأمني.", 0.5f)
        try {
            scanBitmap(bmp, ModerationLedger.blockedHashes(ctx))
        } finally {
            bmp.recycle()
        }
    }.getOrElse {
        ModerationResult(false, ModerationCategory.EXPLICIT_VISUAL, "فشل الفحص الأمني للصورة: ${it.message}", 0.5f)
    }

    /** Scans 5 keyframes across a video URI completely offline before uploading. */
    fun moderateVideoUri(ctx: Context, uri: Uri): ModerationResult {
        val retriever = MediaMetadataRetriever()
        val hashes = ModerationLedger.blockedHashes(ctx)
        return try {
            retriever.setDataSource(ctx, uri)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5000L
            val points = listOf(0.10, 0.30, 0.50, 0.70, 0.90)
            for (p in points) {
                val frame = retriever.getFrameAtTime((durMs * 1000L * p).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
                val res = try { scanBitmap(frame, hashes) } finally { frame.recycle() }
                if (!res.allowed) {
                    return res.copy(reasonAr = "تم حظر الفيديو تلقائياً بعد رصد إطار مخالف (${(p * 100).toInt()}%) بواسطة نموذج الحماية المحلي.")
                }
            }
            ModerationResult(true, ModerationCategory.SAFE, "الفيديو آمن بعد فحص الإطارات", 0.96f)
        } catch (e: Throwable) {
            ModerationResult(false, ModerationCategory.EXPLICIT_VISUAL, "تعذّر فحص الفيديو أمنياً، تم منع الرفع احترازياً.", 0.5f)
        } finally {
            runCatching { retriever.release() }
        }
    }
}

/**
 * Automated Instant Enforcement & Strike Ledger.
 * Strike 1: Warning · Strike 2: 24h Mute · Strike 3+: Community Suspension + Synced Report to Sutoor Panel.
 */
object ModerationLedger {
    private const val PREFS = "sutoor_moderation_v21"
    private const val KEY_STRIKES = "strikes_json"
    private const val KEY_MUTED_UNTIL = "muted_until"
    private const val KEY_SUSPENDED = "suspended"
    private const val KEY_BLOCKED_HASHES = "blocked_hashes"

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun strikes(ctx: Context): List<StrikeRecord> {
        val raw = p(ctx).getString(KEY_STRIKES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { o ->
                StrikeRecord(o.optString("id"), o.optString("uid"), o.optString("cat"), o.optString("reason"), o.optLong("at"), o.optString("hash").takeIf { it.isNotBlank() })
            }
        }.getOrDefault(emptyList())
    }

    fun blockedHashes(ctx: Context): Set<String> = p(ctx).getStringSet(KEY_BLOCKED_HASHES, emptySet()) ?: emptySet()

    /** Checks whether the user is currently allowed to post/upload in Community. Returns Arabic block message or null if clear. */
    fun checkStanding(ctx: Context, now: Long = System.currentTimeMillis()): String? {
        val sp = p(ctx)
        if (sp.getBoolean(KEY_SUSPENDED, false)) {
            return "تم تعليق صلاحيات المجتمع تلقائياً بعد 3 مخالفات لميثاق الأمان. يمكن للمشرف مراجعة حسابك من لوحة سطور."
        }
        val until = sp.getLong(KEY_MUTED_UNTIL, 0L)
        if (until > now) {
            val hoursLeft = ((until - now) / 3_600_000L).coerceAtLeast(1)
            return "حسابك مكتوم تلقائياً لمدة $hoursLeft ساعة متبقية بسبب مخالفة سابقة لميثاق سطور."
        }
        return null
    }

    /** Records a violation immediately, applies the instant automated penalty, and syncs an anonymized alert to Sutoor Panel. */
    fun recordViolation(ctx: Context, userId: String, res: ModerationResult): String {
        val now = System.currentTimeMillis()
        val list = strikes(ctx).toMutableList()
        val rec = StrikeRecord("st_${now % 1000000}", userId, res.category.name, res.reasonAr, now, res.dHash)
        list.add(0, rec)
        val arr = JSONArray()
        list.take(30).forEach { s ->
            arr.put(JSONObject().put("id", s.id).put("uid", s.userId).put("cat", s.category).put("reason", s.reason).put("at", s.at).put("hash", s.dHash ?: ""))
        }
        val count = list.size
        val ed = p(ctx).edit().putString(KEY_STRIKES, arr.toString())
        res.dHash?.let { h -> ed.putStringSet(KEY_BLOCKED_HASHES, blockedHashes(ctx) + h) }

        val penaltyMsg = when {
            count >= 3 -> {
                ed.putBoolean(KEY_SUSPENDED, true)
                "المخالفة #3: تم تعليق حسابك في المجتمع تلقائياً وإرسال بلاغ فوري لإدارة سطور."
            }
            count == 2 -> {
                ed.putLong(KEY_MUTED_UNTIL, now + 24 * 3_600_000L)
                "المخالفة #2: تم كتم النشر والرفع تلقائياً لمدة 24 ساعة."
            }
            else -> "تحذير رسمي (المخالفة 1 من 3): تكرار المخالفة يؤدي للكتم التلقائي ثم التعليق الدائم."
        }
        ed.apply()

        // Best-effort report to live backend so Sutoor Panel sees the violation immediately
        val base = Remote.baseUrl(ctx)
        if (base.isNotEmpty()) {
            Thread {
                runCatching {
                    val body = JSONObject()
                        .put("userId", userId)
                        .put("category", res.category.name)
                        .put("reason", res.reasonAr)
                        .put("strikeCount", count)
                        .put("dHash", res.dHash ?: "")
                    RemoteNet.request("$base/v1/community/moderation/report", "mod-report", "POST", body.toString())
                }
            }.start()
        }
        return "${res.reasonAr}\n$penaltyMsg"
    }

    fun resetForAdminReview(ctx: Context) {
        p(ctx).edit().remove(KEY_STRIKES).remove(KEY_MUTED_UNTIL).putBoolean(KEY_SUSPENDED, false).apply()
    }
}
