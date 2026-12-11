// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.common

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tv.halko.app.core.model.MediaItem
import tv.halko.app.core.model.MediaRef
import tv.halko.app.core.model.MediaType
import tv.halko.app.core.model.episodePlayLabel
import tv.halko.app.data.MediaActions
import tv.halko.app.data.attempt
import tv.halko.app.data.discover.WatchOnOption
import tv.halko.app.player.PlayOptionsStore

/** What a title's menu carries out, given by the screen that shows it (the TV's dialog or the phone's sheet). */
class MediaMenuHandlers(
    val onOpenItem: (MediaRef) -> Unit,
    val onPlay: (MediaRef) -> Unit,
    /** Every copy of a film the catalogue holds, across servers, for "Play from…". */
    val copiesOf: suspend (MediaItem) -> List<MediaItem>,
    /** The viewer's streaming services that carry a film or show (empty unless chosen), for "Play from…". */
    val servicesOf: suspend (MediaItem) -> List<WatchOnOption>,
    /** Opens a service's app. */
    val onWatchOn: (WatchOnOption) -> Unit,
)

/**
 * A title menu's state and actions, the same on the TV and the phone: what it reads (watchlist, favourites, the next
 * episode, a film's copies and the viewer's services), its entries from [mediaMenuChoices], and carrying one out, one
 * at a time. The screen draws it; [close] is how it goes away.
 */
@Stable
class MediaMenuModel internal constructor(
    val item: MediaItem,
    val continueRow: Boolean,
    private val okResumes: Boolean,
    private val actions: MediaActions,
    private val scope: CoroutineScope,
    private val handlers: State<MediaMenuHandlers>,
    private val close: () -> Unit,
) {
    // Watchlist and favourites hold their places from the start when they apply; Continue watching cards leave them out.
    var watchlist by mutableStateOf(if (!continueRow && actions.watchlistApplies(item)) MenuToggle.LOADING else MenuToggle.NONE)
        private set
    var favourite by mutableStateOf(if (!continueRow && actions.favouritesApply(item)) MenuToggle.LOADING else MenuToggle.NONE)
        private set
    private var next by mutableStateOf<MediaItem?>(null)
    private var nextLoaded by mutableStateOf(false)

    // One look-up per menu: choosing the entry before it finishes waits for it rather than asking the server again.
    private val nextLookup = if (item.type == MediaType.SHOW || item.type == MediaType.SEASON) {
        scope.async(start = CoroutineStart.LAZY) { actions.nextToPlay(item) }
    } else {
        null
    }

    var copies by mutableStateOf<List<MediaItem>>(emptyList())
        private set

    // A film's copies come from the local catalogue (quick): the menu waits for them, so "Play from…" never arrives late.
    private var copiesKnown by mutableStateOf(item.type != MediaType.MOVIE)
    var services by mutableStateOf<List<WatchOnOption>>(emptyList())
        private set

    // Asked only for films and shows; the menu waits a moment for them, so "Play from…" doesn't appear late.
    private var servicesKnown by mutableStateOf(item.type != MediaType.MOVIE && item.type != MediaType.SHOW)
    private var busy by mutableStateOf(false)
    private var confirmUnwatched by mutableStateOf(false)

    /** Showing a film's copies ("Play from…") in place of the entries. */
    var pickingCopy by mutableStateOf(false)
        private set

    /** Just back from the copies, so the screen can put focus on "Play from…" again. */
    var backFromCopies by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
        private set

    /** Shown only once its copies and services are known, so no entry arrives late and moves the others. */
    val ready: Boolean get() = copiesKnown && servicesKnown

    val choices: List<MenuChoice>
        get() = mediaMenuChoices(
            MenuFacts(
                type = item.type,
                partWatched = item.watchState.positionMs > 0 && !item.watchState.watched,
                watched = item.watchState.watched,
                hasShow = item.showRef != null,
                continueRow = continueRow,
                canMarkWatched = actions.canMarkWatched(item),
                canHideFromContinue = continueRow && actions.canHideFromContinue(item),
                watchlist = watchlist,
                favourite = favourite,
                nextLabel = next?.episodePlayLabel(),
                nextLoaded = nextLoaded,
                okResumes = okResumes,
                // The catalogue's count, which re-reading the copies doesn't change.
                copies = copies.size,
                services = services.size,
                confirmUnwatched = confirmUnwatched,
            ),
        )

    internal suspend fun load() = coroutineScope {
        val h = handlers.value
        if (item.type == MediaType.MOVIE) {
            launch {
                copies = attempt { h.copiesOf(item) }.orEmpty()
                copiesKnown = true
                // A server's library listing may leave out the streams; each copy read on its own has them (Dolby
                // Vision, Atmos), and its latest progress. Only when there's a choice to make.
                if (copies.size > 1) copies = copies.map { c -> async { actions.reread(c) ?: c } }.awaitAll()
            }
        }
        if (!servicesKnown) {
            launch {
                services = withTimeoutOrNull(SERVICES_WAIT_MS) { attempt { h.servicesOf(item) } }.orEmpty()
                servicesKnown = true
            }
        }
        if (nextLookup != null) {
            launch {
                next = nextLookup.await()
                nextLoaded = true
            }
        }
        if (favourite == MenuToggle.LOADING) launch { favourite = toggleOf(actions.isFavourite(item)) }
        if (watchlist == MenuToggle.LOADING) launch { watchlist = toggleOf(actions.inWatchlist(item)) }
    }

    /** An entry chosen: "Play from…" shows the copies; anything else is carried out. */
    fun choose(choice: MenuChoice) {
        if (choice.waiting) return
        if (choice.action == MenuAction.PLAY_FROM) {
            error = null
            pickingCopy = true
        } else if (choice.action == MenuAction.UNWATCHED && item.type == MediaType.SHOW && !confirmUnwatched) {
            confirmUnwatched = true
        } else {
            act(choice.action) { run(choice.action) }
        }
    }

    fun playCopy(copy: MediaItem) = act { handlers.value.onPlay(copy.ref) }

    fun watchOn(option: WatchOnOption) = act { handlers.value.onWatchOn(option) }

    /** Back: from the copies to the entries, otherwise the menu closes. */
    fun back() {
        if (pickingCopy) {
            pickingCopy = false
            backFromCopies = true
            error = null
        } else {
            close()
        }
    }

    private suspend fun run(action: MenuAction) {
        val h = handlers.value
        when (action) {
            MenuAction.PLAY -> h.onPlay(item.ref)
            MenuAction.DETAILS -> h.onOpenItem(item.ref)
            MenuAction.PLAY_FROM_START -> {
                PlayOptionsStore.playFromStart(item.ref)
                h.onPlay(item.ref)
            }
            // Chosen before the lookup finished: wait for it here.
            MenuAction.PLAY_NEXT -> h.onPlay((next ?: nextLookup?.await() ?: throw MenuFailure(NOTHING_TO_PLAY)).ref)
            MenuAction.SHUFFLE -> h.onPlay(actions.shuffle(item) ?: throw MenuFailure(NOTHING_TO_PLAY))
            MenuAction.PLAY_FROM -> Unit
            MenuAction.GO_TO_SHOW -> item.showRef?.let(h.onOpenItem)
            MenuAction.WATCHED -> actions.setWatched(item, true)
            MenuAction.UNWATCHED -> actions.setWatched(item, false)
            MenuAction.WATCHLIST -> actions.setInWatchlist(item, watchlist != MenuToggle.ON)
            MenuAction.FAVOURITE -> actions.setFavourite(item, favourite != MenuToggle.ON)
            MenuAction.REMOVE_CONTINUE -> actions.hideFromContinue(item)
            // Library titles list their services under "Play from…".
            MenuAction.WATCH_ON -> Unit
        }
    }

    // One action at a time: Shuffle and the next-episode lookup can take a few seconds, and a second press would
    // start the player twice.
    private fun act(action: MenuAction? = null, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
                close()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = menuErrorText(action, e)
            } finally {
                busy = false
            }
        }
    }
}

