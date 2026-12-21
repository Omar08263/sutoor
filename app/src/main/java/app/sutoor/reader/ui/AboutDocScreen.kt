package app.sutoor.reader.ui

import app.sutoor.reader.stats.BookStatsCard // [track-d]
import app.sutoor.reader.stats.TrackDStats // [track-d]
import app.sutoor.reader.stats.TrackD // [track-d]
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sutoor.reader.R
import app.sutoor.reader.library.ui.BookTagsSheet
import app.sutoor.reader.i18n.BookLanguageSection // [track-c]
import app.sutoor.reader.app
import app.sutoor.reader.data.*
import app.sutoor.reader.data.Annotation
import app.sutoor.reader.data.Collection
import app.sutoor.reader.reader.ReaderActivity
import app.sutoor.reader.reader.TextActions
import app.sutoor.reader.ui.glass.*
import java.text.DateFormat
import java.util.Date

/**
 * About Document (ReadEra AboutDocActivity, shots 03/11): toolbar ← · title · READ; big cover, title, icon row
 * (☆ 🕒 ✓✓ collections · share · trash · edit), then label/value pairs, review, bookmarks and quotes.
 */
@Composable
fun AboutDocScreen(bookId: Long, onBack: () -> Unit, onRead: (Book) -> Unit, actions: LibraryActions, startEditing: Boolean = false) {
    val ctx = LocalContext.current
    val app = ctx.app
    val books by app.repo.books.collectAsState()
    val changes by app.repo.changes.collectAsState()
    val collections by app.repo.collections.collectAsState()
    val b = books.firstOrNull { it.id == bookId } ?: run { LaunchedEffect(Unit) { onBack() }; return }
    val anns by rememberIo(emptyList<app.sutoor.reader.data.Annotation>(), changes, bookId) { app.repo.annotations(bookId) } // v1.1: off the main thread
    val colIds by rememberIo(emptySet<Long>(), changes, bookId) { app.repo.collectionsOf(bookId) }
    val cols = remember(collections, colIds) { colIds.mapNotNull { id -> collections.firstOrNull { it.id == id }?.name } }
    var edit by remember { mutableStateOf(startEditing) }
    var tagsSheet by remember { mutableStateOf(false) } // [track-a] #10
    var review by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var colDialog by remember { mutableStateOf(false) }
    val c = Glass.colors
    val density = LocalDensity.current
    var topPad by remember { mutableStateOf(64.dp) }
    BackHandler(onBack = onBack)

    GlassBackdrop {
        BoxWithConstraints(Modifier.fillMaxSize().glassSource()) {
            val wide = maxWidth >= 600.dp
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = topPad + 12.dp, bottom = 40.dp, start = 16.dp, end = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (wide) {
                    // Exact ReadEra Tablet Landscape 2-column layout (Cover on Start/Right in RTL, Title + Icons + Progress + Path + Review beside it)
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.Top) {
                            Cover(b, Modifier.width(220.dp).aspectRatio(0.68f))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(b.title, style = Glass.type.title1.copy(fontWeight = FontWeight.Normal, fontSize = 26.sp), color = c.text)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    @Composable fun icon(i: ImageVector, on: Boolean, d: Int, f: () -> Unit) =
                                        GlassBarIcon(onClick = f, contentDescription = stringResource(d)) { Icon(i, null, tint = if (on) c.accent else c.text.copy(alpha = 0.72f)) }
                                    icon(if (b.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder, b.favorite, R.string.sec_favorites) { app.repo.setFlag(b.id, "favorite", !b.favorite) }
                                    icon(Icons.Outlined.Schedule, b.toRead, R.string.sec_to_read) { app.repo.setFlag(b.id, "to_read", !b.toRead) }
                                    icon(Icons.Default.DoneAll, b.haveRead, R.string.sec_have_read) { app.repo.setFlag(b.id, "have_read", !b.haveRead) }
                                    icon(Icons.Outlined.CollectionsBookmark, cols.isNotEmpty(), R.string.sec_collections) { colDialog = true }
                                    icon(Icons.Default.Share, false, R.string.share_file) { actions.shareFiles(listOf(b)) }
                                    if (b.inTrash) icon(Icons.Default.RestoreFromTrash, false, R.string.restore) { app.repo.restore(listOf(b.id)) }
                                    else icon(Icons.Outlined.DeleteOutline, false, R.string.move_to_trash) { app.repo.trash(listOf(b.id)); onBack() }
                                    icon(Icons.Outlined.Edit, false, R.string.edit) { edit = true }
                                }
                                val read = if (b.lastReadAt > 0) stringResource(R.string.last_read_value, (b.progression * 100).toInt(), DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(b.lastReadAt)))
                                else stringResource(R.string.not_read_yet)
                                Field(read, stringResource(R.string.current_bookmark))
                                Field("${b.format.label}, ${LibraryModel.humanSize(b.size)}", b.path, maxLines = 2)
                                GlassCard(Modifier.fillMaxWidth(), onClick = { review = true }, elevation = 2.dp, padding = PaddingValues(14.dp)) {
                                    if (b.rating > 0) Text(ratingLabel(b.rating) + "  " + "★".repeat(b.rating) + "☆".repeat(5 - b.rating), color = c.accent, style = Glass.type.body)
                                    Text(b.review?.takeIf { it.isNotBlank() } ?: stringResource(R.string.add_review), style = Glass.type.subhead, color = c.textSecondary, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                } else {
                    item {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Cover(b, Modifier.fillMaxWidth(0.6f).aspectRatio(0.68f)) }
                    }
                    item { Text(b.title, style = Glass.type.title1.copy(fontWeight = FontWeight.Normal, fontSize = 24.sp), color = c.text) }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            @Composable fun icon(i: ImageVector, on: Boolean, d: Int, f: () -> Unit) =
                                GlassBarIcon(onClick = f, contentDescription = stringResource(d)) { Icon(i, null, tint = if (on) c.accent else c.text.copy(alpha = 0.7f)) }
                            icon(if (b.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder, b.favorite, R.string.sec_favorites) { app.repo.setFlag(b.id, "favorite", !b.favorite) }
                            icon(Icons.Outlined.Schedule, b.toRead, R.string.sec_to_read) { app.repo.setFlag(b.id, "to_read", !b.toRead) }
                            icon(Icons.Default.DoneAll, b.haveRead, R.string.sec_have_read) { app.repo.setFlag(b.id, "have_read", !b.haveRead) }
                            icon(Icons.Outlined.CollectionsBookmark, cols.isNotEmpty(), R.string.sec_collections) { colDialog = true }
                            icon(Icons.Default.Share, false, R.string.share_file) { actions.shareFiles(listOf(b)) }
                            if (b.inTrash) icon(Icons.Default.RestoreFromTrash, false, R.string.restore) { app.repo.restore(listOf(b.id)) }
                            else icon(Icons.Outlined.DeleteOutline, false, R.string.move_to_trash) { app.repo.trash(listOf(b.id)); onBack() }
                            icon(Icons.Outlined.Edit, false, R.string.edit) { edit = true }
                        }
                    }
                }
                item { HorizontalDivider(color = c.separator) }
                item { Field(b.author?.takeIf { it.isNotBlank() } ?: stringResource(R.string.unknown_author), stringResource(R.string.author)) }
                if (cols.isNotEmpty()) item { Field(cols.joinToString("، "), stringResource(R.string.collections_label)) }
                b.series?.takeIf { it.isNotBlank() }?.let { s -> item { Field(if (b.seriesNo > 0) "$s #${b.seriesNo}" else s, stringResource(R.string.series_label)) } }
                b.genre?.takeIf { it.isNotBlank() }?.let { g -> item { Field(g, stringResource(R.string.genre)) } }
                b.annotation?.takeIf { it.isNotBlank() }?.let { a -> item { Field(android.text.Html.fromHtml(a, 0).toString().trim(), stringResource(R.string.annotation), maxLines = 12) } }
                item { Field(languageName(b.language ?: LibraryModel.guessLanguage(b.title)), stringResource(R.string.doc_language)) }
                item { BookLanguageSection(b.key, b.language) } // [track-c] per-book direction, diacritics, detected language
                if (!wide) {
                    item {
                        val read = if (b.lastReadAt > 0) stringResource(R.string.last_read_value, (b.progression * 100).toInt(), DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(b.lastReadAt)))
                        else stringResource(R.string.not_read_yet)
                        Field(read, stringResource(R.string.current_bookmark))
                    }
                    item { Field("${b.format.label}, ${LibraryModel.humanSize(b.size)}", stringResource(R.string.format_size)) }
                    item { Field(b.path, stringResource(R.string.file_path), maxLines = 4) }
                }
                item { Field(b.key, stringResource(R.string.file_identifier)) }
                item { BookStatsCard(remember(changes, bookId) { TrackDStats.bookStats(ctx, bookId, b.progression, TrackD.prefs(ctx).totalPositions(bookId)) }) } // [track-d] #114
                if (b.modifiedAt > 0) item { Field(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(b.modifiedAt)), stringResource(R.string.modified_time)) }
                if (!wide) {
                    item {
                        GlassCard(Modifier.fillMaxWidth(), onClick = { review = true }, elevation = 2.dp, padding = PaddingValues(14.dp)) {
                            Text(stringResource(R.string.my_review), style = Glass.type.headline, color = c.text)
                            if (b.rating > 0) Text(ratingLabel(b.rating) + "  " + "★".repeat(b.rating) + "☆".repeat(5 - b.rating), color = c.accent, style = Glass.type.body)
                            Text(b.review?.takeIf { it.isNotBlank() } ?: stringResource(R.string.add_review), style = Glass.type.subhead, color = c.textSecondary, maxLines = 6, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                val bms = anns.filter { it.kind == AnnKind.BOOKMARK }
                val quotes = anns.filter { it.kind != AnnKind.BOOKMARK }
                if (bms.isNotEmpty()) {
                    item { GlassSectionTitle(stringResource(R.string.bookmarks) + " (${bms.size})") }
                    bms.forEachIndexed { i, a -> item(key = "b${a.id}") { SheetRow(Icons.Default.Bookmark, (a.note ?: stringResource(R.string.bookmark_n, i + 1)) + " · ${(a.progression * 100).toInt()}%") { actions.openAnnotation(a) } } }
                }
                if (quotes.isNotEmpty()) {
                    item { GlassSectionTitle(stringResource(R.string.quotes) + " (${quotes.size})") }
                    quotes.forEach { a ->
                        item(key = "q${a.id}") {
                            QuoteCard(a, null, onClick = { actions.openAnnotation(a) },
                                onShare = { TextActions.share(ctx, TextActions.quoteText(a.text.orEmpty(), b.title, b.author, a.note)) },
                                onCopy = { TextActions.copy(ctx, a.text.orEmpty()) }, onDelete = { app.repo.deleteAnnotation(a.id) })
                        }
                    }
                }
            }
        }

        if (tagsSheet) BookTagsSheet(b) { tagsSheet = false } // [track-a] #10
        GlassToolbar(Modifier.align(Alignment.TopCenter).onSizeChanged { topPad = with(density) { it.height.toDp() } }) {
            GlassToolbarRow(
                navigation = { GlassBarIcon(onClick = onBack, contentDescription = stringResource(R.string.back)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = c.text) } },
                title = { Text(stringResource(R.string.about_document), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    if (b.format in BookFormat.readable && !b.inTrash) {
                        GlassTextAction(stringResource(R.string.read_caps), { onRead(b) })
                        GlassBarIcon(
                            onClick = { ctx.startActivity(ReaderActivity.intent(ctx, b.id, autoTts = true)) },
                            contentDescription = stringResource(R.string.read_aloud),
                        ) { Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = c.accent) }
                    }
                    Box {
                        GlassBarIcon(onClick = { menu = true }, contentDescription = stringResource(R.string.more)) { Icon(Icons.Default.MoreVert, null, tint = c.text) }
                        GlassMenu(menu, { menu = false }) {
                            GlassMenuItem(stringResource(R.string.share_file), { menu = false; actions.shareFiles(listOf(b)) })
                            GlassMenuItem(stringResource(R.string.a_tags_for_book), { menu = false; tagsSheet = true }) // [track-a] #10
                            GlassMenuItem(stringResource(R.string.add_to_favorites), { menu = false; app.repo.setFlag(b.id, "favorite", !b.favorite) }, checked = b.favorite)
                            GlassMenuItem(stringResource(R.string.add_to_to_read), { menu = false; app.repo.setFlag(b.id, "to_read", !b.toRead) }, checked = b.toRead)
                            GlassMenuItem(stringResource(R.string.add_to_have_read), { menu = false; app.repo.setFlag(b.id, "have_read", !b.haveRead) }, checked = b.haveRead)
                            GlassMenuItem(stringResource(R.string.sec_collections) + " (${cols.size})", { menu = false; colDialog = true })
                            GlassMenuItem(stringResource(R.string.move_file), { menu = false; actions.fileOp(b, FileOp.MOVE) })
                            GlassMenuItem(stringResource(R.string.copy_file), { menu = false; actions.fileOp(b, FileOp.COPY) })
                            GlassMenuItem(stringResource(R.string.rename_file), { menu = false; actions.fileOp(b, FileOp.RENAME) })
                            GlassMenuItem(stringResource(R.string.delete_file), { menu = false; actions.fileOp(b, FileOp.DELETE) })
                            if (b.inTrash) GlassMenuItem(stringResource(R.string.restore), { menu = false; app.repo.restore(listOf(b.id)) })
                            else GlassMenuItem(stringResource(R.string.move_to_trash), { menu = false; app.repo.trash(listOf(b.id)); onBack() })
                        }
                    }
                },
            )
        }
    }
    if (edit) EditDocDialog(b) { edit = false }
    if (review) ReviewDialog(b) { review = false }
    if (colDialog) CollectionsDialog(listOf(b)) { colDialog = false }
}

