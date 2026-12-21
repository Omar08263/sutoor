package app.sutoor.reader.community

import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import app.sutoor.reader.app
import app.sutoor.reader.data.Book
import app.sutoor.reader.data.LibraryModel
import app.sutoor.reader.reader.ReaderActivity
import app.sutoor.reader.reader.TextActions
import app.sutoor.reader.ui.SutoorTheme
import app.sutoor.reader.ui.glass.*
import app.sutoor.reader.v2.SecurityShield
import kotlinx.coroutines.launch
import java.io.File

/**
 * Sutoor Community Activity — The single, clean, realistic online social hub on the main screen:
 *  - Strict Google/Email Auth + Mandatory Community Safety Charter gate before any online action
 *  - 5 clean tabs: المحادثات (WhatsApp-style E2E encrypted chat + media + direct book transfer) ·
 *    غرف النقاش (Topic Discussion Rooms) · الأصدقاء (Online readers + STR-ID friend requests) ·
 *    الحالات (24h text/photo statuses) · ملفي (Unique STR-ID, avatar, cover background, privileges, safety standing)
 *  - Built-in Smart Notifications drawer & Offline Content Moderation Engine on every upload/post
 */
class CommunityActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_TAB = "tab"
        fun intent(ctx: Context, tab: Int = 0): Intent =
            Intent(ctx, CommunityActivity::class.java).putExtra(EXTRA_TAB, tab)
    }

    private val pickedGoogleEmail = mutableStateOf<String?>(null)
    private var pendingImageAction: ((Uri) -> Unit)? = null
    private var pendingVideoAction: ((Uri) -> Unit)? = null

    private val googlePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val email = res.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        if (!email.isNullOrBlank()) {
            pickedGoogleEmail.value = email
            lifecycleScope.launch {
                val r = CommunityStore.signInWithGoogle(this@CommunityActivity, email, "", true)
                Toast.makeText(
                    this@CommunityActivity,
                    if (r.isSuccess) "تم تسجيل الدخول بحساب Google: $email" else (r.exceptionOrNull()?.message ?: "تعذّر الدخول"),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    private val imagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { pendingImageAction?.invoke(it) }
        pendingImageAction = null
    }

    private val videoPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { pendingVideoAction?.invoke(it) }
        pendingVideoAction = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        CommunityStore.load(this)
        SecurityShield.applyWindowShield(this)
        val startTab = intent.getIntExtra(EXTRA_TAB, 0).coerceIn(0, 4)
        setContent {
            val s by app.prefs.app.collectAsState()
            val account by CommunityStore.account.collectAsState()
            SutoorTheme(appTheme = s.appTheme, dynamic = s.dynamicColor, accent = s.accent) {
                if (account == null || !account!!.charterAccepted) {
                    CommunityAuthScreen(
                        pickedGoogleEmail = pickedGoogleEmail.value,
                        onLaunchGooglePicker = {
                            runCatching { googlePicker.launch(CommunityStore.googlePickerIntent()) }
                                .onFailure { Toast.makeText(this, "أدخل بريدك الإلكتروني أو حساب Google مباشرة.", Toast.LENGTH_SHORT).show() }
                        },
                        onAuthenticated = {},
                        onBack = { finish() },
                    )
                } else {
                    CommunityHubScreen(
                        initialTab = startTab,
                        account = account!!,
                        onPickImage = { cb -> pendingImageAction = cb; imagePicker.launch("image/*") },
                        onPickVideo = { cb -> pendingVideoAction = cb; videoPicker.launch("video/*") },
                        onOpenBook = { bookId -> startActivity(ReaderActivity.intent(this, bookId)) },
                        onBack = { finish() },
                    )
                }
                SmartBannerHost()
            }
        }
    }
}

