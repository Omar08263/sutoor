package app.sutoor.reader.ui

import app.sutoor.reader.integration.DeepLinks
import app.sutoor.reader.modes.ModeController
import app.sutoor.reader.CrashGuard
import app.sutoor.reader.StartupRules
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

import app.sutoor.reader.privacy.ui.TrackAGate
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.sutoor.reader.R
import app.sutoor.reader.app
import app.sutoor.reader.data.Annotation
import app.sutoor.reader.data.Book
import app.sutoor.reader.data.BookFormat
import app.sutoor.reader.reader.ReaderActivity
import app.sutoor.reader.reader.TextActions
import app.sutoor.reader.remote.Remote // [track-f]
import app.sutoor.reader.remote.RemoteOverlay // [track-f]
import app.sutoor.reader.ui.glass.GlassDialog
import app.sutoor.reader.ui.glass.GlassTextAction
import app.sutoor.reader.ui.glass.Glass
import app.sutoor.reader.community.CommunityStore
import app.sutoor.reader.community.SmartBannerHost
import app.sutoor.reader.v2.SecurityShield
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { importAndOpen(it) } }
    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri ?: return@registerForActivityResult
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            .onFailure { runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        app.prefs.addFolder(uri.toString())
        rescan()
    }
    private var pendingOp: Pair<Book, FileOp>? = null
    private val pickTarget = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val op = pendingOp; pendingOp = null
        if (uri == null || op == null) return@registerForActivityResult
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        lifecycleScope.launch {
            val ok = app.library.copyTo(op.first, uri, op.second == FileOp.MOVE)
            Toast.makeText(this@MainActivity, if (ok) R.string.done else R.string.op_failed, Toast.LENGTH_SHORT).show()
        }
    }
    private val legacyPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { hasAccess.value = app.library.hasAllFilesAccess(); rescan() }

    private val hasAccess = mutableStateOf(false)
    private val firstRun = mutableStateOf(false)
    private val welcomeTourOpen = mutableStateOf(false)
    private val aboutId = mutableStateOf<Long?>(null)
    private val settingsOpen = mutableStateOf(false)
    private val renameBook = mutableStateOf<Book?>(null)
    private val deleteBook = mutableStateOf<Book?>(null)
    private val supportOpen = mutableStateOf(false)

    /** v1.1: set when this activity opened the reader, so the next onResume (back from the book) skips the storage rescan. */
    private var openedReader = false

    override fun onCreate(savedInstanceState: Bundle?) {
        runCatching { installSplashScreen() }.onFailure { setTheme(R.style.Theme_Sutoor) } // v1.1.1: safe SplashScreen fallback on Android 12 One UI
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hasAccess.value = app.library.hasAllFilesAccess()
        firstRun.value = !app.prefs.onboarded
        welcomeTourOpen.value = app.prefs.onboarded && WelcomeTourPrefs.shouldShow(this)
        CommunityStore.load(this)
        SecurityShield.applyWindowShield(this)
        setContent {
            val s by app.prefs.app.collectAsState()
            LaunchedEffect(s.fullscreen) { applyFullscreen(s.fullscreen == "reading_library") }
            SutoorTheme(appTheme = s.appTheme, dynamic = s.dynamicColor, accent = s.accent) {
                val actions = LibraryActions(
                    open = ::openBook,
                    pickFile = { pickFile.launch(arrayOf("*/*")) },
                    pickFolder = { pickFolder.launch(null) },
                    grantAll = ::requestAllFiles,
                    rescan = ::rescan,
                    openAbout = { aboutId.value = it.id },
                    openSettings = { settingsOpen.value = true },
                    shareFiles = ::shareFiles,
                    fileOp = ::fileOp,
                    openAnnotation = ::openAnnotation,
                    feedback = ::feedback,
                    support = { supportOpen.value = true },
                )
                when {
                    firstRun.value -> FirstRunScreen(
                        hasAccess = hasAccess.value, onRequestAccess = ::requestAllFiles, onPermissionSettings = ::openAppSettings,
                        onPickFolder = { pickFolder.launch(null) }, onPickFile = { pickFile.launch(arrayOf("*/*")) }, onClose = { finish() },
                        onDone = {
                            app.prefs.onboarded = true
                            app.prefs.setApp(app.prefs.app.value.copy(section = "BOOKS"))
                            firstRun.value = false
                            if (WelcomeTourPrefs.shouldShow(this@MainActivity)) welcomeTourOpen.value = true
                        },
                    )
                    welcomeTourOpen.value -> WelcomeTourScreen(onFinish = { welcomeTourOpen.value = false })
                    settingsOpen.value -> SettingsScreen(onBack = { settingsOpen.value = false }, onOpenTour = { settingsOpen.value = false; welcomeTourOpen.value = true })
                    aboutId.value != null -> AboutDocScreen(aboutId.value!!, onBack = { aboutId.value = null }, onRead = { openBook(it) }, actions = actions)
                    else -> LibraryScreen(actions)
                }
                renameBook.value?.let { b ->
                    TextInputDialog(stringResource(R.string.rename_file), b.fileName, { renameBook.value = null }) { n ->
                        if (n.isNotBlank()) lifecycleScope.launch { if (!app.library.rename(b, n)) Toast.makeText(this@MainActivity, R.string.op_failed, Toast.LENGTH_SHORT).show() }
                    }
                }
                deleteBook.value?.let { b ->
                    GlassDialog(onDismiss = { deleteBook.value = null }, title = stringResource(R.string.delete_file),
                        confirm = { GlassTextAction(stringResource(R.string.delete), { deleteBook.value = null; lifecycleScope.launch { app.library.deleteFile(b) } }, Color(0xFFFF8A80)) },
                        dismiss = { GlassTextAction(stringResource(R.string.cancel), { deleteBook.value = null }, Glass.colors.textSecondary) }) {
                        Text(stringResource(R.string.delete_file_confirm, b.fileName))
                    }
                }
                if (supportOpen.value) GlassDialog(onDismiss = { supportOpen.value = false }, title = stringResource(R.string.support_reader),
                    confirm = { GlassTextAction(stringResource(R.string.m_share_app), { supportOpen.value = false; TextActions.share(this, getString(R.string.share_app_text)) }) },
                    dismiss = { GlassTextAction(stringResource(R.string.cancel), { supportOpen.value = false }, Glass.colors.textSecondary) }) {
                    Text(stringResource(R.string.support_body))
                }
                RemoteOverlay() // [track-f] backend broadcasts, version rules, maintenance, feedback sheet
                SmartBannerHost() // calm contextual reading & community notifications
            }
        }
        runCatching { TrackAGate.onCreate(this) }.onFailure { CrashGuard.record(this, "track_a_gate", it) } // [track-a]
        runCatching { handleIntent(intent) }.onFailure { CrashGuard.record(this, "handle_intent", it) }
        if (savedInstanceState == null && app.prefs.onboarded && app.prefs.app.value.readOnStart && intent?.action == Intent.ACTION_MAIN) {
            runCatching {
                app.repo.book(app.prefs.lastBookId)?.takeIf { !it.inTrash && !it.missing }?.let { openBook(it) }
            }.onFailure { CrashGuard.record(this, "read_on_start", it) }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent) }

    override fun onResume() {
        super.onResume()
        SecurityShield.applyWindowShield(this)
        TrackAGate.onResume(this) // [track-a] #128 app lock
        hasAccess.value = app.library.hasAllFilesAccess()
        Remote.refreshIfStale(this) // [track-f] remote config (cached, fail-open, no-op until a backend URL is set)
        // v1.1 (Omar recording 2026-12-14): a full storage walk ran on EVERY resume, including each return from a book,
        // and competed with the first frame. Now: skipped when coming back from the reader or within 60 s of the last scan,
        // and started only after the next frame is drawn.
        val fromReader = openedReader; openedReader = false
        if (app.prefs.onboarded && app.prefs.app.value.autoScan &&
            StartupRules.shouldAutoRescan(android.os.SystemClock.elapsedRealtime(), app.lastScanAt, fromReader)) {
            android.view.Choreographer.getInstance().postFrameCallback { window.decorView.post { if (!isFinishing) rescan() } }
        }
    }

    private fun applyFullscreen(on: Boolean) {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (on) c.hide(WindowInsetsCompat.Type.statusBars()) else c.show(WindowInsetsCompat.Type.statusBars())
    }

    override fun onStop() { super.onStop(); TrackAGate.onStop() } // [track-a] #128

    private fun handleIntent(i: Intent?) {
        // [integrator] Track B #89 deep links from exported notes: sutoor://open?book=…&ann=…
        DeepLinks.parse(i?.data)?.let { t ->
            i?.data = null
            val b = app.repo.book(t.bookId)
            if (b == null) Toast.makeText(this, R.string.g_link_not_found, Toast.LENGTH_LONG).show()
            else openBook(b, t.annId?.let { a -> app.repo.annotations(b.id).firstOrNull { it.id == a }?.locator })
            return
        }
        if (TrackAGate.handleIntent(this, i)) return // [track-a] #122 share, #130 kids
        // v4.0 Offline Web Article Clipper: share any web URL from Chrome/browser → clean offline EPUB in Sutoor Library!
        if (i?.action == Intent.ACTION_SEND && i.type == "text/plain") {
            val sharedUrl = app.sutoor.reader.convert.WebArticleClipper.extractUrl(i.getStringExtra(Intent.EXTRA_TEXT))
            if (sharedUrl != null) {
                i.action = null
                Toast.makeText(this, "جارٍ حفظ المقال للقراءة بدون إنترنت…", Toast.LENGTH_SHORT).show()
                lifecycleScope.launch {
                    app.sutoor.reader.convert.WebArticleClipper.clipToEpub(this@MainActivity, sharedUrl)
                        .onSuccess { file -> importAndOpen(Uri.fromFile(file)) }
                        .onFailure { Toast.makeText(this@MainActivity, "تعذر حفظ المقال: ${it.message ?: ""}", Toast.LENGTH_LONG).show() }
                }
                return
            }
        }
        val uri = when (i?.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        } ?: return
        i?.action = null
        importAndOpen(uri)
    }

    private fun importAndOpen(uri: Uri) {
        lifecycleScope.launch {
            val id = app.library.import(uri)
            val b = id?.let { app.repo.book(it) }
            if (b == null) Toast.makeText(this@MainActivity, R.string.unsupported_file, Toast.LENGTH_LONG).show() else openBook(b)
        }
    }

    private fun openBook(b: Book, locator: String? = null) {
        if (TrackAGate.openSpecial(this, b)) return // [track-a] #55 DjVu plug-in
        if (b.format !in BookFormat.readable) {
            Toast.makeText(this, getString(R.string.format_soon, b.format.label), Toast.LENGTH_LONG).show(); return
        }
        if (b.missing) { Toast.makeText(this, R.string.file_missing, Toast.LENGTH_LONG).show(); return }
        if (b.inTrash) app.repo.restore(listOf(b.id))
        val i = ReaderActivity.intent(this, b.id, locator)
        openedReader = true
        if (app.prefs.app.value.multiDoc) i.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        startActivity(i)
    }

    private fun openAnnotation(a: Annotation) { app.repo.book(a.bookId)?.let { openBook(it, a.locator) } }

    private fun shareFiles(list: List<Book>) {
        val uris = ArrayList(list.mapNotNull { runCatching { app.library.shareUri(it) }.getOrNull() })
        if (uris.isEmpty()) return
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]).setType(app.library.mimeOf(list[0]))
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).setType("*/*")
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        TextActions.start(this, Intent.createChooser(i, getString(R.string.share_file)))
    }

    private fun fileOp(b: Book, op: FileOp) {
        when (op) {
            FileOp.MOVE, FileOp.COPY -> { pendingOp = b to op; pickTarget.launch(null) }
            FileOp.RENAME -> renameBook.value = b
            FileOp.DELETE -> if (ModeController.flags.value.deleteAllowed) deleteBook.value = b else Toast.makeText(this, R.string.g_not_in_kids, Toast.LENGTH_SHORT).show() // [integrator] Track E kids flags
        }
    }

    private fun feedback() {
        if (Remote.openFeedback(this)) return // [track-f] in-app feedback (#195) when the backend is live; e-mail otherwise
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_SUBJECT, "Sutoor ${app.packageManager.getPackageInfo(packageName, 0).versionName} feedback")
        if (!TextActions.start(this, i)) Toast.makeText(this, R.string.op_failed, Toast.LENGTH_SHORT).show()
    }

    private fun rescan() { app.rescan() }

    private fun requestAllFiles() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
                .onFailure { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        } else legacyPerm.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun openAppSettings() {
        TextActions.start(this, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }
}