@Composable
private fun Field(value: String, label: String, maxLines: Int = 3) {
    val c = Glass.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(value, style = Glass.type.body, color = c.text, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        Text(label, style = Glass.type.caption, color = c.textSecondary)
    }
}

@Composable
fun ratingLabel(r: Int) = stringResource(when (r) { 1 -> R.string.rate_awful; 2 -> R.string.rate_poor; 3 -> R.string.rate_average; 4 -> R.string.rate_good; else -> R.string.rate_excellent })

@Composable
fun ReviewDialog(b: Book, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.app
    var rating by remember { mutableStateOf(b.rating) }
    var text by remember { mutableStateOf(b.review.orEmpty()) }
    val c = Glass.colors
    GlassDialog(onDismiss = onDismiss, title = stringResource(R.string.my_review),
        confirm = { GlassTextAction(stringResource(R.string.save), { app.repo.setReview(b.id, rating, text.ifBlank { null }); onDismiss() }) },
        dismiss = { GlassTextAction(stringResource(R.string.share), { TextActions.share(ctx, "${b.title}\n" + "★".repeat(rating) + "\n" + text) }, c.textSecondary) }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                (1..5).forEach { i ->
                    GlassBarIcon(onClick = { rating = i }, contentDescription = ratingLabel(i)) { Icon(if (i <= rating) Icons.Filled.Star else Icons.Outlined.StarBorder, null, tint = c.accent) }
                }
            }
            if (rating > 0) Text(ratingLabel(rating), style = Glass.type.footnote, color = c.textSecondary, modifier = Modifier.align(Alignment.CenterHorizontally))
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 3, placeholder = { Text(stringResource(R.string.add_review)) }, shape = RoundedCornerShape(14.dp))
        }
    }
}

