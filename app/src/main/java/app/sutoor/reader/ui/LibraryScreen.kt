package app.sutoor.reader.ui

import app.sutoor.reader.integration.LibraryFrame
import app.sutoor.reader.integration.LibraryHighlightsHeader
import app.sutoor.reader.ui.design.AdaptiveLayout
import app.sutoor.reader.ui.design.LayoutKind

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sutoor.reader.R
import app.sutoor.reader.i18n.ArabicText // [track-c]
import app.sutoor.reader.app
import app.sutoor.reader.surprises.EasterEggs // [track-e]
import app.sutoor.reader.surprises.SearchEasterEgg // [track-e]
import app.sutoor.reader.data.*
import app.sutoor.reader.data.Annotation
import app.sutoor.reader.data.Collection
import app.sutoor.reader.reader.TextActions
import app.sutoor.reader.ui.glass.*
import app.sutoor.reader.v2.CelebrationsEngine
import app.sutoor.reader.v2.IllustratedEmptyBadge
import app.sutoor.reader.v2.SutoorV2Activity
import app.sutoor.reader.v2.emptyArtFor
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

enum class FileOp { MOVE, COPY, RENAME, DELETE }

data class LibraryActions(
    val open: (Book) -> Unit,
    val pickFile: () -> Unit,
    val pickFolder: () -> Unit,
    val grantAll: () -> Unit,
    val rescan: () -> Unit,
    val openAbout: (Book) -> Unit = {},
    val openSettings: () -> Unit = {},
    val shareFiles: (List<Book>) -> Unit = {},
    val fileOp: (Book, FileOp) -> Unit = { _, _ -> },
    val openAnnotation: (Annotation) -> Unit = {},
    val feedback: () -> Unit = {},
    val support: () -> Unit = {},
)

/** Drawer entries in ReadEra's exact order (docs/READERA_TEARDOWN.md §2.2). */
data class DrawerEntry(val section: Section, val label: Int, val icon: ImageVector)

val drawerEntries = listOf(
    DrawerEntry(Section.READING_NOW, R.string.sec_reading_now, Icons.Default.Repeat),
    DrawerEntry(Section.BOOKS, R.string.sec_books, Icons.Outlined.Description),
    DrawerEntry(Section.FAVORITES, R.string.sec_favorites, Icons.Outlined.StarBorder),
    DrawerEntry(Section.TO_READ, R.string.sec_to_read, Icons.Outlined.Schedule),
    DrawerEntry(Section.HAVE_READ, R.string.sec_have_read, Icons.Default.DoneAll),
    DrawerEntry(Section.AUTHORS, R.string.sec_authors, Icons.Outlined.Person),
    DrawerEntry(Section.SERIES, R.string.sec_series, Icons.Outlined.LocalOffer),
    DrawerEntry(Section.COLLECTIONS, R.string.sec_collections, Icons.Outlined.CollectionsBookmark),
    DrawerEntry(Section.QUOTES, R.string.sec_quotes, Icons.Default.FormatQuote),
    DrawerEntry(Section.DICTIONARY, R.string.sec_dictionary, Icons.Default.Translate),
    DrawerEntry(Section.FORMATS, R.string.sec_formats, Icons.Outlined.Layers),
    DrawerEntry(Section.LANGUAGES, R.string.sec_languages, Icons.Default.Language),
    DrawerEntry(Section.FOLDERS, R.string.sec_folders, Icons.Outlined.Folder),
    DrawerEntry(Section.DOWNLOADS, R.string.sec_downloads, Icons.Default.Download),
    DrawerEntry(Section.TRASH, R.string.sec_trash, Icons.Outlined.DeleteOutline),
)

fun sectionLabel(s: Section): Int = drawerEntries.first { it.section == s }.label

