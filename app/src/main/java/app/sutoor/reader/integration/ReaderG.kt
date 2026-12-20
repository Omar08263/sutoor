package app.sutoor.reader.integration

import android.app.Activity
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.sutoor.reader.R
import app.sutoor.reader.app
import app.sutoor.reader.data.AnnKind
import app.sutoor.reader.data.Book
import app.sutoor.reader.modes.ModeController
import app.sutoor.reader.modes.ReadingMode
import app.sutoor.reader.reader.ReaderHost
import app.sutoor.reader.stats.TrackDStats
import app.sutoor.reader.surprises.FinishCard
import app.sutoor.reader.surprises.FinishCelebration
import app.sutoor.reader.surprises.FinishSummary
import app.sutoor.reader.surprises.FromPast
import app.sutoor.reader.surprises.FromPastCard
import app.sutoor.reader.surprises.PageSound
import app.sutoor.reader.surprises.Surprise
import app.sutoor.reader.surprises.SurprisePrefs
import app.sutoor.reader.ui.design.HapticEvent
import app.sutoor.reader.ui.design.SutoorHaptics
import app.sutoor.reader.ui.glass.GlassDialog
import app.sutoor.reader.ui.glass.GlassTextAction
import app.sutoor.reader.v2.CelebrationsEngine
import kotlinx.coroutines.delay

/** The reader exposes its integrator controller through this (ReaderActivity implements it). */
interface ReaderGHost { val readerG: ReaderG }

/**
 * [integrator] Reader-side glue between Track B (reader), Track D (stats) and Track E (surprises, haptics, modes):
 *  - #150 «a letter from the past» when a book is opened after a year away;
 *  - #145 finish celebration once per book when the last page is reached;
 *  - #141 haptics + optional paper sound on page turns and bookmarks (§3.4, §7 #16).
 * Pure decisions live in [ReaderGLogic] (unit-tested).
 */
class ReaderG(private val act: Activity, private val book: () -> Book?) {
    val fromPast = mutableStateOf<String?>(null)
    val finish = mutableStateOf<FinishSummary?>(null)
    private var lastPosition = -1
    private var lastJumpAt = 0L
    private val surprises by lazy { SurprisePrefs.get(act) }

    /** Called with the book as it was before this opening (its last-read time is still the previous one). */
    fun onOpened(before: Book) {
        if (!surprises.isOn(Surprise.FROM_PAST)) return
        if (!FromPast.shouldShow(before.lastReadAt, System.currentTimeMillis())) return
        val quotes = runCatching { act.app.repo.annotations(before.id) }.getOrDefault(emptyList())
            .filter { it.kind != AnnKind.BOOKMARK && !it.text.isNullOrBlank() }.map { it.createdAt to it.text!!.trim() }
        fromPast.value = FromPast.firstQuote(quotes)?.take(400)
    }

    /** Called by the activity before any programmatic jump (TOC, search, history) so it does not count as a page turn. */
    fun onJump() { lastJumpAt = System.currentTimeMillis() }

    fun onLocator(position: Int, progression: Double, view: View?) {
        val prev = lastPosition
        lastPosition = position
        if (ReaderGLogic.isPageTurn(prev, position, System.currentTimeMillis() - lastJumpAt)) {
            if (view != null) SutoorHaptics.perform(view, HapticEvent.PAGE_TURN)
            if (surprises.isOn(Surprise.PAGE_SOUND) && ModeController.flags.value.pageTurnAnimations) PageSound.play(act)
        }
        val b = book() ?: return
        if (ReaderGLogic.reachedEnd(progression) && finish.value == null && surprises.isOn(Surprise.FINISH) &&
            ModeController.flags.value.celebrationsAllowed.or(ModeController.isOn(ReadingMode.QURAN)) && !surprises.once("finish_${b.key}")) {
            surprises.markOnce("finish_${b.key}")
            val st = runCatching { TrackDStats.bookStats(act, b.id, progression, 0) }.getOrNull()
            val quotes = runCatching { act.app.repo.annotations(b.id) }.getOrDefault(emptyList()).filter { it.kind != AnnKind.BOOKMARK }.mapNotNull { it.text }
            finish.value = FinishCelebration.summary((st?.seconds ?: 0) / 60, st?.sessions ?: 0, quotes, ModeController.isOn(ReadingMode.QURAN))
            runCatching { CelebrationsEngine.celebrateBookFinished(act, b.title, b.id) }
        }
    }

    fun onBookmark(view: View?) { if (view != null) SutoorHaptics.perform(view, HapticEvent.BOOKMARK) else SutoorHaptics.perform(act, HapticEvent.BOOKMARK) }
    fun onQuote(view: View?) { if (view != null) SutoorHaptics.perform(view, HapticEvent.QUOTE) }

    fun rate(stars: Int) {
        val b = book() ?: return
        runCatching { act.app.repo.setReview(b.id, stars, b.review) }
        runCatching { act.app.repo.setFlag(b.id, "have_read", true) }
    }
}

object ReaderGLogic {
    /** A one- or two-position move that is not right after a programmatic jump. */
    fun isPageTurn(prev: Int, cur: Int, msSinceJump: Long): Boolean =
        prev > 0 && cur > 0 && cur != prev && kotlin.math.abs(cur - prev) <= 2 && msSinceJump > 1500

    fun reachedEnd(progression: Double): Boolean = progression >= 0.995
}

/** Overlay layer drawn by ReaderOverlay (one line hook). */
@Composable
fun ReaderGLayer(h: ReaderHost) {
    val g = (h as? ReaderGHost)?.readerG ?: return
    g.fromPast.value?.let { q ->
        LaunchedEffect(q) { delay(12_000); g.fromPast.value = null }
        Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 64.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 520.dp)) { FromPastCard(q) { g.fromPast.value = null } }
        }
    }
    g.finish.value?.let { s ->
        GlassDialog(onDismiss = { g.finish.value = null }, title = "",
            confirm = { GlassTextAction(stringResource(R.string.e_dismiss), { g.finish.value = null }) }) {
            FinishCard(s) { stars -> g.rate(stars) }
        }
    }
}