/** EditDocActivity equivalent: title, authors, series + number, annotation, language. */
@Composable
fun EditDocDialog(b: Book, onDismiss: () -> Unit) {
    val app = LocalContext.current.app
    var title by remember { mutableStateOf(b.title) }
    var author by remember { mutableStateOf(b.author.orEmpty()) }
    var series by remember { mutableStateOf(b.series.orEmpty()) }
    var no by remember { mutableStateOf(if (b.seriesNo > 0) b.seriesNo.toString() else "") }
    var ann by remember { mutableStateOf(b.annotation.orEmpty()) }
    var lang by remember { mutableStateOf(b.language.orEmpty()) }
    GlassDialog(onDismiss = onDismiss, title = stringResource(R.string.edit),
        confirm = { GlassTextAction(stringResource(R.string.save), {
            app.repo.updateDetails(b.id, title.ifBlank { b.title }, author.ifBlank { null }, series.ifBlank { null }, no.toIntOrNull() ?: 0, ann.ifBlank { null }, lang.ifBlank { null }); onDismiss()
        }) },
        dismiss = { GlassTextAction(stringResource(R.string.cancel), onDismiss, Glass.colors.textSecondary) }) {
        Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val sh = RoundedCornerShape(14.dp)
            OutlinedTextField(title, { title = it }, label = { Text(stringResource(R.string.title)) }, shape = sh)
            TextButton(onClick = { title = b.fileName.substringBeforeLast('.').replace('_', ' ') }) { Text(stringResource(R.string.title_from_file)) }
            OutlinedTextField(author, { author = it }, label = { Text(stringResource(R.string.authors_hint)) }, shape = sh)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(series, { series = it }, Modifier.weight(1f), label = { Text(stringResource(R.string.series_label)) }, shape = sh, singleLine = true)
                OutlinedTextField(no, { no = it.filter(Char::isDigit).take(4) }, Modifier.width(80.dp), label = { Text("#") }, shape = sh, singleLine = true)
            }
            OutlinedTextField(ann, { ann = it }, label = { Text(stringResource(R.string.annotation)) }, shape = sh, minLines = 2)
            OutlinedTextField(lang, { lang = it.take(8) }, label = { Text(stringResource(R.string.doc_language_code)) }, shape = sh, singleLine = true)
        }
    }
}
