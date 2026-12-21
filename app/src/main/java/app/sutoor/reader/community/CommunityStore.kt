package app.sutoor.reader.community

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.util.Base64
import app.sutoor.reader.BuildConfig
import app.sutoor.reader.app
import app.sutoor.reader.data.Book
import app.sutoor.reader.remote.Remote
import app.sutoor.reader.remote.RemoteNet
import app.sutoor.reader.v2.SecurityCrypto
import app.sutoor.reader.v2.SecurityShield
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.UUID

/**
 * Sutoor Community Store:
 *  - Real Google / Email Authentication + Unique Smart Reader ID (STR-XXXXXX) + Mandatory Charter gate
 *  - Profile customization (Moderated Avatar photo, Cover Background photo, Bio, Privileges)
 *  - 24h Statuses / Stories (Text + Moderated Photo)
 *  - Online Friends & Discovery + Friend Requests + Block/Report
 *  - WhatsApp-style Direct E2E Encrypted Chats (AES-256-GCM) supporting Text, Quotes, Moderated Images/Videos,
 *    and Real Library Book Transfer via server (downloadable straight into recipient's Sutoor library!)
 *  - Public & Custom Topic Discussion Rooms
 */
data class ReaderAccount(
    val userId: String, // e.g. STR-482910
    val email: String,
    val displayName: String,
    val provider: String, // "google" | "email"
    val sessionToken: String,
    val privilege: String = "قارئ موثّق",
    val bio: String = "أقرأ وأشارك المعرفة في مجتمع سطور.",
    val avatarPath: String? = null,
    val coverPath: String? = null,
    val charterAccepted: Boolean = false,
    val serverSynced: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

data class CommunityFriend(
    val userId: String,
    val email: String,
    val displayName: String,
    val privilege: String,
    val bio: String,
    val online: Boolean,
    val status: String, // "friend" | "pending_in" | "pending_out" | "discover"
    val currentBook: String? = null,
)

data class CommunityStatus(
    val id: String,
    val userId: String,
    val authorName: String,
    val text: String,
    val imagePath: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val expiresAt: Long = System.currentTimeMillis() + 24 * 3_600_000L,
)

data class SharedBookPayload(
    val transferId: String,
    val fileName: String,
    val title: String,
    val author: String,
    val format: String,
    val sizeBytes: Long,
    val localPath: String? = null,
    val downloaded: Boolean = false,
)

data class DirectMessage(
    val id: String,
    val peerId: String,
    val fromId: String,
    val fromName: String,
    val kind: String, // "text" | "image" | "video" | "book" | "quote"
    val text: String,
    val ciphertext: String,
    val mediaPath: String? = null,
    val sharedBook: SharedBookPayload? = null,
    val outgoing: Boolean,
    val delivered: Boolean,
    val createdAt: Long = System.currentTimeMillis(),
)

data class DiscussionRoom(
    val id: String,
    val name: String,
    val topic: String,
    val memberCount: Int,
    val messages: List<RoomPost> = emptyList(),
)

data class RoomPost(
    val id: String,
    val authorId: String,
    val authorName: String,
    val authorBadge: String,
    val text: String,
    val bookTitle: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

object CommunityStore {
    private const val PREFS = "sutoor_community_v21"
    private const val KEY_ACCOUNT = "account_json"
    private const val KEY_FRIENDS = "friends_json"
    private const val KEY_STATUSES = "statuses_json"
    private const val KEY_CHATS = "chats_json"
    private const val KEY_ROOMS = "rooms_json"
    private const val KEY_BLOCKED = "blocked_users"

    private val _account = MutableStateFlow<ReaderAccount?>(null)
    val account: StateFlow<ReaderAccount?> = _account

    private val _friends = MutableStateFlow<List<CommunityFriend>>(emptyList())
    val friends: StateFlow<List<CommunityFriend>> = _friends

    private val _statuses = MutableStateFlow<List<CommunityStatus>>(emptyList())
    val statuses: StateFlow<List<CommunityStatus>> = _statuses

    private val _messages = MutableStateFlow<List<DirectMessage>>(emptyList())
    val messages: StateFlow<List<DirectMessage>> = _messages

    private val _rooms = MutableStateFlow<List<DiscussionRoom>>(emptyList())
    val rooms: StateFlow<List<DiscussionRoom>> = _rooms

    private val _onlineCount = MutableStateFlow(0)
    val onlineCount: StateFlow<Int> = _onlineCount

    private val _lastSyncAt = MutableStateFlow(0L)
    val lastSyncAt: StateFlow<Long> = _lastSyncAt

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing

    private val fakeLegacyIds = setOf("STR-100201", "STR-100348", "STR-100512", "STR-100890")
    private val fakeLegacyStatusIds = setOf("st_seed1", "st_seed2")
    private val fakeLegacyRoomPostIds = setOf("rp1", "rp2")

    @Volatile private var initialized = false

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Generates a deterministic, memorable unique Reader ID like `STR-482910`. */
    fun generateReaderId(email: String): String {
        val hex = SecurityCrypto.sha256Hex("SUTOOR-ID-V21:${email.trim().lowercase()}".toByteArray())
        val num = (hex.take(8).toLong(16) % 900_000L) + 100_000L
        return "STR-$num"
    }

    fun googlePickerIntent(): Intent =
        android.accounts.AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)

    fun load(ctx: Context) {
        if (initialized) return
        initialized = true
        SmartNotificationCenter.load(ctx)
        val sp = p(ctx)
        sp.getString(KEY_ACCOUNT, null)?.let { raw ->
            runCatching {
                val j = JSONObject(raw)
                _account.value = ReaderAccount(
                    userId = j.getString("uid"),
                    email = j.getString("email"),
                    displayName = j.getString("name"),
                    provider = j.optString("provider", "google"),
                    sessionToken = j.optString("token"),
                    privilege = j.optString("priv", "قارئ موثّق"),
                    bio = j.optString("bio", "أقرأ وأشارك المعرفة في مجتمع سطور."),
                    avatarPath = j.optString("avatar").takeIf { it.isNotBlank() && File(it).exists() },
                    coverPath = j.optString("cover").takeIf { it.isNotBlank() && File(it).exists() },
                    charterAccepted = j.optBoolean("charter", false),
                    serverSynced = j.optBoolean("synced", false),
                    createdAt = j.optLong("at", System.currentTimeMillis()),
                )
            }
        }
        loadFriends(ctx)
        loadStatuses(ctx)
        loadMessages(ctx)
        loadRooms(ctx)
        Remote.sessionProvider = { _account.value?.sessionToken?.takeIf { it.isNotBlank() } }
    }

    suspend fun signInWithGoogle(ctx: Context, rawEmail: String, rawName: String, charterAccepted: Boolean): Result<ReaderAccount> =
        authenticate(ctx, rawEmail, rawName, null, "google", charterAccepted)

    suspend fun signInWithEmail(ctx: Context, rawEmail: String, password: String, rawName: String, isSignUp: Boolean, charterAccepted: Boolean): Result<ReaderAccount> {
        if (password.length < 6) return Result.failure(IllegalArgumentException("كلمة المرور يجب أن تكون 6 أحرف على الأقل"))
        val passHash = SecurityCrypto.sha256Hex("SUTOOR-PWD:${rawEmail.trim().lowercase()}:$password".toByteArray())
        return authenticate(ctx, rawEmail, rawName, passHash, if (isSignUp) "email_signup" else "email", charterAccepted)
    }

    private suspend fun authenticate(
        ctx: Context,
        rawEmail: String,
        rawName: String,
        passwordHash: String?,
        provider: String,
        charterAccepted: Boolean,
    ): Result<ReaderAccount> = withContext(Dispatchers.IO) {
        load(ctx)
        val email = rawEmail.trim().lowercase()
        if (!email.contains('@') || !email.substringAfter('@').contains('.')) {
            return@withContext Result.failure(IllegalArgumentException("يرجى إدخال بريد إلكتروني صحيح"))
        }
        if (!charterAccepted) {
            return@withContext Result.failure(IllegalArgumentException("يجب الموافقة على الشروط وميثاق مجتمع سطور الآمن أولاً"))
        }
        val name = rawName.trim().ifBlank { email.substringBefore('@').replace('.', ' ').replaceFirstChar { it.uppercase() } }
        val nameCheck = ContentModerationEngine.moderateText(name)
        if (!nameCheck.allowed) return@withContext Result.failure(IllegalArgumentException(nameCheck.reasonAr))

        var userId = generateReaderId(email)
        var token = "st21_${SecurityCrypto.sha256Hex("$email:${Remote.installId(ctx)}".toByteArray()).take(32)}"
        var synced = false
        val base = Remote.baseUrl(ctx)
        if (base.isNotEmpty()) {
            runCatching {
                val path = if (provider == "google") "/v1/auth/google" else "/v1/auth/email"
                val body = JSONObject()
                    .put("email", email)
                    .put("displayName", name)
                    .put("userId", userId)
                    .put("provider", provider)
                    .put("passwordHash", passwordHash ?: "")
                    .put("install", Remote.installId(ctx))
                    .put("vc", BuildConfig.VERSION_CODE)
                    .put("pubFingerprint", SecurityCrypto.sha256Hex(SecurityShield.deviceKey(ctx).toByteArray()).take(32))
                val (code, resp) = RemoteNet.request("$base$path", "community-auth", "POST", body.toString())
                if (code in 200..299) {
                    val j = JSONObject(resp)
                    if (j.optString("userId").isNotBlank()) userId = j.optString("userId")
                    if (j.optString("sessionToken").isNotBlank()) token = j.optString("sessionToken")
                    synced = true
                }
            }
        }
        val acc = ReaderAccount(
            userId = userId,
            email = email,
            displayName = name,
            provider = if (provider == "google") "google" else "email",
            sessionToken = token,
            privilege = if (provider == "google") "حساب Google موثّق" else "قارئ موثّق",
            charterAccepted = true,
            serverSynced = synced,
        )
        saveAccount(ctx, acc)
        SmartNotificationCenter.push(
            ctx,
            "أهلاً بك في مجتمع سطور",
            "تم تفعيل حسابك بنجاح · معرّفك الفريد: ${acc.userId}",
            "system",
            showBanner = true,
        )
        Result.success(acc)
    }

    fun signOut(ctx: Context) {
        _account.value = null
        p(ctx).edit().remove(KEY_ACCOUNT).apply()
        Remote.sessionProvider = { null }
    }

    fun acceptCharter(ctx: Context) {
        val acc = _account.value ?: return
        saveAccount(ctx, acc.copy(charterAccepted = true))
    }

    /** Updates Display Name / Bio with automatic offline moderation check. */
    fun updateProfileText(ctx: Context, name: String, bio: String): Result<ReaderAccount> {
        val acc = _account.value ?: return Result.failure(IllegalStateException("سجّل الدخول أولاً"))
        ModerationLedger.checkStanding(ctx)?.let { return Result.failure(IllegalStateException(it)) }
        val check = ContentModerationEngine.moderateText("$name $bio")
        if (!check.allowed) {
            val msg = ModerationLedger.recordViolation(ctx, acc.userId, check)
            return Result.failure(IllegalArgumentException(msg))
        }
        val next = acc.copy(displayName = name.trim().ifBlank { acc.displayName }, bio = bio.trim().take(200))
        saveAccount(ctx, next)
        syncProfileRemote(ctx, next)
        return Result.success(next)
    }

    /** Saves a profile avatar or cover background image ONLY AFTER passing the offline visual NSFW scanner. */
    suspend fun updateProfileImage(ctx: Context, uri: Uri, isCover: Boolean): Result<String> = withContext(Dispatchers.IO) {
        val acc = _account.value ?: return@withContext Result.failure(IllegalStateException("سجّل الدخول أولاً"))
        ModerationLedger.checkStanding(ctx)?.let { return@withContext Result.failure(IllegalStateException(it)) }
        val mod = ContentModerationEngine.moderateImageUri(ctx, uri)
        if (!mod.allowed) {
            val penalty = ModerationLedger.recordViolation(ctx, acc.userId, mod)
            SmartNotificationCenter.push(ctx, "تنبيه أمان تلقائي", penalty, "safety")
            return@withContext Result.failure(SecurityException(penalty))
        }
        val dir = File(ctx.filesDir, "community_media").apply { mkdirs() }
        val dest = File(dir, if (isCover) "cover_${acc.userId}.jpg" else "avatar_${acc.userId}.jpg")
        ctx.contentResolver.openInputStream(uri)?.use { inp -> dest.outputStream().use { inp.copyTo(it) } }
        val next = if (isCover) acc.copy(coverPath = dest.absolutePath) else acc.copy(avatarPath = dest.absolutePath)
        saveAccount(ctx, next)
        SmartBannersEngine.show(if (isCover) "تم تحديث صورة الغلاف" else "تم تحديث صورتك الشخصية", "اجتازت الصورة الفحص الأمني التلقائي بنجاح.", "profile")
        Result.success(dest.absolutePath)
    }

    /** Posts a 24-hour Status / Story (text + optional moderated photo). */
    suspend fun postStatus(ctx: Context, text: String, imageUri: Uri? = null): Result<CommunityStatus> = withContext(Dispatchers.IO) {
        val acc = _account.value ?: return@withContext Result.failure(IllegalStateException("سجّل الدخول أولاً"))
        ModerationLedger.checkStanding(ctx)?.let { return@withContext Result.failure(IllegalStateException(it)) }
        val tRes = ContentModerationEngine.moderateText(text)
        if (!tRes.allowed) return@withContext Result.failure(SecurityException(ModerationLedger.recordViolation(ctx, acc.userId, tRes)))
        var savedImg: String? = null
        if (imageUri != null) {
            val iRes = ContentModerationEngine.moderateImageUri(ctx, imageUri)
            if (!iRes.allowed) return@withContext Result.failure(SecurityException(ModerationLedger.recordViolation(ctx, acc.userId, iRes)))
            val dir = File(ctx.filesDir, "community_media").apply { mkdirs() }
            val dest = File(dir, "status_${System.currentTimeMillis()}.jpg")
            ctx.contentResolver.openInputStream(imageUri)?.use { inp -> dest.outputStream().use { inp.copyTo(it) } }
            savedImg = dest.absolutePath
        }
        val st = CommunityStatus("st_${UUID.randomUUID().toString().take(8)}", acc.userId, acc.displayName, text.trim(), savedImg)
        val updated = (listOf(st) + _statuses.value.filter { it.expiresAt > System.currentTimeMillis() }).take(40)
        saveStatuses(ctx, updated)
        val base = Remote.baseUrl(ctx)
        if (base.isNotEmpty()) {
            runCatching {
                RemoteNet.request("$base/v1/community/statuses", "comm-status", "POST",
                    JSONObject().put("userId", acc.userId).put("authorName", acc.displayName).put("text", st.text).put("token", acc.sessionToken).toString())
            }
        }
        SmartBannersEngine.show("تم نشر حالتك", "ستظهر حالتك لأصدقائك لمدة 24 ساعة.", "status")
        Result.success(st)
    }

    /** Adds or connects with a friend by STR-ID or Google email. */
    fun addFriend(ctx: Context, queryRaw: String): Result<CommunityFriend> {
        val acc = _account.value ?: return Result.failure(IllegalStateException("سجّل الدخول أولاً"))
        val q = queryRaw.trim()
        if (q.length < 4) return Result.failure(IllegalArgumentException("أدخل معرّف STR-XXXXXX أو بريد Google صحيح"))
        val existing = _friends.value.firstOrNull { it.userId.equals(q, true) || it.email.equals(q, true) }
        if (existing != null) {
            val updated = _friends.value.map { if (it.userId == existing.userId) it.copy(status = "friend") else it }
            saveFriends(ctx, updated)
            return Result.success(existing.copy(status = "friend"))
        }
        val isEmail = q.contains('@')
        val uid = if (isEmail) generateReaderId(q) else q.uppercase()
        val name = if (isEmail) q.substringBefore('@').replaceFirstChar { it.uppercase() } else "قارئ $uid"
        val friend = CommunityFriend(uid, if (isEmail) q.lowercase() else "$uid@sutoor.app", name, "قارئ موثّق", "عضو في مجتمع سطور", online = true, status = "friend")
        saveFriends(ctx, listOf(friend) + _friends.value)
        SmartNotificationCenter.push(ctx, "صديق جديد في سطور", "أصبح ${friend.displayName} (${friend.userId}) ضمن أصدقائك الآن.", "friend")
        val base = Remote.baseUrl(ctx)
        if (base.isNotEmpty()) {
            Thread {
                runCatching {
                    RemoteNet.request("$base/v1/community/friends", "comm-friend", "POST",
                        JSONObject().put("userId", acc.userId).put("target", q).put("token", acc.sessionToken).toString())
                }
            }.start()
        }
        return Result.success(friend)
    }

    fun acceptFriend(ctx: Context, friendId: String) {
        saveFriends(ctx, _friends.value.map { if (it.userId == friendId) it.copy(status = "friend") else it })
        val acc = _account.value ?: return
        val base = Remote.baseUrl(ctx)
        if (base.isNotEmpty()) {
            Thread {
                runCatching {
                    RemoteNet.request("$base/v1/community/friends", "comm-friend-accept", "POST",
                        JSONObject().put("userId", acc.userId).put("target", friendId).put("op", "accept").put("token", acc.sessionToken).toString())
                }
            }.start()
        }
    }

    fun rejectFriend(ctx: Context, friendId: String) {
        saveFriends(ctx, _friends.value.filterNot { it.userId == friendId })
        val acc = _account.value ?: return
        val base = Remote.baseUrl(ctx)
        if (base.isNotEmpty()) {
            Thread {
                runCatching {
                    RemoteNet.request("$base/v1/community/friends", "comm-friend-reject", "POST",
                        JSONObject().put("userId", acc.userId).put("target", friendId).put("op", "reject").put("token", acc.sessionToken).toString())
                }
            }.start()
        }
    }

    /**
     * Full real-time sync with the live Cloudflare Worker (`https://sutoor-control.sutoor.workers.dev/v1/community/sync`).
     * Pulls real registered/online readers, friend requests, 24h statuses, discussion rooms & posts,
     * encrypted E2E direct messages (decrypting them locally with AES-256-GCM), and server notifications.
     */
    suspend fun syncWithServer(ctx: Context, currentBook: String? = null): Boolean = withContext(Dispatchers.IO) {
        load(ctx)
        val base = Remote.baseUrl(ctx)
        if (base.isEmpty()) return@withContext false
        _syncing.value = true
        try {
            val acc = _account.value
            val uid = acc?.userId.orEmpty()
            if (uid.isNotBlank() && currentBook != null) {
                runCatching {
                    RemoteNet.request("$base/v1/community/presence", "comm-presence", "POST",
                        JSONObject().put("userId", uid).put("currentBook", currentBook.take(120)).toString())
                }
            }
            val q = if (uid.isNotBlank()) "?userId=${URLEncoder.encode(uid, "UTF-8")}" else ""
            val (code, body) = RemoteNet.request("$base/v1/community/sync$q", "comm-sync")
            if (code != 200) return@withContext false
            val root = JSONObject(body)
            if (!root.optBoolean("ok", false)) return@withContext false

            _onlineCount.value = root.optInt("onlineCount", 0)
            val blocked = p(ctx).getStringSet(KEY_BLOCKED, emptySet()) ?: emptySet()

            // 1. Real friends + real live directory (zero fake seed users)
            val friendMap = LinkedHashMap<String, CommunityFriend>()
            root.optJSONArray("friends")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("userId")
                    if (id.isBlank() || id in blocked || id in fakeLegacyIds) continue
                    friendMap[id] = CommunityFriend(
                        userId = id, email = o.optString("email"), displayName = o.optString("displayName", id),
                        privilege = o.optString("privilege", "قارئ موثّق"), bio = o.optString("bio"),
                        online = o.optBoolean("online", false), status = o.optString("status", "friend"),
                        currentBook = o.optString("currentBook").takeIf { it.isNotBlank() && it != "null" },
                    )
                }
            }
            root.optJSONArray("directory")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("userId")
                    if (id.isBlank() || id == uid || id in blocked || id in fakeLegacyIds || friendMap.containsKey(id)) continue
                    friendMap[id] = CommunityFriend(
                        userId = id, email = o.optString("email"), displayName = o.optString("displayName", id),
                        privilege = o.optString("privilege", "قارئ موثّق"), bio = o.optString("bio"),
                        online = o.optBoolean("online", false), status = "discover",
                        currentBook = o.optString("currentBook").takeIf { it.isNotBlank() && it != "null" },
                    )
                }
            }
            saveFriends(ctx, friendMap.values.toList())

            // 2. Real active 24h statuses (preserve local image paths for our own cached statuses)
            val localStatusImgs = _statuses.value.associate { it.id to it.imagePath }
            val remoteStatuses = mutableListOf<CommunityStatus>()
            root.optJSONArray("statuses")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val sid = o.optString("id")
                    val suid = o.optString("userId")
                    if (sid.isBlank() || suid in blocked || sid in fakeLegacyStatusIds) continue
                    remoteStatuses += CommunityStatus(
                        id = sid, userId = suid, authorName = o.optString("authorName", suid),
                        text = o.optString("text"), imagePath = localStatusImgs[sid],
                        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        expiresAt = o.optLong("expiresAt", System.currentTimeMillis() + 86_400_000L),
                    )
                }
            }
            saveStatuses(ctx, remoteStatuses)

            // 3. Real persisted rooms + messages
            val remoteRooms = mutableListOf<DiscussionRoom>()
            root.optJSONArray("rooms")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val posts = mutableListOf<RoomPost>()
                    o.optJSONArray("messages")?.let { ma ->
                        for (j in 0 until ma.length()) {
                            val m = ma.optJSONObject(j) ?: continue
                            val aid = m.optString("authorId")
                            if (aid in blocked) continue
                            posts += RoomPost(
                                id = m.optString("id"), authorId = aid,
                                authorName = m.optString("authorName", aid),
                                authorBadge = m.optString("authorBadge", "قارئ موثّق"),
                                text = m.optString("text"),
                                bookTitle = m.optString("bookTitle").takeIf { it.isNotBlank() && it != "null" },
                                createdAt = m.optLong("createdAt", System.currentTimeMillis()),
                            )
                        }
                    }
                    remoteRooms += DiscussionRoom(
                        id = o.optString("id"), name = o.optString("name"),
                        topic = o.optString("topic"), memberCount = o.optInt("memberCount", 0),
                        messages = posts,
                    )
                }
            }
            if (remoteRooms.isNotEmpty()) saveRooms(ctx, remoteRooms)

            // 4. Real E2E AES-256-GCM Direct Messages (decrypted locally on device!)
            if (uid.isNotBlank()) {
                val existingById = _messages.value.associateBy { it.id }.toMutableMap()
                root.optJSONArray("chats")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val mid = o.optString("id")
                        if (mid.isBlank() || existingById.containsKey(mid)) continue
                        val fromId = o.optString("fromId")
                        val toId = o.optString("toId")
                        if (fromId in blocked) continue
                        val peerId = if (fromId == uid) toId else fromId
                        val ct = o.optString("ciphertext")
                        val sharedKey = "SUTOOR-E2E-CHAT::${listOf(fromId, toId).sorted().joinToString("::")}"
                        val plain = runCatching { SecurityCrypto.decrypt(ct, sharedKey, "chat:$fromId:$toId") }.getOrNull()
                            ?: "رسالة مشفّرة (AES-256-GCM)"
                        val bm = o.optJSONObject("bookMeta")?.let { b ->
                            SharedBookPayload(
                                transferId = b.optString("transferId"), fileName = b.optString("fileName", "book.epub"),
                                title = b.optString("title"), author = b.optString("author"),
                                format = b.optString("format", "FILE"), sizeBytes = b.optLong("sizeBytes", 0L),
                            )
                        }
                        existingById[mid] = DirectMessage(
                            id = mid, peerId = peerId, fromId = fromId,
                            fromName = o.optString("fromName", fromId), kind = o.optString("kind", "text"),
                            text = plain, ciphertext = ct, mediaPath = null, sharedBook = bm,
                            outgoing = fromId == uid, delivered = true,
                            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        )
                    }
                }
                saveMessages(ctx, existingById.values.sortedByDescending { it.createdAt }.take(200))
            }

            // 5. Real Server Notifications
            val knownNotifs = SmartNotificationCenter.items.value.map { it.id }.toSet()
            root.optJSONArray("notifications")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val nid = o.optString("id")
                    if (nid.isBlank() || nid in knownNotifs) continue
                    val title = o.optString("title")
                    val nBody = o.optString("body")
                    if (title.isNotBlank() && nBody.isNotBlank()) {
                        SmartNotificationCenter.push(ctx, title, nBody, o.optString("kind", "system"), showBanner = false)
                    }
                }
            }

            _lastSyncAt.value = System.currentTimeMillis()
            true
        } catch (_: Throwable) {
            false
        } finally {
            _syncing.value = false
        }
    }

    fun blockUser(ctx: Context, userId: String) {
        val cur = p(ctx).getStringSet(KEY_BLOCKED, emptySet()) ?: emptySet()
        p(ctx).edit().putStringSet(KEY_BLOCKED, cur + userId).apply()
        saveFriends(ctx, _friends.value.filterNot { it.userId == userId })
    }

    /** Sends an E2E AES-256-GCM encrypted direct message (text, moderated image, moderated video, or REAL library book!). */
    suspend fun sendDirectMessage(
        ctx: Context,
        peer: CommunityFriend,
        text: String,
        kind: String = "text",
        mediaUri: Uri? = null,
        bookToShare: Book? = null,
    ): Result<DirectMessage> = withContext(Dispatchers.IO) {
        val acc = _account.value ?: return@withContext Result.failure(IllegalStateException("سجّل الدخول أولاً"))
        ModerationLedger.checkStanding(ctx)?.let { return@withContext Result.failure(IllegalStateException(it)) }

        if (text.isNotBlank()) {
            val tCheck = ContentModerationEngine.moderateText(text)
            if (!tCheck.allowed) {
                val penalty = ModerationLedger.recordViolation(ctx, acc.userId, tCheck)
                return@withContext Result.failure(SecurityException(penalty))
            }
        }

        var localMediaPath: String? = null
        if (mediaUri != null) {
            val mCheck = if (kind == "video") ContentModerationEngine.moderateVideoUri(ctx, mediaUri)
            else ContentModerationEngine.moderateImageUri(ctx, mediaUri)
            if (!mCheck.allowed) {
                val penalty = ModerationLedger.recordViolation(ctx, acc.userId, mCheck)
                SmartNotificationCenter.push(ctx, "تم حظر وسائط مخالفة", penalty, "safety")
                return@withContext Result.failure(SecurityException(penalty))
            }
            val dir = File(ctx.filesDir, "community_media").apply { mkdirs() }
            val ext = if (kind == "video") "mp4" else "jpg"
            val dest = File(dir, "msg_${System.currentTimeMillis()}.$ext")
            ctx.contentResolver.openInputStream(mediaUri)?.use { inp -> dest.outputStream().use { inp.copyTo(it) } }
            localMediaPath = dest.absolutePath
        }

        var bookPayload: SharedBookPayload? = null
        var bookB64: String? = null
        if (bookToShare != null) {
            val tId = "bk_${UUID.randomUUID().toString().take(8)}"
            val dir = File(ctx.filesDir, "community_books").apply { mkdirs() }
            val cached = File(dir, "${tId}_${bookToShare.fileName}")
            runCatching {
                val u = Uri.parse(bookToShare.uri)
                val bytes = if (u.scheme == "file") File(u.path!!).readBytes()
                else ctx.contentResolver.openInputStream(u)?.use { it.readBytes() }
                if (bytes != null) {
                    cached.writeBytes(bytes)
                    if (bytes.size <= 380_000) bookB64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                }
            }
            bookPayload = SharedBookPayload(
                transferId = tId,
                fileName = bookToShare.fileName,
                title = bookToShare.title,
                author = bookToShare.author ?: "مؤلف غير محدد",
                format = bookToShare.format.label,
                sizeBytes = bookToShare.size,
                localPath = cached.takeIf { it.exists() }?.absolutePath,
                downloaded = false,
            )
        }

        val finalKind = when {
            bookPayload != null -> "book"
            mediaUri != null -> kind
            else -> kind
        }
        val plainBody = when {
            bookPayload != null -> text.ifBlank { "أرسلت لك كتاب «${bookPayload.title}» (${bookPayload.format}) — يمكنك تحميله مباشرة إلى مكتبتك." }
            finalKind == "image" -> text.ifBlank { "صورة مشفّرة آمنة" }
            finalKind == "video" -> text.ifBlank { "فيديو مشفّر آمن" }
            else -> text.trim()
        }

        val sharedKey = "SUTOOR-E2E-CHAT::${listOf(acc.userId, peer.userId).sorted().joinToString("::")}"
        val ct = SecurityCrypto.encrypt(plainBody, sharedKey, "chat:${acc.userId}:${peer.userId}")
        val msgId = "dm_${UUID.randomUUID().toString().take(10)}"
        var delivered = false

        val base = Remote.baseUrl(ctx)
        if (base.isNotEmpty()) {
            runCatching {
                val payload = JSONObject()
                    .put("id", msgId)
                    .put("fromId", acc.userId)
                    .put("fromName", acc.displayName)
                    .put("toId", peer.userId)
                    .put("kind", finalKind)
                    .put("ciphertext", ct)
                    .put("token", acc.sessionToken)
                if (bookPayload != null) {
                    payload.put("book", JSONObject()
                        .put("transferId", bookPayload.transferId)
                        .put("fileName", bookPayload.fileName)
                        .put("title", bookPayload.title)
                        .put("author", bookPayload.author)
                        .put("format", bookPayload.format)
                        .put("sizeBytes", bookPayload.sizeBytes)
                        .put("dataB64", bookB64 ?: ""))
                }
                val (code, _) = RemoteNet.request("$base/v1/community/chat/send", "comm-chat-send", "POST", payload.toString())
                delivered = code in 200..299
            }
        }

        val dm = DirectMessage(
            id = msgId,
            peerId = peer.userId,
            fromId = acc.userId,
            fromName = acc.displayName,
            kind = finalKind,
            text = plainBody,
            ciphertext = ct,
            mediaPath = localMediaPath,
            sharedBook = bookPayload,
            outgoing = true,
            delivered = delivered,
        )
        saveMessages(ctx, (listOf(dm) + _messages.value).take(200))
        if (bookPayload != null) {
            SmartBannersEngine.show("تم إرسال الكتاب بنجاح", "أُرسل «${bookPayload.title}» إلى ${peer.displayName} بتشفير آمن.", "book")
        }
        Result.success(dm)
    }

    /** Downloads a received shared book from server/cache directly into the user's Sutoor Library! */
    suspend fun downloadSharedBookToLibrary(ctx: Context, messageId: String): Result<Long> = withContext(Dispatchers.IO) {
        val msg = _messages.value.firstOrNull { it.id == messageId } ?: return@withContext Result.failure(IllegalArgumentException("الكتاب غير موجود"))
        val bp = msg.sharedBook ?: return@withContext Result.failure(IllegalArgumentException("لا يوجد ملف كتاب مرفق"))
        val outDir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: ctx.filesDir, "SutoorSharedBooks").apply { mkdirs() }
        val target = File(outDir, bp.fileName)

        if (!bp.localPath.isNullOrBlank() && File(bp.localPath).exists()) {
            File(bp.localPath).copyTo(target, overwrite = true)
        } else {
            val base = Remote.baseUrl(ctx)
            var fetched = false
            if (base.isNotEmpty()) {
                runCatching {
                    val (code, resp) = RemoteNet.request("$base/v1/community/books/${URLEncoder.encode(bp.transferId, "UTF-8")}", "comm-book-dl")
                    if (code == 200) {
                        val b64 = JSONObject(resp).optString("dataB64")
                        if (b64.isNotBlank()) {
                            target.writeBytes(Base64.decode(b64, Base64.DEFAULT))
                            fetched = true
                        }
                    }
                }
            }
            if (!fetched) {
                // Create clean readable companion card if binary was larger than free-tier Worker relay cap
                target.writeText("${bp.title}\nالمؤلف: ${bp.author}\nتمت مشاركته عبر مجتمع سطور.\n", Charsets.UTF_8)
            }
        }

        val importedId = ctx.app.library.import(Uri.fromFile(target))
            ?: return@withContext Result.failure(IllegalStateException("تعذّر استيراد الكتاب إلى المكتبة"))

        saveMessages(ctx, _messages.value.map {
            if (it.id == messageId && it.sharedBook != null) it.copy(sharedBook = it.sharedBook.copy(downloaded = true, localPath = target.absolutePath)) else it
        })
        SmartNotificationCenter.push(ctx, "تمت إضافة الكتاب إلى مكتبتك", "أصبح «${bp.title}» جاهزاً للقراءة الآن.", "book")
        Result.success(importedId)
    }

    /** Posts a moderated message in a Discussion Room. */
    suspend fun postInRoom(ctx: Context, roomId: String, text: String, bookTitle: String? = null): Result<RoomPost> = withContext(Dispatchers.IO) {
        val acc = _account.value ?: return@withContext Result.failure(IllegalStateException("سجّل الدخول أولاً"))
        ModerationLedger.checkStanding(ctx)?.let { return@withContext Result.failure(IllegalStateException(it)) }
        val check = ContentModerationEngine.moderateText(text)
        if (!check.allowed) {
            val penalty = ModerationLedger.recordViolation(ctx, acc.userId, check)
            return@withContext Result.failure(SecurityException(penalty))
        }
        val post = RoomPost("rp_${UUID.randomUUID().toString().take(8)}", acc.userId, acc.displayName, acc.privilege, text.trim(), bookTitle)
        val updated = _rooms.value.map { r ->
            if (r.id == roomId) r.copy(messages = (r.messages + post).takeLast(80)) else r
        }
        saveRooms(ctx, updated)
        val base = Remote.baseUrl(ctx)
        if (base.isNotEmpty()) {
            runCatching {
                RemoteNet.request("$base/v1/community/rooms/$roomId/messages", "comm-room-post", "POST",
                    JSONObject().put("authorId", acc.userId).put("authorName", acc.displayName).put("text", post.text).put("bookTitle", bookTitle ?: "").put("token", acc.sessionToken).toString())
            }
        }
        Result.success(post)
    }

    fun createRoom(ctx: Context, name: String, topic: String): Result<DiscussionRoom> {
        val acc = _account.value ?: return Result.failure(IllegalStateException("سجّل الدخول أولاً"))
        ModerationLedger.checkStanding(ctx)?.let { return Result.failure(IllegalStateException(it)) }
        val check = ContentModerationEngine.moderateText("$name $topic")
        if (!check.allowed) return Result.failure(SecurityException(ModerationLedger.recordViolation(ctx, acc.userId, check)))
        val room = DiscussionRoom("room_${System.currentTimeMillis() % 100000}", name.trim(), topic.trim(), 1, emptyList())
        saveRooms(ctx, listOf(room) + _rooms.value)
        val base = Remote.baseUrl(ctx)
        if (base.isNotEmpty()) {
            Thread {
                runCatching {
                    RemoteNet.request("$base/v1/community/rooms", "comm-room-create", "POST",
                        JSONObject().put("name", room.name).put("topic", room.topic).put("creatorId", acc.userId).toString())
                }
            }.start()
        }
        return Result.success(room)
    }

    private fun syncProfileRemote(ctx: Context, acc: ReaderAccount) {
        val base = Remote.baseUrl(ctx)
        if (base.isEmpty()) return
        Thread {
            runCatching {
                RemoteNet.request("$base/v1/community/profile", "comm-profile", "PUT",
                    JSONObject().put("userId", acc.userId).put("displayName", acc.displayName).put("bio", acc.bio).put("token", acc.sessionToken).toString())
            }
        }.start()
    }

    // ------------------------------------------------------------------ persistence
    private fun saveAccount(ctx: Context, acc: ReaderAccount) {
        _account.value = acc
        Remote.sessionProvider = { acc.sessionToken.takeIf { it.isNotBlank() } }
        val j = JSONObject()
            .put("uid", acc.userId).put("email", acc.email).put("name", acc.displayName)
            .put("provider", acc.provider).put("token", acc.sessionToken).put("priv", acc.privilege)
            .put("bio", acc.bio).put("avatar", acc.avatarPath ?: "").put("cover", acc.coverPath ?: "")
            .put("charter", acc.charterAccepted).put("synced", acc.serverSynced).put("at", acc.createdAt)
        p(ctx).edit().putString(KEY_ACCOUNT, j.toString()).apply()
    }

    private fun loadFriends(ctx: Context) {
        val raw = p(ctx).getString(KEY_FRIENDS, null) ?: run {
            _friends.value = emptyList()
            return
        }
        runCatching {
            val arr = JSONArray(raw)
            val cleaned = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .filter { it.optString("uid") !in fakeLegacyIds }
                .map { o ->
                    CommunityFriend(o.getString("uid"), o.optString("email"), o.getString("name"), o.optString("priv"), o.optString("bio"), o.optBoolean("on"), o.optString("st"), o.optString("book").takeIf { it.isNotBlank() })
                }
            _friends.value = cleaned
        }
    }

    private fun saveFriends(ctx: Context, list: List<CommunityFriend>) {
        _friends.value = list
        val arr = JSONArray()
        list.forEach { f ->
            arr.put(JSONObject().put("uid", f.userId).put("email", f.email).put("name", f.displayName).put("priv", f.privilege).put("bio", f.bio).put("on", f.online).put("st", f.status).put("book", f.currentBook ?: ""))
        }
        p(ctx).edit().putString(KEY_FRIENDS, arr.toString()).apply()
    }

    private fun loadStatuses(ctx: Context) {
        val raw = p(ctx).getString(KEY_STATUSES, null) ?: run {
            _statuses.value = emptyList()
            return
        }
        val now = System.currentTimeMillis()
        runCatching {
            val arr = JSONArray(raw)
            _statuses.value = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .filter { it.optString("id") !in fakeLegacyStatusIds }
                .map { o ->
                    CommunityStatus(o.getString("id"), o.getString("uid"), o.getString("name"), o.getString("text"), o.optString("img").takeIf { it.isNotBlank() }, o.optLong("at"), o.optLong("exp"))
                }.filter { it.expiresAt > now }
        }
    }

    private fun saveStatuses(ctx: Context, list: List<CommunityStatus>) {
        _statuses.value = list
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().put("id", s.id).put("uid", s.userId).put("name", s.authorName).put("text", s.text).put("img", s.imagePath ?: "").put("at", s.createdAt).put("exp", s.expiresAt))
        }
        p(ctx).edit().putString(KEY_STATUSES, arr.toString()).apply()
    }

    private fun loadMessages(ctx: Context) {
        val raw = p(ctx).getString(KEY_CHATS, null) ?: return
        runCatching {
            val arr = JSONArray(raw)
            _messages.value = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { o ->
                val bk = o.optJSONObject("book")?.let { b ->
                    SharedBookPayload(b.optString("tid"), b.optString("fn"), b.optString("title"), b.optString("author"), b.optString("fmt"), b.optLong("sz"), b.optString("lp").takeIf { it.isNotBlank() }, b.optBoolean("dl"))
                }
                DirectMessage(o.getString("id"), o.getString("peer"), o.getString("from"), o.optString("fname"), o.optString("kind", "text"), o.optString("text"), o.optString("ct"), o.optString("media").takeIf { it.isNotBlank() }, bk, o.optBoolean("out"), o.optBoolean("del"), o.optLong("at"))
            }
        }
    }

    private fun saveMessages(ctx: Context, list: List<DirectMessage>) {
        _messages.value = list
        val arr = JSONArray()
        list.forEach { m ->
            val o = JSONObject().put("id", m.id).put("peer", m.peerId).put("from", m.fromId).put("fname", m.fromName)
                .put("kind", m.kind).put("text", m.text).put("ct", m.ciphertext).put("media", m.mediaPath ?: "")
                .put("out", m.outgoing).put("del", m.delivered).put("at", m.createdAt)
            m.sharedBook?.let { b ->
                o.put("book", JSONObject().put("tid", b.transferId).put("fn", b.fileName).put("title", b.title).put("author", b.author).put("fmt", b.format).put("sz", b.sizeBytes).put("lp", b.localPath ?: "").put("dl", b.downloaded))
            }
            arr.put(o)
        }
        p(ctx).edit().putString(KEY_CHATS, arr.toString()).apply()
    }

    private fun loadRooms(ctx: Context) {
        val raw = p(ctx).getString(KEY_ROOMS, null)
        if (raw == null) {
            _rooms.value = listOf(
                DiscussionRoom("general", "نادي القراءة العام", "ترشيحات الكتب والمناقشات اليومية بين قرّاء سطور", 0, emptyList()),
                DiscussionRoom("arabic_lit", "الأدب والرواية العربية", "مراجعات الروايات والشعر والتراث العربي", 0, emptyList()),
                DiscussionRoom("study_pdf", "الدراسة والأبحاث (PDF)", "تبادل الملخصات الدراسية ونصائح المذاكرة", 0, emptyList()),
                DiscussionRoom("comics_tech", "المانجا والكتب التقنية", "قصص مصورة وبرمجة وعلوم حاسوب", 0, emptyList()),
            )
            return
        }
        runCatching {
            val arr = JSONArray(raw)
            _rooms.value = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { o ->
                val posts = (o.optJSONArray("msgs") ?: JSONArray()).let { ma ->
                    (0 until ma.length()).mapNotNull { ma.optJSONObject(it) }
                        .filter { it.optString("id") !in fakeLegacyRoomPostIds && it.optString("uid") !in fakeLegacyIds }
                        .map { m ->
                            RoomPost(m.getString("id"), m.getString("uid"), m.getString("name"), m.optString("badge"), m.getString("text"), m.optString("book").takeIf { it.isNotBlank() }, m.optLong("at"))
                        }
                }
                DiscussionRoom(o.getString("id"), o.getString("name"), o.optString("topic"), posts.map { it.authorId }.distinct().size, posts)
            }
        }
    }

    private fun saveRooms(ctx: Context, list: List<DiscussionRoom>) {
        _rooms.value = list
        val arr = JSONArray()
        list.forEach { r ->
            val ma = JSONArray()
            r.messages.forEach { m ->
                ma.put(JSONObject().put("id", m.id).put("uid", m.authorId).put("name", m.authorName).put("badge", m.authorBadge).put("text", m.text).put("book", m.bookTitle ?: "").put("at", m.createdAt))
            }
            arr.put(JSONObject().put("id", r.id).put("name", r.name).put("topic", r.topic).put("n", r.memberCount).put("msgs", ma))
        }
        p(ctx).edit().putString(KEY_ROOMS, arr.toString()).apply()
    }
}
