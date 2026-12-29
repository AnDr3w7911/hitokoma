package io.github.andr3w7911.hitokoma.ui.read

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.serialization.saved
import androidx.lifecycle.viewModelScope
import androidx.savedstate.compose.serialization.serializers.MutableStateSerializer
import io.github.andr3w7911.hitokoma.LeftAt
import io.github.andr3w7911.hitokoma.ProgressSaver
import io.github.andr3w7911.hitokoma.ReadingPlaces
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.local.SavedPlace
import io.github.andr3w7911.hitokoma.reader.ReaderPage
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.Loader
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * A book's pages, the addresses of their small pictures, and the index of the page to open it at. [panel] is the one the
 * user left that page at, if they did.
 */
data class OpenBook(
    val pages: List<ReaderPage>,
    val thumbnails: List<String>,
    val start: Int,
    val rightToLeft: Boolean,
    val panel: Int? = null,
)

/**
 * The user went from the page with the index [from] to another part of the book. They're only looking there until they
 * [readOn]. Before that, the book was read if [wasRead], and [wasFinished] if they got to its end since they opened it.
 */
@Serializable
data class Jump(val from: Int, val wasRead: Boolean, val wasFinished: Boolean, val readOn: Boolean = false)

/** When reading [incognito], nothing about it goes to Komga, and the panel isn't saved either. */
class ReaderViewModel(
    private val bookId: String,
    private val incognito: Boolean,
    private val api: KomgaApi,
    private val progress: ProgressSaver,
    private val places: ReadingPlaces,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    /** How far Komga has that the book was read. Only the first page the user turns to counts before it's saved. */
    var saved by mutableStateOf<KomgaBook.ReadProgress?>(null)
        private set

    private var shown: Int? = null

    /**
     * The page another device has to get past before the user is asked about it. It's the one on screen, until they go to
     * another part of the book. Then it's still the old one while they're only looking there. It also is if they read on
     * there before Komga could tell how far it has, because they never read what's in between. [leftAt] keeps it while the
     * book is left open.
     */
    private var reached: Int? = null

    /** True if [reached] was the last page when the user got to the end. It isn't if they only read on there after a jump. */
    private var reachedEnd = false

    /** That's [reached], but the user may also have got to the end and turned back. */
    private val furthest get() = listOfNotNull(reached, unsaved.takeIf { finished && reachedEnd }).maxOrNull()

    /** The last page the user turned to, until Komga has it. */
    private var unsaved: Int? = null

    /** True once the user marked the book as read or unread. A page would undo that, so none is saved while it closes. */
    private var marked = false

    /**
     * True once the user got to the end. Turning back from there leaves the book read, for as long as it stays open. That
     * includes when Android closes the app in the background and restores it. Reading on in another part of it ends that.
     */
    private var finished: Boolean
        get() = savedState["finished"] ?: false
        set(value) {
            savedState["finished"] = value
        }

    /**
     * Set when the user leaves the book open. Another device may get further from then on, so pages are held back until
     * Komga was asked about that and the user has answered. Then it's null again.
     *
     * Android often closes the app while the user reads on another device, so this has to outlive the view model.
     */
    private var leftAt by savedState.saved<LeftAt?> { null }

    private val jumpState by savedState.saved(MutableStateSerializer<Jump?>()) { mutableStateOf(null) }

    /** The last time the user went to another part of the book, until they're back or close it. */
    var jump: Jump?
        get() = jumpState.value
        private set(value) {
            jumpState.value = value
        }

    /** True while the user is at a page they went to without having read on from there. It isn't saved then. */
    private val isLooking get() = jump?.readOn == false

    /** The last page given to [progress]. */
    private var lastSent: Int? = null

    /** The index of the page another device got to while the book was left open, until the user answers or leaves. */
    var newer by mutableStateOf<Int?>(null)
        private set

    private var asking: Job? = null

    /** True once the user left before the first page was shown. What was loaded may be old by the time they see it. */
    private var leftEarly = false

    // This and the `init` below come after everything they use. If Komga's answers are there at once, the book is loaded
    // before the lines after this have run.
    private val loader = Loader(viewModelScope) {
        // When a book is reopened right away, Komga may not have its last page yet.
        progress.awaitSent(bookId, limit = ProgressSaver.OPENING_LIMIT)
        val book = api.book(bookId)
        val saved = book.readProgress
        val (komgaPages, series) = coroutineScope {
            // Only the series has the reading direction.
            val series = async { api.seriesById(book.seriesId) }
            api.pages(bookId) to series.await()
        }
        val pages = komgaPages.map { ReaderPage(it.number, api.pageUrl(bookId, it)) }
        // A book that was read starts over.
        val start = if (saved == null || saved.completed) 0 else pages.indexAt(saved.page)
        // Komga has another page if another device got further.
        val place = places.find(bookId)?.takeIf { saved?.completed != true && it.page == pages.getOrNull(start)?.number }
        this.saved = saved
        // The book may have got shorter before Android restored the app.
        if (jump?.from !in pages.indices) jump = null
        OpenBook(pages, komgaPages.map { api.pageThumbnailUrl(book, it) }, start, series.rightToLeft, place?.panel)
    }
    val state = loader.state

    init {
        progress.onOpened(bookId)
        viewModelScope.launch {
            progress.savedPages.collect { (id, page) ->
                if (id != bookId) return@collect
                // One that's held back can have the same number, and an older one may still follow this.
                if (page == unsaved && page == lastSent) unsaved = null
                val pages = (state.value as? Load.Ready)?.value?.pages ?: return@collect
                saved = KomgaBook.ReadProgress(page, page == pages.lastOrNull()?.number)
                // Those sent before it can't arrive any more.
                leftAt = leftAt?.let { it.copy(had = saved, sent = it.sent.drop(it.sent.lastIndexOf(page) + 1)) }
            }
        }
    }

    fun retry() = loader.load()

    /**
     * Asks Komga whether another device got further while the book was left open. It has to be called each time the reader
     * comes to the front, and does nothing when the book was only just opened.
     */
    fun onReturn() {
        if (leftEarly && leftAt == null) leftAt = LeftAt(saved)
        leftEarly = false
        if (leftAt != null && !incognito && !marked) askForNewer()
    }

    private fun askForNewer() {
        if (asking?.isActive == true) return
        asking = viewModelScope.launch {
            // Komga may not have the page yet that was saved when the user left.
            progress.awaitSent(bookId, limit = ProgressSaver.OPENING_LIMIT)
            val now = try {
                api.book(bookId).readProgress
            } catch (_: KomgaException) {
                return@launch // The next page the user turns to is a new chance.
            }
            val before = leftAt ?: return@launch // The user has answered meanwhile.
            saved = now
            val pages = (state.value as? Load.Ready)?.value?.pages ?: return@launch
            val there = pages.indexAt(now?.page ?: 0)
            val here = pages.indexAt(furthest ?: before.page ?: before.had?.page ?: 0)
            // Komga can also have a later page than the one on screen because the user looked back, or started over.
            val fromHere = now == null || before.explains(now) || finished && now.completed
            if (!fromHere && there > here) newer = there else saveAgain()
        }
    }

    /** The user stays on the page they're at. The next one they turn to replaces the [newer] one. */
    fun onStay() {
        finished = false
        saveAgain()
    }

    /** Has to be called once the [newer] page, at [index], is on screen. That's like opening the book there. */
    fun onWentToNewer(index: Int) {
        if (index != newer) return // By now another one is offered.
        shown = numberAt(index)
        jump = null
        unsaved = null
        onStay()
        finished = saved?.completed == true
    }

    /** Saves pages from now on, and the one the user got to meanwhile. */
    private fun saveAgain() {
        newer = null
        leftAt = null
        if (!isLooking) {
            reached = shown
            reachedEnd = finished
        }
        unsaved?.let { save(it) }
    }

    private fun save(page: Int) {
        lastSent = page
        progress.save(bookId, page, leftAt)
    }

    /** Saves the page the user got to. After the book was left open, Komga is asked first if another device got further. */
    private fun saveReached(page: Int) {
        if (incognito) return
        unsaved = page
        if (leftAt == null) save(page) else askForNewer()
        if (saved == null) saved = KomgaBook.ReadProgress(page, completed = false)
    }

    /**
     * Moves [reached] to a page the user read, which [isNext] to it if they turned there from it. Another one that's further
     * on has to wait until Komga could tell how far it has.
     */
    private fun readAt(page: Int, isNext: Boolean) {
        reached = if (leftAt == null || isNext) page else minOf(reached ?: page, page)
    }

    private fun numberAt(index: Int) = (state.value as? Load.Ready)?.value?.pages?.getOrNull(index)?.number

    /**
     * Saves the page, unless the book was only opened there. That isn't reading yet, except when it has no other page.
     * Neither is looking at another part of the book. That takes until the user turns to a later page, because they may
     * turn back to find where a scene starts.
     *
     * The first call has to be for the page the user starts at. It isn't saved, so without that call the first page they
     * turn to would be lost.
     */
    fun onPageShown(index: Int) {
        if (marked) return
        val book = (state.value as? Load.Ready)?.value ?: return
        val page = book.pages.getOrNull(index)?.number ?: return
        val before = shown
        shown = page
        if (before == null) reached = leftAt?.page ?: page
        if (page == before || before == null && book.pages.size > 1) return
        val wasLooking = isLooking
        if (index == jump?.from) jump = null
        if (wasLooking) {
            if (jump == null || before != null && page < before) return
            jump = jump?.copy(readOn = true)
            finished = false
        }
        readAt(page, isNext = before == reached)
        val atEnd = index == book.pages.lastIndex
        if (atEnd || !finished) saveReached(page)
        if (atEnd) onFinished(page)
    }

    /**
     * Has to be called when the user gets to the end of the book, which comes after the last page. They've read that page
     * then, also if they only went there to look.
     */
    fun onEndShown() {
        val last = (state.value as? Load.Ready)?.value?.pages?.lastIndex ?: return
        onPageShown(last)
        val page = numberAt(last)
        if (marked || finished || page == null) return
        jump = jump?.copy(readOn = true)
        readAt(page, isNext = page == reached)
        saveReached(page)
        onFinished(page)
    }

    private fun onFinished(lastPage: Int) {
        finished = true
        reachedEnd = reached == lastPage
    }

    /**
     * Has to be called right before the user goes from one page to another part of the book, or back. [panel] is the one
     * they were at, which is null without guided view.
     *
     * Going there saves nothing. Going back saves the old page again if they read on meanwhile, also if that was to the end.
     * If the book was read before, it's read again.
     */
    fun onJump(from: Int, to: Int, panel: Int?) {
        onPageShown(from) // It may still have been moving.
        val lastPage = (state.value as? Load.Ready)?.value?.pages?.lastOrNull()?.number
        val before = jump
        if (!isLooking) {
            savePlace(from, panel)
            // One that was read starts over, but stays read until the user turns a page.
            val wasRead = finished || (if (unsaved == null) saved?.completed == true else unsaved == lastPage)
            jump = Jump(from, wasRead, finished)
        }
        shown = numberAt(to)
        if (to != before?.from) return
        jump = null
        if (!before.readOn || marked) return
        shown?.let { readAt(it, isNext = false) }
        finished = before.wasFinished
        reachedEnd = finished && reached == shown
        // Komga marks a book as read when it gets the last page.
        (if (before.wasRead) lastPage else shown)?.let { saveReached(it) }
    }

    /**
     * Saves the page the user leaves at, which is null while they still hold it, and the [panel] on it, which is null
     * without guided view. If Komga doesn't have the last page yet, it's sent once more, because no other may follow. From
     * now on another device may get further, also before that page is sent, so [progress] asks Komga first.
     *
     * It has to be called before the list is shown again. The list only waits for pages that are already on their way, and
     * would show an older one.
     */
    fun onLeave(index: Int?, panel: Int? = null) {
        index?.let {
            onPageShown(it)
            if (!isLooking) savePlace(it, panel) // Otherwise it was saved when they went to look.
        }
        // Another device may get further after that answer.
        asking?.cancel()
        newer = null
        val page = unsaved.takeUnless { marked }
        val before = leftAt ?: LeftAt(saved)
        val sent = before.sent + listOfNotNull(progress.unconfirmed(bookId), page)
        leftAt = before.copy(sent = sent, page = furthest ?: before.page)
        page?.let { save(it) }
    }

    private fun savePlace(index: Int, panel: Int?) {
        if (incognito || marked) return
        val page = numberAt(index) ?: return
        // A finished book starts over, also if it's marked as unread on another device.
        if (panel == null || finished) places.forget(bookId) else places.save(SavedPlace(bookId, page, panel))
    }

    /** Has to be called whenever the reader stops, also before the book is on screen. */
    fun onStop() {
        if (shown == null) leftEarly = true
    }

    /** The book has to be closed after this, like after [markUnread]. */
    fun markRead() {
        stopSaving()
        progress.markRead(bookId)
    }

    fun markUnread() {
        stopSaving()
        progress.markUnread(bookId)
    }

    private fun stopSaving() {
        marked = true
        asking?.cancel()
    }
}

/** The index of a page Komga has saved, which can be past the end if the file was replaced. */
private fun List<ReaderPage>.indexAt(page: Int) = indexOfLast { it.number <= page }.coerceAtLeast(0)
