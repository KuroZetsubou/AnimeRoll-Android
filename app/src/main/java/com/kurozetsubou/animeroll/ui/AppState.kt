package com.kurozetsubou.animeroll.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kurozetsubou.animeroll.Api
import com.kurozetsubou.animeroll.ApiException
import com.kurozetsubou.animeroll.Entry
import com.kurozetsubou.animeroll.Episode
import com.kurozetsubou.animeroll.Home
import com.kurozetsubou.animeroll.Media
import com.kurozetsubou.animeroll.OfflineStore
import com.kurozetsubou.animeroll.R
import com.kurozetsubou.animeroll.tr
import com.kurozetsubou.animeroll.EntryUpdate
import com.kurozetsubou.animeroll.Series
import com.kurozetsubou.animeroll.Subtitle
import com.kurozetsubou.animeroll.User
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** Full-screen pages pushed over the tabs. */
sealed interface Screen {
    data object Search : Screen
}

enum class Tab(@androidx.annotation.StringRes val label: Int) {
    Home(R.string.tab_home), Explore(R.string.tab_explore), Library(R.string.tab_library), Downloads(R.string.tab_downloads), Profile(R.string.tab_profile)
}

/** Title page target: an AniList id, a server series id, or both. */
data class DetailTarget(val aniListId: Int?, val seriesId: Int?)

/** What the player shows: server stream or a file saved on the device. */
data class PlayRequest(
    val episode: Episode, val series: Series, val playlist: List<Episode>,
    val url: String, val resumeAt: Double?, val subtitles: List<Subtitle>, val local: Boolean,
) {
    val title get() = "${series.title} · E${episode.label}${episode.title?.let { " $it" } ?: ""}"
    val next get() = playlist.sortedBy { it.number }.firstOrNull { it.number > episode.number }
}

/** App-wide state: session, cached data, navigation and the shared actions (play, add to list...). */
class AppState(val api: Api, val offline: OfflineStore, val scope: CoroutineScope, private val onSignedOut: () -> Unit) {
    var user by mutableStateOf<User?>(null)
    var isOffline by mutableStateOf(false)
    var home by mutableStateOf<Home?>(null)
    var homeError by mutableStateOf<String?>(null)
    var library by mutableStateOf<List<Series>>(emptyList())
    var planning by mutableStateOf<List<Entry>>(emptyList())
    /** AniList media ids already in one of the user's lists (✓ Lista). */
    val inList = mutableStateListOf<Int>()

    /** "Who's watching?" is showing (once per launch when the server has several profiles, or from Profile → Switch profile). */
    var pickingProfile by mutableStateOf(false)
    /** The picker was already answered in this launch (so a plain refresh does not ask again). */
    var profilePicked = false
    var pickerCancelable by mutableStateOf(false)

    var tab by mutableStateOf(Tab.Home)
    val stack = mutableStateListOf<Screen>()
    var detail by mutableStateOf<DetailTarget?>(null)
    var playing by mutableStateOf<PlayRequest?>(null)
    var genre by mutableStateOf<String?>(null)
    val snackbar = SnackbarHostState()

    fun push(s: Screen) { stack.add(s) }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    fun openDetail(aniListId: Int?, seriesId: Int?) { detail = DetailTarget(aniListId, seriesId) }
    fun toast(msg: String?) { msg?.let { scope.launch { snackbar.showSnackbar(it) } } }

    fun refresh() = scope.launch {
        runCatching { api.home() }
            .onSuccess { h -> home = h; homeError = null; isOffline = false; h.aniListWatching.forEach { if (it.media.id !in inList) inList.add(it.media.id) } }
            .onFailure { homeError = it.message; if (it is IOException) isOffline = true; if (it is ApiException && it.code == 401) { logout(); return@launch } }
        runCatching { api.library() }.onSuccess { library = it }
        if (user?.hasTracker == true) runCatching { api.trackerList("PLANNING") }.onSuccess { l ->
            planning = l; l.forEach { if (it.media.id !in inList) inList.add(it.media.id) }
        }
    }