@Composable
fun LibraryScreen(actions: LibraryActions, initialDrawerOpen: Boolean = false) {
    val ctx = LocalContext.current
    val app = ctx.app
    val books by app.repo.books.collectAsState()
    val collections by app.repo.collections.collectAsState()
    val changes by app.repo.changes.collectAsState()
    val scanning by app.library.scanning.collectAsState()
    val settings by app.prefs.app.collectAsState()
    val sortTick by app.prefs.sortTick.collectAsState()
    val section = Section.of(settings.section)
    val view = ViewMode.of(settings.view)
    val drawer = rememberDrawerState(if (initialDrawerOpen) DrawerValue.Open else DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var group by rememberSaveable(section) { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var selection by remember(section) { mutableStateOf(setOf<Long>()) }
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) } // sort | view | filter | empty_trash | new_collection
    var bookMenu by remember { mutableStateOf<Book?>(null) }
    var collectionsFor by remember { mutableStateOf<List<Book>?>(null) }
    var lastBack by remember { mutableStateOf(0L) }

    val bookCols by rememberIo(emptyMap<Long, Set<Long>>(), collections, changes, books) { app.repo.bookCollections() } // v1.1: off the main thread
    val colNames = remember(collections) { collections.associate { it.id to it.name } }
    val unknown = stringResource(R.string.unknown_author)
    val sort = remember(section, sortTick) { SortSpec.decode(app.prefs.sortFor(section.name, SortSpec.default(section).encode()), section) }
    val filters = remember(sortTick) { app.prefs.filters().mapNotNull { f -> LibFilter.entries.firstOrNull { it.name == f } }.toSet() }

    val inSection = remember(books, section) { books.filter { LibraryModel.inSection(it, section) } }
    val visible = remember(inSection, group, query, sort, filters, bookCols, section) {
        var l = inSection
        group?.let { g -> l = l.filter { g in LibraryModel.groupKeys(it, section, unknown, bookCols, colNames) } }
        if (!section.grouped || group != null) l = LibraryModel.applyFilters(l, filters, bookCols)
        LibraryModel.sort(LibraryModel.search(l, query), sort)
    }
    val selecting = selection.isNotEmpty()

    fun goSection(s: Section) { app.prefs.setApp(settings.copy(section = s.name)); group = null; selection = emptySet(); scope.launch { drawer.close() } }
    fun toggleSel(b: Book) { selection = if (b.id in selection) selection - b.id else selection + b.id }
    // v1.1: one stable instance, so a recomposition of the screen does not invalidate every visible card.
    val cardActions = remember(actions, section) { CardActions( // keyed by section: `selection` is remember(section)
        open = { b -> if (b.inTrash) bookMenu = b else actions.open(b) },
        menu = { bookMenu = it },
        select = { toggleSel(it) },
        favorite = { b -> scope.launch(kotlinx.coroutines.Dispatchers.IO) { app.repo.setFlag(b.id, "favorite", !b.favorite) } }, // v1.1: write + library reload off the main thread
        toRead = { b -> scope.launch(kotlinx.coroutines.Dispatchers.IO) { app.repo.setFlag(b.id, "to_read", !b.toRead) } }, // v1.1: write + library reload off the main thread
        haveRead = { b ->
            val next = !b.haveRead
            scope.launch(kotlinx.coroutines.Dispatchers.IO) { app.repo.setFlag(b.id, "have_read", next) }
            if (next) CelebrationsEngine.celebrateBookFinished(ctx, b.title, b.id)
        }, // v2.0: celebrate when a story/book is marked completed!
        collections = { collectionsFor = listOf(it) },
    ) }

    BackHandler {
        when {
            selecting -> selection = emptySet()
            searching -> { searching = false; query = "" }
            drawer.isOpen -> scope.launch { drawer.close() }
            group != null -> group = null
            !settings.doubleBackExit -> scope.launch { drawer.open() }
            System.currentTimeMillis() - lastBack < 2000 -> (ctx as? android.app.Activity)?.finish()
            else -> { lastBack = System.currentTimeMillis(); Toast.makeText(ctx, R.string.press_back_again, Toast.LENGTH_SHORT).show() }
        }
    }

    // [integrator] #144 tablets / landscape ≥ 600dp: sections stay visible beside the books (two panes)
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val wide = AdaptiveLayout.kind(cfg.screenWidthDp, cfg.screenHeightDp, false) == LayoutKind.TWO_PANE
    LibraryFrame(
        wide = wide,
        drawerState = drawer,
        drawerContent = {
            LibraryDrawer(section, permanent = wide, onSelect = ::goSection,
                onSettings = { scope.launch { drawer.close() }; actions.openSettings() },
                onSupport = { scope.launch { drawer.close() }; actions.support() },
                onFeedback = { scope.launch { drawer.close() }; actions.feedback() })
        },
    ) {
        val density = LocalDensity.current
        var topPad by remember { mutableStateOf(96.dp) }
        val c = Glass.colors
        val pad = PaddingValues(start = 8.dp, end = 8.dp, top = topPad + 8.dp, bottom = 32.dp)
        GlassBackdrop {
            Box(Modifier.fillMaxSize().glassSource()) {
                when {
                    searching && EasterEggs.isSearchTrigger(query) -> SearchEasterEgg(pad) // [track-e] #151
                    section == Section.QUOTES -> QuotesSection(query, pad, actions.openAnnotation)
                    section == Section.DICTIONARY -> DictionarySection(query, pad)
                    section.grouped && group == null && !searching -> GroupsSection(section, inSection, bookCols, colNames, collections, unknown, pad, sort) { group = it }
                    books.none { !it.inTrash } && section != Section.TRASH -> EmptyLibrary(actions, app.library.hasAllFilesAccess(), pad)
                    visible.isEmpty() -> EmptyState(section, pad, filters.isNotEmpty() || query.isNotBlank())
                    else -> BookList(visible, view, section, pad, cardActions, selection, selecting, bookCols,
                        header = if (!searching && !selecting && group == null && (section == Section.READING_NOW || section == Section.BOOKS))
                            ({ LibraryHighlightsHeader(books) { actions.open(it) } }) else null, // [integrator] §7 surprises
                        swipe = when (section) {
                            Section.READING_NOW -> { b -> app.repo.clearRecent(listOf(b.id)) }
                            Section.FAVORITES -> { b -> app.repo.setFlag(b.id, "favorite", false) }
                            Section.TO_READ -> { b -> app.repo.setFlag(b.id, "to_read", false) }
                            Section.HAVE_READ -> { b -> app.repo.setFlag(b.id, "have_read", false) }
                            else -> null
                        })
                }
            }

            // ------------------------------------------------------------------------------ toolbar
            GlassToolbar(Modifier.align(Alignment.TopCenter).onSizeChanged { topPad = with(density) { it.height.toDp() } }) {
                if (selecting) SelectionBar(selection, visible, section, onClear = { selection = emptySet() }, onAll = { selection = visible.map { it.id }.toSet() },
                    onCollections = { collectionsFor = books.filter { it.id in selection } }, onShare = { actions.shareFiles(books.filter { it.id in selection }) })
                else GlassToolbarRow(
                    navigation = {
                        if (group != null || searching) GlassBarIcon(onClick = { if (searching) { searching = false; query = "" } else group = null }, contentDescription = stringResource(R.string.back)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = c.text)
                        } else if (!wide) GlassBarIcon(onClick = { scope.launch { drawer.open() } }, contentDescription = stringResource(R.string.menu)) { Icon(Icons.Default.Menu, null, tint = c.text) }
                    },
                    title = {
                        if (searching) GlassSearchField(query, { query = it }, stringResource(R.string.search_library), Modifier.fillMaxWidth(), autoFocus = true)
                        else Text(group?.let { groupTitle(section, it) } ?: stringResource(sectionLabel(section)), maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.text)
                    },
                    actions = {
                        if (scanning) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = c.textSecondary, strokeWidth = 2.dp)
                        }
                        if (!searching) {
                            GlassBarIcon(onClick = { ctx.startActivity(SutoorV2Activity.intent(ctx, 0)) }, contentDescription = "مختبر سطور v2.0") {
                                Icon(Icons.Default.AutoAwesome, null, tint = c.accent)
                            }
                            GlassBarIcon(onClick = { searching = true }, contentDescription = stringResource(R.string.search)) { Icon(Icons.Default.Search, null, tint = c.text) }
                        }
                        Box {
                            GlassBarIcon(onClick = { menu = true }, contentDescription = stringResource(R.string.more)) { Icon(Icons.Default.MoreVert, null, tint = c.text) }
                            GlassMenu(menu, { menu = false }) {
                                val bookList = !section.grouped || group != null
                                GlassMenuItem(stringResource(R.string.m_start_scan), { menu = false; actions.rescan() })
                                GlassMenuItem(stringResource(R.string.open_file), { menu = false; actions.pickFile() })
                                GlassMenuItem(stringResource(R.string.add_folder), { menu = false; actions.pickFolder() })
                                if (!app.library.hasAllFilesAccess()) GlassMenuItem(stringResource(R.string.scan_device), { menu = false; actions.grantAll() })
                                if (section == Section.READING_NOW && inSection.isNotEmpty()) GlassMenuItem(stringResource(R.string.m_clear_list), { menu = false; app.repo.clearRecent(inSection.map { it.id }) })
                                if (section == Section.COLLECTIONS && group == null) GlassMenuItem(stringResource(R.string.new_collection), { menu = false; dialog = "new_collection" })
                                if (section == Section.TRASH && inSection.isNotEmpty()) GlassMenuItem(stringResource(R.string.m_empty_trash), { menu = false; dialog = "empty_trash" })
                                if (bookList && section != Section.QUOTES && section != Section.DICTIONARY) {
                                    GlassMenuItem(stringResource(R.string.m_sort), { menu = false; dialog = "sort" })
                                    GlassMenuItem(stringResource(R.string.m_view), { menu = false; dialog = "view" })
                                    GlassMenuItem(stringResource(R.string.m_filter), { menu = false; dialog = "filter" }, checked = filters.isNotEmpty())
                                    if (visible.isNotEmpty()) GlassMenuItem(stringResource(R.string.m_select_all), { menu = false; selection = visible.map { it.id }.toSet() })
                                } else if (section.grouped) GlassMenuItem(stringResource(R.string.m_sort), { menu = false; dialog = "sort" })
                                GlassMenuItem(stringResource(R.string.m_share_app), { menu = false; TextActions.share(ctx, ctx.getString(R.string.share_app_text)) })
                                GlassMenuItem(stringResource(R.string.settings), { menu = false; actions.openSettings() })
                            }
                        }
                    },
                )
                // v1.1 (Omar recording 2026-12-14): the indeterminate amber line under the title bar (shown on every resume
                // scan) read as a broken partial underline; scanning is now a small spinner beside the actions.
            }
        }
    }

    // ------------------------------------------------------------------------------ dialogs & sheets
    bookMenu?.let { b0 ->
        val b = books.firstOrNull { it.id == b0.id } ?: b0
        BookActionsSheet(b, section, onDismiss = { bookMenu = null }, actions = actions,
            onCollections = { bookMenu = null; collectionsFor = listOf(b) })
    }
    collectionsFor?.let { list -> CollectionsDialog(list) { collectionsFor = null } }
    when (dialog) {
        "sort" -> SortDialog(section, sort, onDismiss = { dialog = null }) { app.prefs.setSortFor(section.name, it.encode()) }
        "view" -> ChoiceDialog(stringResource(R.string.m_view), ViewMode.entries.map { it.name to viewLabel(it) }, view.name, { dialog = null }) { app.prefs.setApp(settings.copy(view = it)) }
        "filter" -> FilterDialog(filters, { dialog = null }) { app.prefs.setFilters(it.map { f -> f.name }.toSet()) }
        "empty_trash" -> EmptyTrashDialog(onDismiss = { dialog = null }) { withFiles ->
            dialog = null
            val trashed = books.filter { it.inTrash }
            scope.launch { if (withFiles) trashed.forEach { app.library.deleteFile(it) } else app.repo.emptyTrash() }
        }
        "new_collection" -> TextInputDialog(stringResource(R.string.new_collection), "", { dialog = null }) { if (it.isNotBlank()) app.repo.createCollection(it) }
    }
}

