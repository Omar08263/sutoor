package app.sutoor.reader.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sutoor.reader.R
import app.sutoor.reader.ui.glass.*
import kotlinx.coroutines.launch

/** Everything the AI sheet shows, so it renders the same in the reader and in screenshot tests. */
data class AiSheetModel(
    val selection: String?,
    val chapter: String?,
    val used: Int,
    val limit: Int?,               // null = own key, no Sutoor limit
    val plus: Boolean,
    val task: AiTask? = null,
    val busy: Boolean = false,
    val outcome: AiOutcome? = null,
    val spoilerFree: Boolean = true,
    val targetLang: String = "English",
)

/** Tasks shown as chips; selection tasks only when there is a selection. Every task is free for everyone. */
private val selectionTasks = listOf(AiTask.EXPLAIN, AiTask.SIMPLIFY, AiTask.TRANSLATE, AiTask.WHO)
private val bookTasks = listOf(AiTask.SUMMARY, AiTask.ASK, AiTask.WHO, AiTask.PREVIOUSLY, AiTask.QUIZ, AiTask.OUTLINE)

@Composable
fun aiTaskLabel(t: AiTask): String = stringResource(
    when (t) {
        AiTask.EXPLAIN -> R.string.d_ai_explain; AiTask.SIMPLIFY -> R.string.d_ai_simplify; AiTask.TRANSLATE -> R.string.d_ai_translate
        AiTask.SUMMARY -> R.string.d_ai_summary; AiTask.ASK -> R.string.d_ai_ask; AiTask.WHO -> R.string.d_ai_who
        AiTask.QUIZ -> R.string.d_ai_quiz; AiTask.PREVIOUSLY -> R.string.d_ai_previously; AiTask.OUTLINE -> R.string.d_ai_outline
    },
)

@Composable
fun aiReason(r: AiResult.Reason): String = stringResource(
    when (r) {
        AiResult.Reason.DISABLED -> R.string.d_ai_refused_DISABLED; AiResult.Reason.QURAN -> R.string.d_ai_refused_QURAN
        AiResult.Reason.NO_PROVIDER -> R.string.d_ai_refused_NO_PROVIDER; AiResult.Reason.PROXY_NOT_DEPLOYED -> R.string.d_ai_refused_PROXY_NOT_DEPLOYED
        AiResult.Reason.QUOTA -> R.string.d_ai_refused_QUOTA
        AiResult.Reason.OFFLINE -> R.string.d_ai_refused_OFFLINE
    },
)

@Composable
fun AiSheetContent(
    m: AiSheetModel,
    onRun: (AiTask, String) -> Unit,
    onPage: (Int) -> Unit = {},
    onCopy: (String) -> Unit = {},
    onTranslatorApp: (String) -> Unit = {},
    onSpoilerFree: (Boolean) -> Unit = {},
) {
    val c = Glass.colors
    var input by remember(m.task) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Emoji3D(E3.Sparkles, 28.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.d_ai), style = Glass.type.title3, color = c.text)
                Text("Cloudflare Workers AI · Llama 3.3 70B Live", style = Glass.type.caption, color = c.accent)
            }
            QuotaPill(m.used, m.limit)
        }
        m.selection?.takeIf { it.isNotBlank() }?.let { sel ->
            Spacer(Modifier.height(12.dp))
            Text("«${sel.take(220)}${if (sel.length > 220) "…" else ""}»", style = Glass.type.callout, color = c.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.tintThin).padding(12.dp))
        }
        Spacer(Modifier.height(12.dp))
        val tasks = if (m.selection.isNullOrBlank()) bookTasks else selectionTasks
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tasks.forEach { t ->
                val label = aiTaskLabel(t)
                GlassChip(label = label, selected = m.task == t, onClick = {
                    if (t == AiTask.ASK || (t == AiTask.WHO && m.selection.isNullOrBlank())) onRun(t, "") // opens the input
                    else onRun(t, m.selection.orEmpty())
                })
            }
        }
        if (m.task == AiTask.ASK || (m.task == AiTask.WHO && m.selection.isNullOrBlank())) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassSearchField(input, { input = it }, stringResource(if (m.task == AiTask.ASK) R.string.d_ai_ask_hint else R.string.d_ai_who_hint), Modifier.weight(1f),
                    onSearch = { if (input.isNotBlank()) m.task?.let { onRun(it, input) } })
                GlassButton(onClick = { if (input.isNotBlank()) m.task?.let { onRun(it, input) } }, prominent = true) {
                    Text(if (m.task == AiTask.WHO) "ابحث" else "اسأل")
                }
            }
            if (m.task == AiTask.ASK) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.d_ai_spoiler_free), style = Glass.type.footnote, color = c.textSecondary, modifier = Modifier.weight(1f))
                GlassToggle(m.spoilerFree, onSpoilerFree)
            }
        }
        Spacer(Modifier.height(14.dp))
        when {
            m.busy -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), color = c.accent, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp)); Text(stringResource(R.string.d_ai_working), style = Glass.type.body, color = c.textSecondary)
            }
            m.outcome != null -> OutcomeView(m.outcome, m.task, m.selection, onPage, onCopy, onTranslatorApp)
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.d_ai_sent_note), style = Glass.type.caption, color = c.textTertiary)
    }
}

@Composable
private fun QuotaPill(used: Int, limit: Int?) {
    val c = Glass.colors
    val txt = if (limit == null) stringResource(R.string.d_ai_quota_unlimited) else stringResource(R.string.d_ai_quota_free, used.coerceAtMost(limit), limit)
    Text(txt, style = Glass.type.caption, color = if (limit != null && used >= limit) c.onAccent else c.accent,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (limit != null && used >= limit) c.accent else c.accent.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 5.dp))
}