/**
 * The menu's model for one opening ([key] changes for each title opened), reading what it needs once. [close] takes
 * the menu away, after an action is carried out or on Back.
 */
@Composable
fun rememberMediaMenuModel(
    key: Any,
    item: MediaItem,
    continueRow: Boolean,
    okResumes: Boolean,
    actions: MediaActions,
    handlers: MediaMenuHandlers,
    close: () -> Unit,
): MediaMenuModel {
    val scope = rememberCoroutineScope()
    val latest = rememberUpdatedState(handlers)
    val latestClose by rememberUpdatedState(close)
    val model = remember(key) { MediaMenuModel(item, continueRow, okResumes, actions, scope, latest) { latestClose() } }
    LaunchedEffect(key) { model.load() }
    return model
}

/** An entry's icon, the same on the TV and the phone. */
fun menuIcon(action: MenuAction, watchlist: MenuToggle, favourite: MenuToggle): ImageVector = when (action) {
    MenuAction.PLAY, MenuAction.PLAY_NEXT -> Icons.Rounded.PlayArrow
    MenuAction.DETAILS -> Icons.Rounded.Info
    MenuAction.PLAY_FROM_START -> Icons.Rounded.Replay
    MenuAction.SHUFFLE -> Icons.Rounded.Shuffle
    MenuAction.PLAY_FROM -> Icons.Rounded.Dns
    MenuAction.GO_TO_SHOW -> Icons.Rounded.Tv
    MenuAction.WATCHED -> Icons.Rounded.CheckCircle
    MenuAction.UNWATCHED -> Icons.Rounded.RadioButtonUnchecked
    MenuAction.WATCHLIST -> if (watchlist == MenuToggle.ON) Icons.Rounded.BookmarkRemove else Icons.Rounded.BookmarkAdd
    MenuAction.FAVOURITE -> if (favourite == MenuToggle.ON) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder
    MenuAction.REMOVE_CONTINUE -> Icons.Rounded.RemoveCircleOutline
    MenuAction.WATCH_ON -> Icons.AutoMirrored.Rounded.OpenInNew
}

/** A read that failed keeps the entry in its place, greyed: nothing moves, and nothing wrong is offered. */
private fun toggleOf(value: Boolean?): MenuToggle = when (value) {
    null -> MenuToggle.FAILED
    true -> MenuToggle.ON
    false -> MenuToggle.OFF
}

private const val NOTHING_TO_PLAY = "There's nothing to play here yet."

/** How long a menu waits for the viewer's services before opening without them. */
private const val SERVICES_WAIT_MS = 1_500L