@Composable
private fun CommunityHubScreen(
    initialTab: Int,
    account: ReaderAccount,
    onPickImage: ((Uri) -> Unit) -> Unit,
    onPickVideo: ((Uri) -> Unit) -> Unit,
    onOpenBook: (Long) -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val c = Glass.colors
    val density = LocalDensity.current
    var topPad by remember { mutableStateOf(68.dp) }
    var tab by remember { mutableIntStateOf(initialTab) }
    var activeChatPeer by remember { mutableStateOf<CommunityFriend?>(null) }
    var activeRoomId by remember { mutableStateOf<String?>(null) }
    var notifsOpen by remember { mutableStateOf(false) }

    val notifs by SmartNotificationCenter.items.collectAsState()
    val unread = remember(notifs) { notifs.count { !it.read } }
    val onlineCount by CommunityStore.onlineCount.collectAsState()
    val syncing by CommunityStore.syncing.collectAsState()
    val lastSyncAt by CommunityStore.lastSyncAt.collectAsState()
    val scope = rememberCoroutineScope()
    val currentBookTitle = remember { runCatching { ctx.app.repo.books.value.firstOrNull { !it.inTrash && it.lastReadAt > 0L }?.title }.getOrNull() }

    LaunchedEffect(account.userId) {
        CommunityStore.syncWithServer(ctx, currentBookTitle)
        while (true) {
            kotlinx.coroutines.delay(45_000L)
            CommunityStore.syncWithServer(ctx, currentBookTitle)
        }
    }

    val tabs = listOf("المحادثات", "غرف النقاش", "الأصدقاء", "الحالات", "ملفي")

    GlassBackdrop {
        Box(Modifier.fillMaxSize().glassSource()) {
            when {
                activeChatPeer != null -> DirectChatView(
                    peer = activeChatPeer!!,
                    topPad = topPad,
                    onPickImage = onPickImage,
                    onPickVideo = onPickVideo,
                    onOpenBook = onOpenBook,
                )
                activeRoomId != null -> RoomDetailView(roomId = activeRoomId!!, topPad = topPad)
                else -> Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(top = topPad + 8.dp, bottom = 36.dp)
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        tabs.forEachIndexed { idx, label ->
                            val sel = idx == tab
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (sel) c.accent else c.tintThin)
                                    .border(0.8.dp, if (sel) c.accent else c.separator, RoundedCornerShape(50))
                                    .clickable { tab = idx }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                            ) {
                                Text(label, style = Glass.type.footnote, color = if (sel) c.onAccent else c.text, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium)
                            }
                        }
                    }

                    when (tab) {
                        0 -> ChatsListTab(onOpenChat = { activeChatPeer = it })
                        1 -> DiscussionRoomsTab(onOpenRoom = { activeRoomId = it })
                        2 -> FriendsOnlineTab(onMessageFriend = { activeChatPeer = it })
                        3 -> StatusesTab(onPickImage = onPickImage)
                        else -> ProfileTab(account = account, onPickImage = onPickImage)
                    }
                }
            }
        }

        GlassToolbar(Modifier.align(Alignment.TopCenter).onSizeChanged { topPad = with(density) { it.height.toDp() } }) {
            GlassToolbarRow(
                navigation = {
                    GlassBarIcon(onClick = {
                        when {
                            activeChatPeer != null -> activeChatPeer = null
                            activeRoomId != null -> activeRoomId = null
                            else -> onBack()
                        }
                    }, contentDescription = "رجوع") {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = c.text)
                    }
                },
                title = {
                    val titleText = when {
                        activeChatPeer != null -> "${activeChatPeer!!.displayName} (${if (activeChatPeer!!.online) "متصل" else "غير متصل"})"
                        activeRoomId != null -> CommunityStore.rooms.value.firstOrNull { it.id == activeRoomId }?.name ?: "غرفة نقاش"
                        else -> "مجتمع سطور"
                    }
                    Column {
                        Text(titleText, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (activeChatPeer == null && activeRoomId == null) {
                            Text(
                                if (syncing) "جارٍ المزامنة مع خادم سطور…"
                                else if (lastSyncAt > 0L) "متصل بالخادم المباشر · $onlineCount متصل الآن"
                                else "خادم سطور المباشر",
                                style = Glass.type.caption,
                                color = if (lastSyncAt > 0L) Color(0xFF4CAF50) else c.textSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                },
                actions = {
                    GlassBarIcon(onClick = { scope.launch { CommunityStore.syncWithServer(ctx, currentBookTitle) } }, contentDescription = "تحديث") {
                        Icon(Icons.Default.Refresh, null, tint = if (syncing) c.accent else c.text)
                    }
                    Box {
                        GlassBarIcon(onClick = { notifsOpen = true; SmartNotificationCenter.markAllRead(ctx) }, contentDescription = "الإشعارات") {
                            Icon(Icons.Outlined.Notifications, null, tint = c.text)
                        }
                        if (unread > 0) {
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(6.dp).size(16.dp).clip(CircleShape).background(Color(0xFFE5484D)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("${unread.coerceAtMost(9)}", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                },
            )
        }
    }

    if (notifsOpen) {
        GlassSheet(onDismiss = { notifsOpen = false }) {
            Column(Modifier.padding(16.dp).heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الإشعارات الذكية", style = Glass.type.title3, color = c.text, fontWeight = FontWeight.Bold)
                if (notifs.isEmpty()) Text("لا توجد إشعارات جديدة حالياً.", style = Glass.type.subhead, color = c.textSecondary)
                notifs.forEach { n ->
                    GlassCard(Modifier.fillMaxWidth(), elevation = 1.dp, shape = RoundedCornerShape(14.dp), padding = PaddingValues(12.dp)) {
                        Text(n.title, style = Glass.type.headline, color = c.text)
                        Text(n.body, style = Glass.type.footnote, color = c.textSecondary)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ TAB 0: CHATS LIST + DIRECT E2E CHAT
@Composable
private fun ChatsListTab(onOpenChat: (CommunityFriend) -> Unit) {
    val friends by CommunityStore.friends.collectAsState()
    val messages by CommunityStore.messages.collectAsState()
    val c = Glass.colors
    val activeFriends = friends.filter { it.status == "friend" }

    GlassCard(Modifier.fillMaxWidth(), elevation = 2.dp, shape = RoundedCornerShape(16.dp), padding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Lock, null, tint = c.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("جميع المحادثات الخاصة مشفّرة بالكامل بتقنية AES-256-GCM ومحمية بفحص تلقائي للوسائط.", style = Glass.type.caption, color = c.textSecondary)
        }
    }

    if (activeFriends.isEmpty()) {
        val ctx = LocalContext.current
        val me by CommunityStore.account.collectAsState()
        GlassCard(Modifier.fillMaxWidth(), elevation = 2.dp, shape = RoundedCornerShape(18.dp), padding = PaddingValues(16.dp)) {
            Text("لا توجد محادثات بعد", style = Glass.type.headline, color = c.text)
            Spacer(Modifier.height(4.dp))
            Text(
                "مجتمع سطور متصل بالخادم الحقيقي ولا يعرض حسابات وهمية. شارك معرّفك مع أصدقائك أو أضفهم من تبويب «الأصدقاء» لبدء المحادثات المشفّرة وتبادل الكتب.",
                style = Glass.type.footnote, color = c.textSecondary,
            )
            me?.let { acc ->
                Spacer(Modifier.height(10.dp))
                GlassButton(onClick = {
                    TextActions.share(ctx, "أضفني في مجتمع سطور عبر معرّفي: ${acc.userId}")
                }, modifier = Modifier.fillMaxWidth(), prominent = true) {
                    Text("مشاركة معرّفي (${acc.userId})")
                }
            }
        }
    } else {
        activeFriends.forEach { f ->
            val last = messages.firstOrNull { it.peerId == f.userId }
            GlassCard(Modifier.fillMaxWidth(), onClick = { onOpenChat(f) }, elevation = 2.dp, shape = RoundedCornerShape(16.dp), padding = PaddingValues(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                        Text(f.displayName.take(1), style = Glass.type.headline, color = c.accent, fontWeight = FontWeight.Bold)
                        Box(
                            Modifier.align(Alignment.BottomEnd).size(11.dp).clip(CircleShape)
                                .background(if (f.online) Color(0xFF2ECC71) else Color.Gray).border(1.5.dp, c.meshBase, CircleShape),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(f.displayName, style = Glass.type.headline, color = c.text)
                            Text(f.userId, style = Glass.type.caption, color = c.textTertiary)
                        }
                        Text(
                            last?.text ?: f.currentBook?.let { "يقرأ الآن: $it" } ?: "اضغط لبدء محادثة مشفّرة أو إرسال كتاب",
                            style = Glass.type.footnote,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DirectChatView(
    peer: CommunityFriend,
    topPad: androidx.compose.ui.unit.Dp,
    onPickImage: ((Uri) -> Unit) -> Unit,
    onPickVideo: ((Uri) -> Unit) -> Unit,
    onOpenBook: (Long) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val allMsgs by CommunityStore.messages.collectAsState()
    val thread = remember(allMsgs, peer.userId) { allMsgs.filter { it.peerId == peer.userId }.reversed() }
    val libraryBooks by ctx.app.repo.books.collectAsState()
    val activeBooks = remember(libraryBooks) { libraryBooks.filter { !it.inTrash } }
    val c = Glass.colors

    var input by remember { mutableStateOf("") }
    var bookSheetOpen by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(top = topPad).navigationBarsPadding().imePadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "محادثة مشفّرة بين جهازيكما (AES-256-GCM) · ${peer.userId}",
                style = Glass.type.caption,
                color = c.textTertiary,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            )
            if (thread.isEmpty()) {
                GlassCard(Modifier.fillMaxWidth(), elevation = 1.dp, shape = RoundedCornerShape(16.dp), padding = PaddingValues(14.dp)) {
                    Text("يمكنك إرسال رسائل نصية، صور، فيديوهات آمنة، أو إرسال أي كتاب من مكتبتك مباشرة إلى ${peer.displayName}.", style = Glass.type.footnote, color = c.textSecondary)
                }
            }
            thread.forEach { m ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.outgoing) Arrangement.End else Arrangement.Start) {
                    Column(
                        Modifier
                            .widthIn(max = 320.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (m.outgoing) c.accent.copy(alpha = 0.22f) else c.tintStrong)
                            .border(0.6.dp, c.separator, RoundedCornerShape(16.dp))
                            .padding(12.dp),
                    ) {
                        m.mediaPath?.takeIf { m.kind == "image" && File(it).exists() }?.let { path ->
                            val bmp = remember(path) { runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull() }
                            bmp?.let {
                                Image(it, null, Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                        if (m.kind == "video") {
                            Text("فيديو مشفّر تم فحص إطاراته أمنياً ✓", style = Glass.type.caption, color = c.accent, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                        }
                        m.sharedBook?.let { bk ->
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.tintThin).padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = c.accent, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(bk.title, style = Glass.type.headline, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text("${bk.format} · ${LibraryModel.humanSize(bk.sizeBytes)}", style = Glass.type.caption, color = c.textSecondary)
                                    }
                                }
                                GlassButton(
                                    onClick = {
                                        scope.launch {
                                            val r = CommunityStore.downloadSharedBookToLibrary(ctx, m.id)
                                            if (r.isSuccess) {
                                                Toast.makeText(ctx, "تم تحميل الكتاب إلى مكتبتك ✓", Toast.LENGTH_SHORT).show()
                                                onOpenBook(r.getOrThrow())
                                            } else {
                                                Toast.makeText(ctx, r.exceptionOrNull()?.message ?: "تعذّر التحميل", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    prominent = !bk.downloaded,
                                ) {
                                    Text(if (bk.downloaded) "فتح في مكتبتي" else "تحميل إلى مكتبتي")
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        Text(m.text, style = Glass.type.body, color = c.text)
                        Text(
                            if (m.delivered) "مشفّر · مُسلّم" else "مشفّر · محفوظ محلياً",
                            style = Glass.type.caption,
                            color = c.textTertiary,
                            modifier = Modifier.align(Alignment.End).padding(top = 3.dp),
                        )
                    }
                }
            }
        }

        // Compose Bar
        Row(
            Modifier.fillMaxWidth().background(c.tintStrong).border(0.6.dp, c.separator).padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassBarIcon(onClick = { bookSheetOpen = true }, contentDescription = "إرسال كتاب من مكتبتي") {
                Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = c.accent)
            }
            GlassBarIcon(onClick = {
                onPickImage { uri ->
                    scope.launch {
                        val r = CommunityStore.sendDirectMessage(ctx, peer, input, "image", mediaUri = uri)
                        if (r.isSuccess) input = ""
                        else Toast.makeText(ctx, r.exceptionOrNull()?.message ?: "تم حظر الصورة", Toast.LENGTH_LONG).show()
                    }
                }
            }, contentDescription = "إرسال صورة") {
                Icon(Icons.Outlined.Image, null, tint = c.text)
            }
            GlassBarIcon(onClick = {
                onPickVideo { uri ->
                    scope.launch {
                        val r = CommunityStore.sendDirectMessage(ctx, peer, input, "video", mediaUri = uri)
                        if (r.isSuccess) input = ""
                        else Toast.makeText(ctx, r.exceptionOrNull()?.message ?: "تم حظر الفيديو", Toast.LENGTH_LONG).show()
                    }
                }
            }, contentDescription = "إرسال فيديو") {
                Icon(Icons.Outlined.Videocam, null, tint = c.text)
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("اكتب رسالة مشفّرة...") },
                modifier = Modifier.weight(1f),
                maxLines = 3,
                shape = RoundedCornerShape(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            GlassBarIcon(onClick = {
                if (input.isBlank()) return@GlassBarIcon
                val txt = input
                scope.launch {
                    val r = CommunityStore.sendDirectMessage(ctx, peer, txt, "text")
                    if (r.isSuccess) input = ""
                    else Toast.makeText(ctx, r.exceptionOrNull()?.message ?: "تم حظر الرسالة", Toast.LENGTH_LONG).show()
                }
            }, contentDescription = "إرسال") {
                Icon(Icons.AutoMirrored.Filled.Send, null, tint = c.accent)
            }
        }
    }

    if (bookSheetOpen) {
        GlassSheet(onDismiss = { bookSheetOpen = false }) {
            Column(Modifier.padding(16.dp).heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("اختر كتاباً من مكتبتك لإرساله إلى ${peer.displayName}", style = Glass.type.headline, color = c.text)
                if (activeBooks.isEmpty()) Text("لا توجد كتب في مكتبتك حالياً.", style = Glass.type.footnote, color = c.textSecondary)
                activeBooks.take(30).forEach { bk: Book ->
                    GlassCard(Modifier.fillMaxWidth(), onClick = {
                        bookSheetOpen = false
                        scope.launch {
                            val r = CommunityStore.sendDirectMessage(ctx, peer, "", "book", bookToShare = bk)
                            Toast.makeText(ctx, if (r.isSuccess) "تم إرسال «${bk.title}» ✓" else (r.exceptionOrNull()?.message ?: "خطأ"), Toast.LENGTH_LONG).show()
                        }
                    }, elevation = 1.dp, shape = RoundedCornerShape(14.dp), padding = PaddingValues(12.dp)) {
                        Text(bk.title, style = Glass.type.headline, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${bk.format.label} · ${LibraryModel.humanSize(bk.size)}", style = Glass.type.caption, color = c.textSecondary)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ TAB 1: DISCUSSION ROOMS
@Composable
private fun DiscussionRoomsTab(onOpenRoom: (String) -> Unit) {
    val ctx = LocalContext.current
    val rooms by CommunityStore.rooms.collectAsState()
    val c = Glass.colors
    var createOpen by remember { mutableStateOf(false) }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("غرف النقاش العامة", style = Glass.type.headline, color = c.text)
        GlassTextAction("+ إنشاء غرفة", { createOpen = true })
    }

    rooms.forEach { r ->
        GlassCard(Modifier.fillMaxWidth(), onClick = { onOpenRoom(r.id) }, elevation = 2.dp, shape = RoundedCornerShape(16.dp), padding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Forum, null, tint = c.accent, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.name, style = Glass.type.headline, color = c.text)
                    Text(r.topic, style = Glass.type.footnote, color = c.textSecondary, maxLines = 2)
                }
                Text("${r.memberCount} عضو", style = Glass.type.caption, color = c.accent)
            }
        }
    }

    if (createOpen) {
        var rName by remember { mutableStateOf("") }
        var rTopic by remember { mutableStateOf("") }
        GlassDialog(
            onDismiss = { createOpen = false },
            title = "إنشاء غرفة نقاش جديدة",
            confirm = {
                GlassTextAction("إنشاء", {
                    if (rName.isNotBlank()) {
                        val res = CommunityStore.createRoom(ctx, rName, rTopic.ifBlank { "نقاش مفتوح للقرّاء" })
                        if (res.isSuccess) createOpen = false
                        else Toast.makeText(ctx, res.exceptionOrNull()?.message ?: "محتوى مخالف", Toast.LENGTH_LONG).show()
                    }
                })
            },
            dismiss = { GlassTextAction("إلغاء", { createOpen = false }, c.textSecondary) },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(rName, { rName = it.take(50) }, label = { Text("اسم الغرفة") }, singleLine = true, shape = RoundedCornerShape(12.dp))
                OutlinedTextField(rTopic, { rTopic = it.take(120) }, label = { Text("وصف الموضوع") }, shape = RoundedCornerShape(12.dp))
            }
        }
    }
}

@Composable
private fun RoomDetailView(roomId: String, topPad: androidx.compose.ui.unit.Dp) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rooms by CommunityStore.rooms.collectAsState()
    val room = rooms.firstOrNull { it.id == roomId }
    val c = Glass.colors
    var text by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().padding(top = topPad).navigationBarsPadding().imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            room?.topic?.let { Text(it, style = Glass.type.footnote, color = c.textSecondary) }
            val msgs = room?.messages.orEmpty()
            if (msgs.isEmpty()) Text("كن أول من يبدأ النقاش في هذه الغرفة.", style = Glass.type.subhead, color = c.textSecondary)
            msgs.forEach { post ->
                GlassCard(Modifier.fillMaxWidth(), elevation = 2.dp, shape = RoundedCornerShape(14.dp), padding = PaddingValues(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${post.authorName} · ${post.authorId}", style = Glass.type.caption, color = c.accent, fontWeight = FontWeight.Bold)
                        Text(post.authorBadge, style = Glass.type.caption, color = c.textTertiary)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(post.text, style = Glass.type.body, color = c.text)
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(c.tintStrong).border(0.6.dp, c.separator).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text("شارك رأيك في النقاش...") }, maxLines = 3, shape = RoundedCornerShape(14.dp))
            GlassBarIcon(onClick = {
                if (text.isBlank()) return@GlassBarIcon
                val t = text
                scope.launch {
                    val r = CommunityStore.postInRoom(ctx, roomId, t)
                    if (r.isSuccess) text = ""
                    else Toast.makeText(ctx, r.exceptionOrNull()?.message ?: "تم الحظر تلقائياً", Toast.LENGTH_LONG).show()
                }
            }, contentDescription = "إرسال") {
                Icon(Icons.AutoMirrored.Filled.Send, null, tint = c.accent)
            }
        }
    }
}

// ------------------------------------------------------------------ TAB 2: FRIENDS & ONLINE READERS
@Composable
private fun FriendsOnlineTab(onMessageFriend: (CommunityFriend) -> Unit) {
    val ctx = LocalContext.current
    val friends by CommunityStore.friends.collectAsState()
    val c = Glass.colors
    var addQuery by remember { mutableStateOf("") }

    GlassCard(Modifier.fillMaxWidth(), elevation = 2.dp, shape = RoundedCornerShape(18.dp), padding = PaddingValues(14.dp)) {
        Text("إضافة صديق بمعرّف سطور (STR-ID) أو بريد Google", style = Glass.type.headline, color = c.text)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(addQuery, { addQuery = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("STR-100201 أو friend@gmail.com") }, shape = RoundedCornerShape(12.dp))
            GlassButton(onClick = {
                val r = CommunityStore.addFriend(ctx, addQuery)
                if (r.isSuccess) { addQuery = ""; Toast.makeText(ctx, "تمت إضافة الصديق بنجاح ✓", Toast.LENGTH_SHORT).show() }
                else Toast.makeText(ctx, r.exceptionOrNull()?.message ?: "خطأ", Toast.LENGTH_SHORT).show()
            }, prominent = true) { Text("إضافة") }
        }
    }

    val pending = friends.filter { it.status == "pending_in" }
    if (pending.isNotEmpty()) {
        GlassSectionTitle("طلبات الصداقة (${pending.size})")
        pending.forEach { f ->
            GlassCard(Modifier.fillMaxWidth(), elevation = 2.dp, shape = RoundedCornerShape(16.dp), padding = PaddingValues(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${f.displayName} (${f.userId})", style = Glass.type.headline, color = c.text)
                        Text(f.bio, style = Glass.type.footnote, color = c.textSecondary)
                    }
                    GlassButton(onClick = { CommunityStore.acceptFriend(ctx, f.userId) }, prominent = true) { Text("قبول") }
                }
            }
        }
    }

    GlassSectionTitle("المتصلون والأصدقاء (${friends.count { it.online }} متصل الآن)")
    friends.filter { it.status != "pending_in" }.forEach { f ->
        GlassCard(Modifier.fillMaxWidth(), elevation = 2.dp, shape = RoundedCornerShape(16.dp), padding = PaddingValues(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (f.online) Color(0xFF2ECC71) else Color.Gray))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.displayName, style = Glass.type.headline, color = c.text)
                    Text("${f.userId} · ${f.privilege}" + (f.currentBook?.let { " · يقرأ: $it" } ?: ""), style = Glass.type.caption, color = c.textSecondary)
                }
                if (f.status == "friend") {
                    GlassTextAction("محادثة", { onMessageFriend(f) })
                } else {
                    GlassTextAction("إضافة", { CommunityStore.acceptFriend(ctx, f.userId) })
                }
            }
        }
    }
}

// ------------------------------------------------------------------ TAB 3: 24H STATUSES / STORIES
@Composable
private fun StatusesTab(onPickImage: ((Uri) -> Unit) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val statuses by CommunityStore.statuses.collectAsState()
    val c = Glass.colors
    var text by remember { mutableStateOf("") }
    var chosenImg by remember { mutableStateOf<Uri?>(null) }

    GlassCard(Modifier.fillMaxWidth(), elevation = 2.dp, shape = RoundedCornerShape(18.dp), padding = PaddingValues(14.dp)) {
        Text("نشر حالة جديدة (تظهر لمدة 24 ساعة)", style = Glass.type.headline, color = c.text)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(text, { text = it.take(240) }, Modifier.fillMaxWidth(), placeholder = { Text("ماذا تقرأ اليوم؟ شارك اقتباساً أو خاطرة...") }, maxLines = 3, shape = RoundedCornerShape(12.dp))
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(onClick = { onPickImage { chosenImg = it } }, modifier = Modifier.weight(1f)) {
                Text(if (chosenImg != null) "تم اختيار صورة ✓" else "إرفاق صورة")
            }
            GlassButton(
                onClick = {
                    if (text.isBlank() && chosenImg == null) return@GlassButton
                    scope.launch {
                        val r = CommunityStore.postStatus(ctx, text, chosenImg)
                        if (r.isSuccess) { text = ""; chosenImg = null }
                        else Toast.makeText(ctx, r.exceptionOrNull()?.message ?: "مرفوض أمنياً", Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.weight(1.2f),
                prominent = true,
            ) { Text("نشر الحالة") }
        }
    }

    GlassSectionTitle("حالات الأصدقاء (${statuses.size})")
    statuses.forEach { st ->
        GlassCard(Modifier.fillMaxWidth(), elevation = 2.dp, shape = RoundedCornerShape(16.dp), padding = PaddingValues(14.dp)) {
            Text("${st.authorName} · ${st.userId}", style = Glass.type.caption, color = c.accent, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            st.imagePath?.takeIf { File(it).exists() }?.let { path ->
                val bmp = remember(path) { runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull() }
                bmp?.let {
                    Image(it, null, Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                    Spacer(Modifier.height(8.dp))
                }
            }
            if (st.text.isNotBlank()) Text(st.text, style = Glass.type.body, color = c.text)
        }
    }
}

// ------------------------------------------------------------------ TAB 4: PROFILE (STR-ID, AVATAR, COVER, BIO, SAFETY)
@Composable
private fun ProfileTab(account: ReaderAccount, onPickImage: ((Uri) -> Unit) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = Glass.colors
    var name by remember(account.displayName) { mutableStateOf(account.displayName) }
    var bio by remember(account.bio) { mutableStateOf(account.bio) }
    val strikes = remember { ModerationLedger.strikes(ctx) }

    // Cover + Avatar Header
    GlassCard(Modifier.fillMaxWidth(), elevation = 3.dp, shape = RoundedCornerShape(22.dp), padding = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxWidth().height(135.dp).background(Brush.linearGradient(listOf(c.meshA, c.accent.copy(alpha = 0.45f))))) {
            account.coverPath?.takeIf { File(it).exists() }?.let { p ->
                val bmp = remember(p) { runCatching { BitmapFactory.decodeFile(p)?.asImageBitmap() }.getOrNull() }
                bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Box(
                Modifier.align(Alignment.TopEnd).padding(10.dp).clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable {
                        onPickImage { uri ->
                            scope.launch {
                                val r = CommunityStore.updateProfileImage(ctx, uri, isCover = true)
                                if (r.isFailure) Toast.makeText(ctx, r.exceptionOrNull()?.message ?: "مرفوض أمنياً", Toast.LENGTH_LONG).show()
                            }
                        }
                    }.padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text("تغيير صورة الغلاف", style = Glass.type.caption, color = Color.White)
            }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(64.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.22f))
                        .border(2.dp, c.accent, CircleShape)
                        .clickable {
                            onPickImage { uri ->
                                scope.launch {
                                    val r = CommunityStore.updateProfileImage(ctx, uri, isCover = false)
                                    if (r.isFailure) Toast.makeText(ctx, r.exceptionOrNull()?.message ?: "مرفوض أمنياً", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val av = account.avatarPath?.takeIf { File(it).exists() }?.let { remember(it) { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() } }
                    if (av != null) Image(av, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Text(account.displayName.take(1), style = Glass.type.title2, color = c.accent, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(account.displayName, style = Glass.type.title3, color = c.text, fontWeight = FontWeight.Bold)
                    Text("${account.userId} · ${account.privilege}", style = Glass.type.footnote, color = c.accent)
                    Text(account.email, style = Glass.type.caption, color = c.textSecondary)
                }
                GlassTextAction("نسخ ID", {
                    TextActions.copy(ctx, account.userId)
                    Toast.makeText(ctx, "تم نسخ معرّفك: ${account.userId}", Toast.LENGTH_SHORT).show()
                })
            }
            OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("الاسم المعروض") }, shape = RoundedCornerShape(12.dp))
            OutlinedTextField(bio, { bio = it.take(200) }, Modifier.fillMaxWidth(), maxLines = 3, label = { Text("النبذة الشخصية") }, shape = RoundedCornerShape(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(onClick = {
                    val r = CommunityStore.updateProfileText(ctx, name, bio)
                    Toast.makeText(ctx, if (r.isSuccess) "تم حفظ الملف الشخصي ✓" else (r.exceptionOrNull()?.message ?: "مرفوض"), Toast.LENGTH_LONG).show()
                }, modifier = Modifier.weight(1.2f), prominent = true) { Text("حفظ التعديلات") }
                GlassButton(onClick = { CommunityStore.signOut(ctx) }, modifier = Modifier.weight(0.8f)) { Text("تسجيل خروج") }
            }
        }
    }

    GlassCard(Modifier.fillMaxWidth(), elevation = 2.dp, shape = RoundedCornerShape(18.dp), padding = PaddingValues(14.dp)) {
        Text("سجل الالتزام والأمان", style = Glass.type.headline, color = c.text)
        Spacer(Modifier.height(4.dp))
        Text("عدد المخالفات المسجلة: ${strikes.size} من 3 · نظام الفحص التلقائي للصور والفيديوهات والنصوص يعمل محلياً لحمايتك.", style = Glass.type.footnote, color = c.textSecondary)
        Text(
            if (account.serverSynced) "متصل بالسيرفر المباشر ✓" else "الوضع المحلي المتزامن (يرفع التغييرات تلقائياً فور توفر السيرفر)",
            style = Glass.type.caption,
            color = c.accent,
        )
    }
}