@Composable
private fun viewLabel(v: ViewMode) = stringResource(when (v) { ViewMode.FULL -> R.string.view_full; ViewMode.BRIEF -> R.string.view_brief; ViewMode.THUMBNAILS -> R.string.view_thumbs; ViewMode.GRID -> R.string.view_grid })

@Composable
private fun groupTitle(section: Section, key: String): String = when (section) {
    Section.LANGUAGES -> languageName(key)
    Section.FOLDERS -> key.substringAfterLast('/').ifBlank { key }
    else -> key
}

fun languageName(code: String): String = runCatching { Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).ifBlank { code } }.getOrDefault(code)

// ---------------------------------------------------------------------------------- drawer
@Composable
fun LibraryDrawer(current: Section, permanent: Boolean = false, onSelect: (Section) -> Unit, onSettings: () -> Unit, onSupport: () -> Unit, onFeedback: () -> Unit) {
    val c = Glass.colors
    // v1.1 tablets (two panes): a calm permanent side list (narrower, no floating shadow, hairline edge) instead of the
    // phone's modal drawer sheet pinned open.
    val width = if (permanent) 264.dp else 300.dp
    val fill = if (c.flat) (if (c.dark) ReadEra.PageBg else c.meshBase) else c.meshBase.copy(alpha = 0.94f)
    val body: @Composable ColumnScope.() -> Unit = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Emoji3D(E3.Books, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(stringResource(R.string.app_name), style = Glass.type.title3, color = c.text)
                Text(stringResource(R.string.drawer_subtitle), style = Glass.type.caption, color = c.textSecondary)
            }
        }
        HorizontalDivider(color = c.separator)
        drawerEntries.forEach { e -> DrawerRow(e.icon, stringResource(e.label), e.section == current) { onSelect(e.section) } }
        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = c.separator)
        val drawerCtx = LocalContext.current
        DrawerRow(Icons.Default.AutoAwesome, "مختبر سطور v2.0 ✨", false) { drawerCtx.startActivity(SutoorV2Activity.intent(drawerCtx, 0)) }
        DrawerRow(Icons.Default.CloudSync, "جوجل والرسائل المشفّرة 🔐", false) { drawerCtx.startActivity(SutoorV2Activity.intent(drawerCtx, 1)) }
        DrawerRow(Icons.Default.Shield, "الدرع الأمني 🛡️", false) { drawerCtx.startActivity(SutoorV2Activity.intent(drawerCtx, 2)) }
        DrawerRow(Icons.Default.Settings, stringResource(R.string.settings), false, onSettings)
        DrawerRow(Icons.Outlined.FavoriteBorder, stringResource(R.string.support_reader), false, onSupport)
        DrawerRow(Icons.Outlined.Email, stringResource(R.string.send_feedback), false, onFeedback)
        Spacer(Modifier.height(12.dp))
    }
    if (permanent) {
        PermanentDrawerSheet(modifier = Modifier.width(width), drawerContainerColor = Color.Transparent, drawerShape = RoundedCornerShape(0.dp), windowInsets = WindowInsets(0), drawerTonalElevation = 0.dp) {
            Column(Modifier.fillMaxSize().background(fill)
                .drawBehind { drawLine(c.separator, androidx.compose.ui.geometry.Offset(if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) 0f else size.width, 0f), androidx.compose.ui.geometry.Offset(if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) 0f else size.width, size.height), 1.dp.toPx()) }
                .verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding(), content = body)
        }
    } else {
        ModalDrawerSheet(drawerContainerColor = Color.Transparent, drawerShape = RoundedCornerShape(0.dp), windowInsets = WindowInsets(0), drawerTonalElevation = 0.dp) {
            Column(Modifier.fillMaxHeight().width(width)
                .glass(RoundedCornerShape(topEnd = 0.dp), tint = fill, elevation = 16.dp)
                .verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding(), content = body)
        }
    }
}