@Composable
private fun OutcomeView(o: AiOutcome, task: AiTask?, selection: String?, onPage: (Int) -> Unit, onCopy: (String) -> Unit, onTranslatorApp: (String) -> Unit) {
    val c = Glass.colors
    GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
        if (o.offline) {
            Text(stringResource(R.string.d_ai_offline_label), style = Glass.type.caption, color = c.accent)
            Spacer(Modifier.height(6.dp))
        }
        when {
            o.refused != null && o.text.isBlank() && o.cards.isEmpty() -> {
                Text(aiReason(o.refused), style = Glass.type.body, color = c.text)
                if (task == AiTask.TRANSLATE && !selection.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp)); GlassButton({ onTranslatorApp(selection) }) { Text(stringResource(R.string.d_ai_open_translator)) }
                }
            }
            o.error != null -> Text(
                when (o.error) { "nohits", "empty" -> stringResource(R.string.d_ai_no_hits); "noquotes" -> stringResource(R.string.d_ai_no_quotes); else -> stringResource(R.string.d_ai_error, o.error) },
                style = Glass.type.body, color = c.text,
            )
            o.cards.isNotEmpty() -> {
                CardsView(o.cards)
                AiReportRow(task, o.cards.joinToString("\n") { it.q + " — " + it.a })
            }
            else -> {
                Text(o.text, style = Glass.type.body, color = c.text)
                if (o.pages.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        o.pages.sorted().take(12).forEach { p -> GlassChip(label = stringResource(R.string.d_page_n, p), selected = false, onClick = { onPage(p) }) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassTextAction(stringResource(R.string.d_ai_copy), { onCopy(o.text) })
                    Spacer(Modifier.weight(1f))
                    AiReportButton(task, o.text)
                }
            }
        }
    }
}

@Composable
private fun CardsView(cards: List<Card>) {
    val c = Glass.colors
    var i by remember(cards) { mutableIntStateOf(0) }
    var show by remember(cards, i) { mutableStateOf(false) }
    val card = cards[i.coerceIn(0, cards.lastIndex)]
    Text(stringResource(R.string.d_ai_card_n, i + 1, cards.size), style = Glass.type.caption, color = c.textSecondary)
    Spacer(Modifier.height(6.dp))
    Text(card.q, style = Glass.type.headline, color = c.text)
    Spacer(Modifier.height(10.dp))
    if (show) Text(card.a, style = Glass.type.body, color = c.accent)
    else Text(stringResource(R.string.d_ai_card_show), style = Glass.type.callout, color = c.accent, modifier = Modifier.clickable { show = true })
    if (cards.size > 1) {
        Spacer(Modifier.height(8.dp)); GlassTextAction(stringResource(R.string.d_ai_next), { i = (i + 1) % cards.size })
    }
}

/** Report row under flashcards (same action as the flag next to "Copy"). */
@Composable
private fun AiReportRow(task: AiTask?, answer: String) {
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) { Spacer(Modifier.weight(1f)); AiReportButton(task, answer) }
}

/**
 * Flag icon on every AI result → reason dialog (offensive / wrong / other + optional note). Stored on the device first,
 * then sent to the backend feedback inbox (fail-open, see [AiReports]).
 */
@Composable
fun AiReportButton(task: AiTask?, answer: String) {
    val c = Glass.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember(answer) { mutableStateOf(false) }
    var done by remember(answer) { mutableStateOf<Boolean?>(null) } // true = sent, false = kept on device
    val label = stringResource(R.string.g_air_report)
    done?.let { sent ->
        Text(stringResource(if (sent) R.string.g_air_thanks else R.string.g_air_saved), style = Glass.type.caption, color = c.textSecondary)
        return
    }
    GlassIconButton({ open = true }, size = 34.dp, contentDescription = label, modifier = Modifier.semantics { contentDescription = label }) {
        Icon(Icons.Outlined.Flag, contentDescription = null, modifier = Modifier.size(18.dp), tint = c.textSecondary)
    }
    if (open) AiReportDialog(onDismiss = { open = false }) { reason, note ->
        open = false
        scope.launch { done = AiReports.submit(ctx, task, reason, note, answer) }
    }
}

@Composable
fun AiReportDialog(onDismiss: () -> Unit, initial: AiReportReason? = null, onSend: (AiReportReason, String) -> Unit) {
    val c = Glass.colors
    var reason by remember { mutableStateOf(initial) }
    var note by remember { mutableStateOf("") }
    GlassDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.g_air_title),
        confirm = { GlassTextAction(stringResource(R.string.g_air_send), { reason?.let { onSend(it, note) } }, color = if (reason != null) c.accent else c.textTertiary) },
        dismiss = { GlassTextAction(stringResource(R.string.g_air_cancel), onDismiss, color = c.textSecondary) },
    ) {
        Column {
            Text(stringResource(R.string.g_air_why), style = Glass.type.callout, color = c.text)
            Spacer(Modifier.height(10.dp))
            AiReportReason.entries.forEach { r ->
                GlassChip(
                    label = stringResource(when (r) { AiReportReason.OFFENSIVE -> R.string.g_air_offensive; AiReportReason.WRONG -> R.string.g_air_wrong; AiReportReason.OTHER -> R.string.g_air_other }),
                    selected = reason == r, onClick = { reason = r },
                )
                Spacer(Modifier.height(6.dp))
            }
            Spacer(Modifier.height(6.dp))
            GlassSearchField(note, { if (it.length <= AiReports.MAX_NOTE) note = it }, stringResource(R.string.g_air_note_hint), Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.g_air_privacy), style = Glass.type.caption, color = c.textTertiary)
        }
    }
}
