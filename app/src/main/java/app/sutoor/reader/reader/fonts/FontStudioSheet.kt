package app.sutoor.reader.reader.fonts

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sutoor.reader.reader.ReaderHost
import app.sutoor.reader.reader.b.ReaderBActions
import app.sutoor.reader.ui.glass.*
import app.sutoor.reader.v2.SoundCue
import app.sutoor.reader.v2.SutoorSoundEngine
import kotlinx.coroutines.launch

/**
 * Sutoor v4.0 — Interactive 108+ Fonts Studio Sheet.
 * Lets the reader search, preview, download/cache, and apply ANY of 108 real fonts to ANY book
 * (instant CSS injection for EPUB/DOCX/TXT/FB2 + instant Styled Reflow mode for PDF novels!).
 */
@Composable
fun FontStudioSheet(rb: ReaderBActions, h: ReaderHost, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = Glass.colors
    val rs by h.settings.collectAsState()
    val bs by rb.bSettings.collectAsState()
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<FontCategory?>(null) }
    var downloadingId by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    val filtered = remember(query, category) { SutoorFontLibrary.search(query, category) }
    val activeFontFamily = remember(bs.userFont, rs.fontId, refreshTick) {
        SutoorFontLibrary.resolveComposeFont(ctx, bs.userFont, rs.fontId)
    }
    val activeLabel = remember(bs.userFont, rs.fontId) {
        SutoorFontLibrary.byFileName(bs.userFont)?.nameAr
            ?: bs.userFont.takeIf { it.isNotBlank() }?.substringBeforeLast('.')
            ?: SutoorFontLibrary.byId(rs.fontId)?.nameAr
            ?: "الخط الافتراضي"
    }

    GlassSheet(onDismiss = onDismiss, skipPartiallyExpanded = true) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.FontDownload, null, tint = c.accent, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("مكتبة خطوط سطور (${SutoorFontLibrary.all.size} خط)", style = Glass.type.title3, color = c.text, fontWeight = FontWeight.Bold)
                    Text(
                        if (h.ui.isPdf.value) "يُطبّق الخط فوراً على النص المرن لملف PDF الحالي"
                        else "الخط الحالي: $activeLabel",
                        style = Glass.type.caption,
                        color = c.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                GlassButton(onClick = { rb.pickUserFont() }) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("TTF", style = Glass.type.caption)
                }
            }

            Spacer(Modifier.height(10.dp))

            // Live typography preview box
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.tintThin)
                    .border(0.8.dp, c.accent.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                    .padding(12.dp),
            ) {
                Text(
                    "«لا تقترب من الذين هجرتهم الآلهة… ففي السطور حكايةٌ لا تنتهي.»",
                    fontFamily = activeFontFamily,
                    fontSize = 17.sp,
                    lineHeight = 26.sp,
                    color = c.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "The quick brown fox reads every novel in effortless comfort.",
                    fontFamily = activeFontFamily,
                    fontSize = 13.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(10.dp))

            GlassSearchField(query, { query = it }, "ابحث بين ${SutoorFontLibrary.all.size} خط عربي وعالمي…", Modifier.fillMaxWidth())

            Spacer(Modifier.height(8.dp))

            // Category chips
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassChip(category == null, { category = null }, "الكل (${SutoorFontLibrary.all.size})")
                FontCategory.entries.forEach { cat ->
                    val count = SutoorFontLibrary.all.count { it.category == cat }
                    GlassChip(category == cat, { category = cat }, "${cat.labelAr} ($count)")
                }
            }

            Spacer(Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 18.dp),
            ) {
                items(filtered, key = { it.id }) { spec ->
                    val downloaded = remember(spec.id, refreshTick) { SutoorFontLibrary.isDownloaded(ctx, spec) }
                    val isSelected = if (spec.isBundled) {
                        bs.userFont.isBlank() && rs.fontId == spec.bundledReaderFontId
                    } else {
                        bs.userFont == spec.fileName
                    }
                    val busy = downloadingId == spec.id

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isSelected) c.accent.copy(alpha = 0.16f) else c.tintThin)
                            .border(
                                width = if (isSelected) 1.4.dp else 0.6.dp,
                                color = if (isSelected) c.accent else c.separator,
                                shape = RoundedCornerShape(14.dp),
                            )
                            .clickable(enabled = downloadingId == null) {
                                if (spec.isBundled && spec.bundledReaderFontId != null) {
                                    rb.updateB { it.copy(userFont = "", dyslexic = false) }
                                    h.updateSettings { it.copy(fontId = spec.bundledReaderFontId, publisherStyles = false) }
                                    SutoorSoundEngine.play(ctx, SoundCue.LOCK)
                                    if (h.ui.isPdf.value) {
                                        onDismiss()
                                        rb.openReflow()
                                    }
                                    Toast.makeText(ctx, "تم تطبيق خط ${spec.nameAr} ✓", Toast.LENGTH_SHORT).show()
                                } else {
                                    downloadingId = spec.id
                                    scope.launch {
                                        val res = SutoorFontLibrary.ensureDownloaded(ctx, spec)
                                        downloadingId = null
                                        res.onSuccess {
                                            refreshTick++
                                            rb.useUserFont(spec.fileName)
                                            h.updateSettings { it.copy(publisherStyles = false) }
                                            SutoorSoundEngine.play(ctx, SoundCue.MILESTONE)
                                            if (h.ui.isPdf.value) {
                                                onDismiss()
                                                rb.openReflow()
                                            }
                                            Toast.makeText(ctx, "تم تحميل وتطبيق خط ${spec.nameAr} ✓", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(ctx, "تعذر تحميل الخط: ${err.message ?: "تحقق من الإنترنت"}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(spec.nameAr, style = Glass.type.headline, color = if (isSelected) c.accent else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${spec.nameEn} · ${spec.category.labelAr}", style = Glass.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(8.dp))
                        when {
                            busy -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = c.accent)
                            isSelected -> Icon(Icons.Default.CheckCircle, "مفعّل", tint = c.accent, modifier = Modifier.size(22.dp))
                            downloaded -> Text("جاهز ✓", style = Glass.type.caption, color = c.accent, fontWeight = FontWeight.Bold)
                            else -> Icon(Icons.Default.CloudDownload, "تحميل", tint = c.textSecondary, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}