@Composable
private fun DrawerRow(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val c = Glass.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) c.accent.copy(alpha = 0.16f) else Color.Transparent).clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (selected) c.accent else c.text.copy(alpha = 0.72f), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(22.dp))
        Text(label, style = Glass.type.body, color = if (selected) c.accent else c.text, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

// ---------------------------------------------------------------------------------- multi-select bar
@Composable
private fun SelectionBar(selection: Set<Long>, visible: List<Book>, section: Section, onClear: () -> Unit, onAll: () -> Unit, onCollections: () -> Unit, onShare: () -> Unit) {
    val app = LocalContext.current.app
    val c = Glass.colors
    var more by remember { mutableStateOf(false) }
    val ids = selection.toList()
    GlassToolbarRow(
        navigation = { GlassBarIcon(onClick = onClear, contentDescription = stringResource(R.string.cancel)) { Icon(Icons.Default.Close, null, tint = c.text) } },
        title = { Text(androidx.compose.ui.res.pluralStringResource(R.plurals.c_selected, selection.size, selection.size) /* [track-c] plural */, color = c.text) },
        actions = {
            if (section == Section.TRASH) {
                GlassBarIcon(onClick = { app.repo.restore(ids); onClear() }, contentDescription = stringResource(R.string.restore)) { Icon(Icons.Default.RestoreFromTrash, null, tint = c.text) }
            } else {
                GlassBarIcon(onClick = onCollections, contentDescription = stringResource(R.string.sec_collections)) { Icon(Icons.Outlined.CollectionsBookmark, null, tint = c.text) }
                GlassBarIcon(onClick = onShare, contentDescription = stringResource(R.string.share)) { Icon(Icons.Default.Share, null, tint = c.text) }
                GlassBarIcon(onClick = { app.repo.trash(ids); onClear() }, contentDescription = stringResource(R.string.move_to_trash)) { Icon(Icons.Outlined.DeleteOutline, null, tint = c.text) }
            }
            Box {
                GlassBarIcon(onClick = { more = true }, contentDescription = stringResource(R.string.more)) { Icon(Icons.Default.MoreVert, null, tint = c.text) }
                GlassMenu(more, { more = false }) {
                    GlassMenuItem(stringResource(R.string.m_select_all), { more = false; onAll() })
                    if (section != Section.TRASH) {
                        GlassMenuItem(stringResource(R.string.add_to_favorites), { more = false; ids.forEach { app.repo.setFlag(it, "favorite", true) }; onClear() })
                        GlassMenuItem(stringResource(R.string.add_to_to_read), { more = false; ids.forEach { app.repo.setFlag(it, "to_read", true) }; onClear() })
                        GlassMenuItem(stringResource(R.string.add_to_have_read), { more = false; ids.forEach { app.repo.setFlag(it, "have_read", true) }; onClear() })
                        if (section == Section.READING_NOW) GlassMenuItem(stringResource(R.string.remove_from_list), { more = false; app.repo.clearRecent(ids); onClear() })
                    } else GlassMenuItem(stringResource(R.string.delete_cards), { more = false; ids.forEach { app.repo.remove(it) }; onClear() })
                }
            }
        },
    )
}

// ---------------------------------------------------------------------------------- lists
@Composable
private fun BookList(list: List<Book>, view: ViewMode, section: Section, pad: PaddingValues, a: CardActions, selection: Set<Long>, selecting: Boolean, cols: Map<Long, Set<Long>>, header: (@Composable () -> Unit)? = null, swipe: ((Book) -> Unit)?) {
    val widthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    if (view == ViewMode.GRID) {
        // v1.1 (Omar recording 2026-12-14): compact covers on tablets (more, smaller columns), same on phones
        LazyVerticalGrid(GridCells.Adaptive(LibraryLayout.gridCoverMinDp(widthDp).dp), contentPadding = pad, horizontalArrangement = Arrangement.spacedBy(LibraryLayout.GUTTER_DP.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (header != null) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { header() } // [integrator]
            items(list, key = { it.id }, contentType = { "book" }) { b -> BookCardGrid(b, a, b.id in selection, selecting) }
        }
        return
    }
    val listCols = LibraryLayout.listColumns(widthDp, view == ViewMode.FULL)
    if (listCols > 1) { // v1.1 tablets: list cards in columns instead of one stretched full-width card per row
        LazyVerticalGrid(GridCells.Fixed(listCols), contentPadding = pad, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (section == Section.DOWNLOADS) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { DownloadsWarning() }
            if (header != null) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { header() }
            items(list, key = { it.id }, contentType = { "book" }) { b ->
                SwipeAside(enabled = swipe != null && !selecting, onSwiped = { swipe?.invoke(b) }) {
                    when (view) {
                        ViewMode.FULL -> BookCardFull(b, a, b.id in selection, selecting, inCollection = !cols[b.id].isNullOrEmpty())
                        ViewMode.BRIEF -> BookCardBrief(b, a, b.id in selection, selecting)
                        else -> BookCardThumb(b, a, b.id in selection, selecting)
                    }
                }
            }
        }
        return
    }
    LazyColumn(contentPadding = pad, verticalArrangement = Arrangement.spacedBy(if (view == ViewMode.FULL) 8.dp else 5.dp)) {
        if (section == Section.DOWNLOADS) item { DownloadsWarning() }
        if (header != null) item { header() } // [integrator]
        items(list, key = { it.id }, contentType = { "book" }) { b ->
            SwipeAside(enabled = swipe != null && !selecting, onSwiped = { swipe?.invoke(b) }) {
                when (view) {
                    ViewMode.FULL -> BookCardFull(b, a, b.id in selection, selecting, inCollection = !cols[b.id].isNullOrEmpty())
                    ViewMode.BRIEF -> BookCardBrief(b, a, b.id in selection, selecting)
                    else -> BookCardThumb(b, a, b.id in selection, selecting)
                }
            }
        }
    }
}

/** "To remove one book from the list, swipe the book aside" (ReadEra). */
@Composable
private fun SwipeAside(enabled: Boolean, onSwiped: () -> Unit, content: @Composable () -> Unit) {
    if (!enabled) { content(); return }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var width by remember { mutableStateOf(1) }
    Box(Modifier.onSizeChanged { width = it.width }.pointerInput(Unit) {
        detectHorizontalDragGestures(
            onDragEnd = {
                scope.launch {
                    if (abs(offset.value) > width * 0.4f) { offset.animateTo(if (offset.value > 0) width.toFloat() else -width.toFloat()); onSwiped(); offset.snapTo(0f) }
                    else offset.animateTo(0f)
                }
            },
            onHorizontalDrag = { ch, d -> ch.consume(); scope.launch { offset.snapTo(offset.value + d) } },
        )
    }.graphicsLayer { translationX = offset.value; alpha = 1f - (abs(offset.value) / width).coerceIn(0f, 0.7f) }) { content() }
}

@Composable
private fun DownloadsWarning() {
    val c = Glass.colors
    GlassCard(Modifier.fillMaxWidth(), elevation = 2.dp, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Info, null, tint = c.accent)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(stringResource(R.string.downloads_warn_title), style = Glass.type.headline, color = c.text)
                Text(stringResource(R.string.downloads_warn_body), style = Glass.type.footnote, color = c.textSecondary)
            }
        }
    }
}