    suspend fun refreshUser() { runCatching { api.me() }.onSuccess { user = it; api.cachedUser = it } }

    /** "+ Lista": puts the title in the AniList "planning" list. */
    fun addToList(mediaId: Int?) {
        if (mediaId == null) return toast(tr(R.string.toast_not_linked))
        if (user?.hasTracker != true) return toast(tr(R.string.connect_list_profile))
        if (mediaId in inList) return toast(tr(R.string.toast_already_in_list))
        scope.launch {
            runCatching { api.saveEntry(mediaId, EntryUpdate(status = "PLANNING")) }
                .onSuccess { inList.add(mediaId); toast(tr(R.string.toast_added_to_list)); runCatching { planning = api.trackerList("PLANNING") } }
                .onFailure { toast(it.message) }
        }
    }

    /** Plays one episode: from the device when it is saved there, else from the server. */
    fun play(ep: Episode, series: Series, playlist: List<Episode>) = scope.launch {
        val saved = offline.item(ep.id)?.takeIf { offline.state(it).done }
        if (saved != null) {
            val f: File = offline.file(saved)
            var subs = offline.subtitles(ep.id)
            if (subs.isEmpty()) {
                // Saved before subtitles were kept: fetch them now if the server answers (quickly), for this and the next plays.
                runCatching { kotlinx.coroutines.withTimeoutOrNull(3_000) { api.stream(ep.id).subtitles } }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }?.let { offline.saveSubtitles(ep.id, it); subs = offline.subtitles(ep.id) }
            }
            playing = PlayRequest(ep, series, playlist, android.net.Uri.fromFile(f).toString(), ep.positionSeconds, subs, local = true)
            return@launch
        }
        runCatching { api.stream(ep.id) }
            .onSuccess { playing = PlayRequest(ep, series, playlist, it.url, it.resumeAt, it.subtitles, local = false) }
            .onFailure { toast(if (it is IOException) tr(R.string.server_unreachable) else it.message) }
    }

    /** Next episode to watch: the one in progress, else the first after the last one seen. */
    fun nextEpisode(eps: List<Episode>): Episode? {
        val sorted = eps.sortedWith(compareBy({ it.isExtra }, { it.number }))
        sorted.firstOrNull { (it.positionSeconds ?: 0.0) > 5 && !it.completed }?.let { return it }
        val regular = sorted.filter { !it.isExtra }
        val lastDone = regular.indexOfLast { it.completed }
        return regular.getOrNull(lastDone + 1) ?: sorted.firstOrNull()
    }

    fun playSeries(series: Series) = scope.launch {
        val eps = runCatching { api.episodes(series.id) }.getOrElse { e ->
            // Offline: whatever is saved on the device.
            offline.items.filter { it.series.id == series.id }.map { it.episode }.ifEmpty { toast(e.message); return@launch }
        }
        nextEpisode(eps)?.let { play(it, series, eps) } ?: openDetail(series.aniListId, series.id)
    }

    /** Hero / Novità "Play": plays from the server when the series is there, otherwise opens the detail. */
    fun playMedia(m: Media) = scope.launch {
        val s = library.firstOrNull { it.aniListId == m.id } ?: runCatching { api.seriesByAniList(m.id) }.getOrNull()
        if (s != null && s.episodeCount > 0) playSeries(s) else openDetail(m.id, null)
    }

    private fun resetScreens() {
        stack.clear(); detail = null; playing = null; tab = Tab.Home; genre = null
        home = null; homeError = null; library = emptyList(); planning = emptyList(); inList.clear()
    }

    /** "Sign out" (or an expired token): forget the session and every cached screen. */
    fun logout() {
        resetScreens()
        isOffline = false; user = null; pickingProfile = false; profilePicked = false; pickerCancelable = false
        onSignedOut()
    }

    /** A profile was entered: the token is already stored; show that profile's own data. */
    fun switchedTo(u: User) {
        resetScreens()
        user = u; api.cachedUser = u; isOffline = false
        pickingProfile = false; profilePicked = true
    }
}