@Composable
private fun GroupsSection(section: Section, books: List<Book>, cols: Map<Long, Set<Long>>, names: Map<Long, String>, collections: List<Collection>, unknown: String, pad: PaddingValues, sort: SortSpec, onOpen: (String) -> Unit) {
    val app = LocalContext.current.app
    val c = Glass.colors
    val groups = remember(books, cols, names, section) { LibraryModel.groups(books, section, unknown, cols, names) }
    var keys = LibraryModel.sortGroups(groups.keys, section, sort.key == SortKey.LASTNAME)
    if (!sort.ascending) keys = keys.reversed()
    var rename by remember { mutableStateOf<Collection?>(null) }
    if (section == Section.COLLECTIONS) keys = (keys + collections.map { it.name }.filter { it !in groups.keys }).distinct()
    LazyColumn(contentPadding = pad, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (keys.isEmpty()) item { EmptyState(section, PaddingValues(top = 60.dp), false) }
        items(keys, key = { it }, contentType = { "group" }) { k ->
            val n = groups[k]?.size ?: 0
            val col = if (section == Section.COLLECTIONS) collections.firstOrNull { it.name == k } else null
            GlassCard(Modifier.fillMaxWidth(), onClick = { onOpen(k) }, elevation = 2.dp, shape = RoundedCornerShape(12.dp), padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(drawerEntries.first { it.section == section }.icon, null, tint = c.text.copy(alpha = 0.7f))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(groupTitle(section, k), style = Glass.type.headline, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (section == Section.FOLDERS) Text(k, style = Glass.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("$n", style = Glass.type.footnote, color = c.textSecondary)
                    if (col != null) {
                        var m by remember { mutableStateOf(false) }
                        Box {
                            GlassBarIcon(onClick = { m = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more), tint = c.text.copy(alpha = 0.7f)) }
                            GlassMenu(m, { m = false }) {
                                GlassMenuItem(stringResource(R.string.rename), { m = false; rename = col })
                                GlassMenuItem(stringResource(R.string.clean_collection), { m = false; app.repo.cleanCollection(col.id) })
                                GlassMenuItem(stringResource(R.string.delete), { m = false; app.repo.deleteCollection(col.id) })
                            }
                        }
                    }
                }
            }
        }
    }
    rename?.let { col -> TextInputDialog(stringResource(R.string.rename), col.name, { rename = null }) { if (it.isNotBlank()) app.repo.renameCollection(col.id, it) } }
}

@Composable
private fun EmptyState(section: Section, pad: PaddingValues, filtered: Boolean) {
    val c = Glass.colors
    val text = if (filtered) R.string.nothing_found else when (section) {
        Section.READING_NOW -> R.string.empty_reading_now
        Section.FAVORITES, Section.TO_READ, Section.HAVE_READ -> R.string.empty_list
        Section.AUTHORS -> R.string.empty_authors
        Section.SERIES -> R.string.empty_series
        Section.COLLECTIONS -> R.string.empty_collections
        Section.QUOTES -> R.string.empty_quotes
        Section.DICTIONARY -> R.string.empty_dictionary
        Section.DOWNLOADS -> R.string.empty_downloads
        Section.TRASH -> R.string.empty_trash
        else -> R.string.empty_books
    }
    Column(Modifier.fillMaxSize().padding(pad).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        IllustratedEmptyBadge(emptyArtFor(section, filtered), sizeDp = 148)
        Spacer(Modifier.height(14.dp))
        Text(stringResource(text), style = Glass.type.callout, color = c.textSecondary, textAlign = TextAlign.Center)
    }
}

@Composable
private fun EmptyLibrary(actions: LibraryActions, hasAll: Boolean, pad: PaddingValues) {
    val c = Glass.colors
    Column(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        IllustratedEmptyBadge(R.drawable.art_empty_library, sizeDp = 144)
        Spacer(Modifier.height(14.dp))
        GlassCard(Modifier.fillMaxWidth(), elevation = 8.dp, padding = PaddingValues(20.dp)) {
            Text(stringResource(R.string.welcome_title), style = Glass.type.title3, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.empty_books), style = Glass.type.callout, textAlign = TextAlign.Center, color = c.textSecondary, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            if (!hasAll) { GlassButton(onClick = actions.grantAll, modifier = Modifier.fillMaxWidth(), prominent = true) { Text(stringResource(R.string.fr_find_all)) }; Spacer(Modifier.height(8.dp)) }
            GlassButton(onClick = actions.pickFolder, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.add_folder)) }
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { GlassTextAction(stringResource(R.string.open_file), actions.pickFile) }
            Text(stringResource(R.string.formats_line), style = Glass.type.caption, textAlign = TextAlign.Center, color = c.textTertiary, modifier = Modifier.fillMaxWidth())
        }
    }
}

// ---------------------------------------------------------------------------------- Quotes & Dictionary sections (free in Sutoor)
@Composable
private fun QuotesSection(query: String, pad: PaddingValues, open: (Annotation) -> Unit) {
    val app = LocalContext.current.app
    val ctx = LocalContext.current
    val changes by app.repo.changes.collectAsState()
    val books by app.repo.books.collectAsState()
    var byBook by rememberSaveable { mutableStateOf(0) }
    val all by rememberIo(emptyList<Annotation>(), changes) { app.repo.allAnnotations().filter { it.kind != AnnKind.BOOKMARK } } // v1.1: off the main thread
    val list = remember(all, query) { all.filter { query.isBlank() || ArabicText.contains(it.text, query) || ArabicText.contains(it.note, query) } } // [track-c] #57
    val titles = remember(books) { books.associate { it.id to it } }
    val c = Glass.colors
    LazyColumn(contentPadding = pad, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { GlassSegmented(listOf(stringResource(R.string.q_all), stringResource(R.string.q_in_books)), byBook, { byBook = it }, Modifier.padding(4.dp)) }
        if (list.isEmpty()) item { EmptyState(Section.QUOTES, PaddingValues(top = 40.dp), query.isNotBlank()) }
        val shown = if (byBook == 1) list.sortedWith(compareBy({ titles[it.bookId]?.title ?: "" }, { it.progression })) else list
        var lastBook = -1L
        shown.forEach { a ->
            if (byBook == 1 && a.bookId != lastBook) {
                lastBook = a.bookId
                item(key = "h${a.bookId}") { Text(titles[a.bookId]?.title ?: "—", style = Glass.type.headline, color = c.accent, modifier = Modifier.padding(start = 8.dp, top = 10.dp)) }
            }
            item(key = a.id) {
                val b = titles[a.bookId]
                QuoteCard(a, if (byBook == 1) null else b?.title, onClick = { open(a) },
                    onShare = { TextActions.share(ctx, TextActions.quoteText(a.text.orEmpty(), b?.title ?: "", b?.author, a.note)) },
                    onCopy = { TextActions.copy(ctx, a.text.orEmpty()) }, onDelete = { app.repo.deleteAnnotation(a.id) })
            }
        }
    }
}

@Composable
fun QuoteCard(a: Annotation, subtitle: String?, onClick: () -> Unit, onShare: () -> Unit, onCopy: () -> Unit, onDelete: () -> Unit, onEdit: (() -> Unit)? = null) {
    val c = Glass.colors
    var m by remember { mutableStateOf(false) }
    GlassCard(Modifier.fillMaxWidth(), onClick = onClick, elevation = 2.dp, shape = RoundedCornerShape(12.dp), padding = PaddingValues(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 2.dp)) {
        Row {
            Box(Modifier.padding(top = 4.dp).width(4.dp).height(36.dp).clip(RoundedCornerShape(50)).background(Color(a.color)))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                subtitle?.let { Text(it, style = Glass.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Text(a.text?.trim().orEmpty(), style = Glass.type.body, color = c.text, maxLines = 8, overflow = TextOverflow.Ellipsis)
                a.note?.takeIf { it.isNotBlank() }?.let { Text(it, style = Glass.type.subhead.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic), color = c.textSecondary) }
                Text(listOfNotNull(a.chapter?.takeIf { it.isNotBlank() }, "${(a.progression * 100).toInt()}%").joinToString(" · "), style = Glass.type.caption, color = c.textTertiary)
            }
            Box {
                GlassBarIcon(onClick = { m = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more), tint = c.text.copy(alpha = 0.7f)) }
                GlassMenu(m, { m = false }) {
                    GlassMenuItem(stringResource(R.string.copy), { m = false; onCopy() })
                    GlassMenuItem(stringResource(R.string.share), { m = false; onShare() })
                    onEdit?.let { e -> GlassMenuItem(stringResource(R.string.edit), { m = false; e() }) }
                    GlassMenuItem(stringResource(R.string.delete), { m = false; onDelete() })
                }
            }
        }
    }
}

@Composable
private fun DictionarySection(query: String, pad: PaddingValues) {
    val app = LocalContext.current.app
    val ctx = LocalContext.current
    val changes by app.repo.changes.collectAsState()
    val allWords by rememberIo(emptyList<app.sutoor.reader.data.DictWord>(), changes) { app.repo.words() } // v1.1: off the main thread
    val words = remember(allWords, query) { allWords.filter { query.isBlank() || ArabicText.contains(it.word, query) } } // [track-c] #57
    val c = Glass.colors
    LazyColumn(contentPadding = pad, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (words.isEmpty()) item { EmptyState(Section.DICTIONARY, PaddingValues(top = 60.dp), query.isNotBlank()) }
        items(words, key = { it.id }) { w ->
            var m by remember { mutableStateOf(false) }
            GlassCard(Modifier.fillMaxWidth(), onClick = { TextActions.dictionary(ctx, w.word, w.bookId, w.context) }, elevation = 2.dp, shape = RoundedCornerShape(12.dp), padding = PaddingValues(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(w.word, style = Glass.type.headline, color = c.text)
                        w.context?.takeIf { it.isNotBlank() }?.let { Text(it, style = Glass.type.footnote, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                    Box {
                        GlassBarIcon(onClick = { m = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more), tint = c.text.copy(alpha = 0.7f)) }
                        GlassMenu(m, { m = false }) {
                            GlassMenuItem(stringResource(R.string.translate), { m = false; TextActions.translate(ctx, w.word) })
                            GlassMenuItem(stringResource(R.string.web_search), { m = false; TextActions.webSearch(ctx, w.word) })
                            GlassMenuItem(stringResource(R.string.copy), { m = false; TextActions.copy(ctx, w.word) })
                            GlassMenuItem(stringResource(R.string.share), { m = false; TextActions.share(ctx, w.word) })
                            GlassMenuItem(stringResource(R.string.delete), { m = false; app.repo.deleteWord(w.id) })
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------- per-book actions (ReadEra ⋮ menu)
@Composable
fun BookActionsSheet(b: Book, section: Section, onDismiss: () -> Unit, actions: LibraryActions, onCollections: () -> Unit) {
    val app = LocalContext.current.app
    val c = Glass.colors
    GlassSheet(onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(b, Modifier.width(44.dp).height(64.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(b.title, style = Glass.type.headline, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${b.format.label}, ${LibraryModel.humanSize(b.size)}", style = Glass.type.caption, color = c.textSecondary)
                }
            }
            HorizontalDivider(color = c.separator)
            @Composable fun row(icon: ImageVector, label: Int, on: Boolean = false, f: () -> Unit) = SheetRow(icon, stringResource(label), on) { f() }
            if (b.inTrash) {
                row(Icons.Default.RestoreFromTrash, R.string.restore) { app.repo.restore(listOf(b.id)); onDismiss() }
                row(Icons.Outlined.DeleteForever, R.string.delete_card) { app.repo.remove(b.id); onDismiss() }
                row(Icons.Default.DeleteForever, R.string.delete_file) { onDismiss(); actions.fileOp(b, FileOp.DELETE) }
                return@Column
            }
            if (b.format in BookFormat.readable) row(Icons.AutoMirrored.Filled.MenuBook, if (b.progression > 0) R.string.continue_reading else R.string.read) { onDismiss(); actions.open(b) }
            row(if (b.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder, if (b.favorite) R.string.remove_from_favorites else R.string.add_to_favorites, b.favorite) { app.repo.setFlag(b.id, "favorite", !b.favorite) }
            row(Icons.Outlined.Schedule, if (b.toRead) R.string.remove_from_to_read else R.string.add_to_to_read, b.toRead) { app.repo.setFlag(b.id, "to_read", !b.toRead) }
            row(Icons.Default.DoneAll, if (b.haveRead) R.string.remove_from_have_read else R.string.add_to_have_read, b.haveRead) { app.repo.setFlag(b.id, "have_read", !b.haveRead) }
            row(Icons.Outlined.CollectionsBookmark, R.string.sec_collections) { onCollections() }
            if (section == Section.READING_NOW) row(Icons.Default.PlaylistRemove, R.string.remove_from_list) { app.repo.clearRecent(listOf(b.id)); onDismiss() }
            row(Icons.Outlined.Info, R.string.about_document) { onDismiss(); actions.openAbout(b) }
            row(Icons.Default.Share, R.string.share_file) { onDismiss(); actions.shareFiles(listOf(b)) }
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = c.separator)
            row(Icons.Default.DriveFileMove, R.string.move_file) { onDismiss(); actions.fileOp(b, FileOp.MOVE) }
            row(Icons.Default.FileCopy, R.string.copy_file) { onDismiss(); actions.fileOp(b, FileOp.COPY) }
            row(Icons.Default.DriveFileRenameOutline, R.string.rename_file) { onDismiss(); actions.fileOp(b, FileOp.RENAME) }
            row(Icons.Default.FolderOff, R.string.exclude_folder) { app.library.excludeFolderOf(b); onDismiss() }
            row(Icons.Outlined.DeleteOutline, R.string.move_to_trash) { app.repo.trash(listOf(b.id)); onDismiss() }
        }
    }
}

@Composable
fun SheetRow(icon: ImageVector, label: String, on: Boolean = false, onClick: () -> Unit) {
    val c = Glass.colors
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (on) c.accent else c.text.copy(alpha = 0.75f))
        Spacer(Modifier.width(18.dp))
        Text(label, style = Glass.type.body, color = c.text)
    }
}

// ---------------------------------------------------------------------------------- dialogs
@Composable
fun CollectionsDialog(books: List<Book>, onDismiss: () -> Unit) {
    val app = LocalContext.current.app
    val collections by app.repo.collections.collectAsState()
    val c = Glass.colors
    var tick by remember { mutableStateOf(0) }
    var newName by remember { mutableStateOf("") }
    val single = books.singleOrNull()
    val inside by rememberIo(emptySet<Long>(), tick, collections, single?.id) { single?.let { app.repo.collectionsOf(it.id) } ?: emptySet() } // v1.1: off the main thread
    GlassDialog(onDismiss = onDismiss, title = stringResource(R.string.sec_collections), confirm = { GlassTextAction(stringResource(R.string.done), onDismiss) }) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            collections.forEach { col ->
                val on = col.id in inside
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                    books.forEach { app.repo.setInCollection(it.id, col.id, if (single != null) !on else true) }; tick++
                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, null, colors = CheckboxDefaults.colors(checkedColor = c.accent))
                    Spacer(Modifier.width(8.dp))
                    Text(col.name, style = Glass.type.body, color = c.text, modifier = Modifier.weight(1f))
                    Text("${col.count}", style = Glass.type.caption, color = c.textSecondary)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newName, { newName = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text(stringResource(R.string.new_collection)) }, shape = RoundedCornerShape(14.dp))
                GlassBarIcon(onClick = {
                    if (newName.isNotBlank()) { val id = app.repo.createCollection(newName); if (id > 0) books.forEach { app.repo.setInCollection(it.id, id, true) }; newName = ""; tick++ }
                }, contentDescription = stringResource(R.string.add)) { Icon(Icons.Default.Add, null, tint = c.accent) }
            }
        }
    }
}

@Composable
private fun SortDialog(section: Section, current: SortSpec, onDismiss: () -> Unit, onSet: (SortSpec) -> Unit) {
    var key by remember { mutableStateOf(current.key) }
    var asc by remember { mutableStateOf(current.ascending) }
    val labels = mapOf(
        SortKey.FIRSTNAME to R.string.sort_firstname, SortKey.LASTNAME to R.string.sort_lastname, SortKey.NAME to R.string.sort_name,
        SortKey.FILE_NAME to R.string.sort_file_name, SortKey.FORMAT to R.string.sort_format, SortKey.SIZE to R.string.sort_size,
        SortKey.MODIFIED to R.string.sort_modified, SortKey.ADDED to R.string.sort_added, SortKey.DATE_READ to R.string.sort_date_read, SortKey.DELETED to R.string.sort_deleted,
    )
    GlassDialog(onDismiss = onDismiss, title = stringResource(R.string.m_sort),
        confirm = { GlassTextAction(stringResource(R.string.done), { onSet(SortSpec(key, asc)); onDismiss() }) },
        dismiss = { GlassTextAction(stringResource(R.string.cancel), onDismiss, Glass.colors.textSecondary) }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            LibraryModel.sortKeysFor(section).forEach { k -> RadioRow(stringResource(labels.getValue(k)), k == key) { key = k } }
            Spacer(Modifier.height(8.dp))
            GlassSegmented(listOf(stringResource(R.string.ascending), stringResource(R.string.descending)), if (asc) 0 else 1, { asc = it == 0 })
        }
    }
}

@Composable
fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = Glass.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { // v1.1: 48 dp target
        RadioButton(selected, onClick, colors = RadioButtonDefaults.colors(selectedColor = c.accent, unselectedColor = c.textSecondary))
        Text(label, style = Glass.type.body, color = c.text)
    }
}

@Composable
fun ChoiceDialog(title: String, options: List<Pair<String, String>>, current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    GlassDialog(onDismiss = onDismiss, title = title, confirm = { GlassTextAction(stringResource(R.string.cancel), onDismiss, Glass.colors.textSecondary) }) {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            options.forEach { (k, l) -> RadioRow(l, k == current) { onPick(k); onDismiss() } }
        }
    }
}

@Composable
private fun FilterDialog(current: Set<LibFilter>, onDismiss: () -> Unit, onSet: (Set<LibFilter>) -> Unit) {
    var sel by remember { mutableStateOf(current) }
    val c = Glass.colors
    val labels = mapOf(LibFilter.NO_AUTHOR to R.string.f_no_author, LibFilter.NO_SERIES to R.string.f_no_series, LibFilter.NO_COLLECTION to R.string.f_no_collection, LibFilter.UNREAD to R.string.f_unread)
    GlassDialog(onDismiss = onDismiss, title = stringResource(R.string.m_filter),
        confirm = { GlassTextAction(stringResource(R.string.done), { onSet(sel); onDismiss() }) },
        dismiss = { GlassTextAction(stringResource(R.string.clear), { onSet(emptySet()); onDismiss() }, c.textSecondary) }) {
        Column {
            LibFilter.entries.forEach { f ->
                Row(Modifier.fillMaxWidth().clickable { sel = if (f in sel) sel - f else sel + f }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(f in sel, null, colors = CheckboxDefaults.colors(checkedColor = c.accent))
                    Spacer(Modifier.width(8.dp)); Text(stringResource(labels.getValue(f)), style = Glass.type.body, color = c.text)
                }
            }
        }
    }
}

@Composable
private fun EmptyTrashDialog(onDismiss: () -> Unit, onConfirm: (Boolean) -> Unit) {
    var files by remember { mutableStateOf(false) }
    GlassDialog(onDismiss = onDismiss, title = stringResource(R.string.m_empty_trash),
        confirm = { GlassTextAction(stringResource(R.string.delete), { onConfirm(files) }, Color(0xFFFF8A80)) },
        dismiss = { GlassTextAction(stringResource(R.string.cancel), onDismiss, Glass.colors.textSecondary) }) {
        Column {
            RadioRow(stringResource(R.string.delete_cards_only), !files) { files = false }
            RadioRow(stringResource(R.string.delete_cards_and_files), files) { files = true }
        }
    }
}

@Composable
fun TextInputDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    GlassDialog(onDismiss = onDismiss, title = title,
        confirm = { GlassTextAction(stringResource(R.string.save), { onDone(v.trim()); onDismiss() }) },
        dismiss = { GlassTextAction(stringResource(R.string.cancel), onDismiss, Glass.colors.textSecondary) }) {
        OutlinedTextField(v, { v = it }, singleLine = true, shape = RoundedCornerShape(14.dp))
    }
}
