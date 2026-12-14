package com.kurozetsubou.animeroll.ui.detail

import com.kurozetsubou.animeroll.R

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material3.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.kurozetsubou.animeroll.*
import com.kurozetsubou.animeroll.ui.AppState
import com.kurozetsubou.animeroll.ui.DetailTarget
import com.kurozetsubou.animeroll.ui.components.*
import com.kurozetsubou.animeroll.ui.theme.AR
import com.kurozetsubou.animeroll.ui.theme.tick
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val SheetBg = AR.background

/** Title page, shown as a sheet over Home. Drag down (or right from the left edge) to close. */
@Composable
fun DetailSheet(state: AppState, target: DetailTarget, onClose: () -> Unit) {
    val api = state.api
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val closePx = with(density) { 120.dp.toPx() }

    var media by remember(target) { mutableStateOf<Media?>(null) }
    var series by remember(target) { mutableStateOf<Series?>(null) }
    var entry by remember(target) { mutableStateOf<Entry?>(null) }
    var episodes by remember(target) { mutableStateOf(emptyList<Episode>()) }
    var loading by remember(target) { mutableStateOf(true) }
    var showSources by remember { mutableStateOf(false) }
    var confirmRepair by remember { mutableStateOf(false) }
    var confirmDeleteSeries by remember { mutableStateOf(false) }
    var episodeToDelete by remember { mutableStateOf<Episode?>(null) }
    var moving by remember { mutableStateOf<List<Episode>?>(null) }
    var editing by remember { mutableStateOf<Episode?>(null) }
    var editingSeries by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var tab by remember(target) { mutableIntStateOf(0) }
    var showStatus by remember { mutableStateOf(false) }
    var similar by remember(target) { mutableStateOf<List<Similar>?>(null) }

    suspend fun loadEpisodes() { series?.let { s -> episodes = runCatching { api.episodes(s.id) }.getOrElse {
        state.offline.items.filter { it.series.id == s.id }.map { it.episode }.sortedBy { it.number } } } }

    LaunchedEffect(target) {
        var alId = target.aniListId
        if (target.seriesId != null) {
            series = state.library.firstOrNull { it.id == target.seriesId } ?: runCatching { api.series(target.seriesId) }.getOrNull()
            alId = alId ?: series?.aniListId
        }
        alId?.let { id ->
            media = runCatching { api.media(id) }.getOrNull()
            if (state.user?.hasTracker == true) entry = api.entry(id)
            if (series == null) series = state.library.firstOrNull { it.aniListId == id } ?: api.seriesByAniList(id)
        }
        loadEpisodes()
        loading = false
    }
    LaunchedEffect(media?.id, series?.aniListId) {
        val id = media?.id ?: series?.aniListId
        if (!loading || id != null) similar = similarTitles(state, id)
    }
    // Refresh progress after watching.
    LaunchedEffect(state.playing) { if (state.playing == null && !loading) loadEpisodes() }

    // Drag to close: vertical via nested scroll at the top of the list, horizontal from the left edge.
    val offY = remember { Animatable(0f) }
    val offX = remember { Animatable(0f) }
    fun settle() = scope.launch {
        if (offY.value > closePx || offX.value > closePx) onClose()
        else { launch { offY.animateTo(0f, AR.motion(300)) }; launch { offX.animateTo(0f, AR.motion(300)) } }
    }
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < 0 && offY.value > 0) {
                    val used = maxOf(available.y, -offY.value)
                    scope.launch { offY.snapTo(offY.value + used) }
                    return Offset(0f, used)
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0 && source == NestedScrollSource.UserInput) {
                    scope.launch { offY.snapTo(offY.value + available.y) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offY.value > 0) { settle(); return available }
                return Velocity.Zero
            }
        }
    }
    BackHandler(state.playing == null) { onClose() }

    val title = media?.title ?: series?.title ?: ""
    val genres = media?.genres?.takeIf { it.isNotEmpty() } ?: series?.genreList.orEmpty()
    val next = state.nextEpisode(episodes)
    // Poll device download progress while one is running.
    var tickN by remember { mutableIntStateOf(0) }
    LaunchedEffect(episodes) { while (true) { delay(1000); tickN++ } }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 10.dp)
            .offset { IntOffset(offX.value.roundToInt(), offY.value.roundToInt()) }
            .clip(AR.sheetShape).background(SheetBg)) {
            LazyColumn(Modifier.fillMaxSize().nestedScroll(connection), contentPadding = PaddingValues(bottom = 64.dp)) {
                item { Banner(media?.bannerUrl ?: series?.bannerUrl ?: media?.coverUrl ?: series?.posterUrl) }
                item {
                    Column(Modifier.padding(horizontal = AR.side).offset(y = (-56).dp)) {
                        Text(title, fontSize = 32.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, fontFamily = AR.display)
                        media?.titleRomaji?.takeIf { it != title }?.let { Text(it, fontSize = 13.sp, color = AR.textSecondary, modifier = Modifier.padding(top = 4.dp)) }
                        MetaRow(media, series)
                        val alId = media?.id ?: series?.aniListId
                        if (alId != null && (entry != null || state.user?.hasTracker == true)) {
                            Row(Modifier.padding(bottom = 14.dp).fillMaxWidth().clip(AR.cardShape).background(AR.surface).clickable { showStatus = true }.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Link, null, tint = AR.teal, modifier = Modifier.size(18.dp))
                                Text(entry?.let { tr(R.string.list_summary, it.progress, media?.episodes?.toString() ?: "?", listStatusLabel(it.status)) + (it.score?.takeIf { s -> s > 0 }?.let { s -> " · ★ ${s.toInt()}" } ?: "") } ?: tr(R.string.add_to_list),
                                    fontSize = 14.sp, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                                Icon(Icons.Default.ChevronRight, null, tint = AR.textTertiary, modifier = Modifier.size(18.dp))
                            }
                        } else if (state.user?.hasTracker != true) Text(tr(R.string.connect_list_profile), fontSize = 13.sp, color = AR.textTertiary, modifier = Modifier.padding(bottom = 14.dp))
                        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = AR.accent, trackColor = AR.surface)
                        else if (next != null && series != null) {
                            val resume = (next.positionSeconds ?: 0.0) > 5 && !next.completed
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PrimaryButton(if (resume) tr(R.string.resume_e, next.label) else tr(R.string.watch_e, next.label), Icons.Default.PlayArrow, Modifier.weight(1f)) { state.play(next, series!!, episodes) }
                                SecondaryButton(tr(R.string.find_episodes), Icons.Default.Search) { showSources = true }
                            }
                        } else {
                            Text(tr(R.string.not_on_server), fontSize = 14.sp, color = AR.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp))
                            PrimaryButton(tr(R.string.find_episodes), Icons.Default.Search, Modifier.fillMaxWidth()) { showSources = true }
                        }
                        Description((media?.description ?: series?.description).stripHtml().trim())
                        Segmented(listOf(tr(R.string.episodes), tr(R.string.similar)), tab, Modifier.padding(top = 18.dp)) { tab = it }
                    }
                }
                if (tab == 0) {
                    if (episodes.isEmpty() && !loading) item {
                        Text(tr(R.string.no_episodes_server), color = AR.textTertiary, fontSize = 14.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().offset(y = (-40).dp).padding(AR.side))
                    }
                    if (episodes.isNotEmpty() && series != null) item {
                        Row(Modifier.fillMaxWidth().offset(y = (-48).dp).padding(horizontal = AR.side), horizontalArrangement = Arrangement.End) {
                            SecondaryButton(tr(R.string.repair_series), Icons.Default.Build, small = true, ghost = true) { confirmRepair = true }
                            Spacer(Modifier.width(8.dp))
                            SecondaryButton(tr(R.string.edit_info), Icons.Default.Edit, small = true, ghost = true) { editingSeries = true }
                            Spacer(Modifier.width(8.dp))
                            SecondaryButton(tr(R.string.episode_names), Icons.Default.Title, small = true, ghost = true) { naming = true }
                            Spacer(Modifier.width(8.dp))
                            SecondaryButton(tr(R.string.move_series), Icons.Default.SwapHoriz, small = true, ghost = true) { moving = episodes }
                            Spacer(Modifier.width(8.dp))
                            SecondaryButton(tr(R.string.delete_series), Icons.Default.Delete, small = true, ghost = true) { confirmDeleteSeries = true }
                            Spacer(Modifier.width(8.dp))
                            SecondaryButton(tr(R.string.download_all_device), Icons.Default.Download, small = true, ghost = true) {
                                episodes.filter { state.offline.item(it.id) == null }.forEach { startDeviceDownload(state, it, series!!) }
                            }
                        }
                    }
                    items(episodes, key = { it.id }) { ep -> Box(Modifier.offset(y = (-48).dp)) { EpisodeRow(state, ep, series!!, episodes, tickN, alProgress = entry?.progress ?: 0, onDelete = { episodeToDelete = ep }, onMove = { moving = listOf(ep) }, onEdit = { editing = ep }) } }
                } else {
                    // Posters wrap into rows of three; the sheet scrolls vertically.
                    val list = similar
                    if (list == null) item { Box(Modifier.fillMaxWidth().offset(y = (-40).dp).padding(AR.side), Alignment.Center) { CircularProgressIndicator(color = AR.accent) } }
                    else if (list.isEmpty()) item { Text(tr(R.string.no_similar), color = AR.textTertiary, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().offset(y = (-40).dp).padding(AR.side)) }
                    else {
                        val related = list.filter { it.relation != null }
                        val rest = list.filter { it.relation == null }
                        if (related.isNotEmpty()) item { Text(tr(R.string.seasons_related), fontSize = 17.sp, fontWeight = FontWeight.Bold, fontFamily = AR.display, modifier = Modifier.fillMaxWidth().offset(y = (-40).dp).padding(horizontal = AR.side).padding(bottom = 10.dp)) }
                        items(related.chunked(3), key = { row -> "r-" + row.first().let { "${it.aniListId}-${it.seriesId}" } }) { row -> SimilarRow(state, row) }
                        if (rest.isNotEmpty()) item { Text(tr(R.string.similar), fontSize = 17.sp, fontWeight = FontWeight.Bold, fontFamily = AR.display, modifier = Modifier.fillMaxWidth().offset(y = (-40).dp).padding(horizontal = AR.side).padding(top = if (related.isEmpty()) 0.dp else 8.dp, bottom = 10.dp)) }
                        items(rest.chunked(3), key = { row -> "s-" + row.first().let { "${it.aniListId}-${it.seriesId}" } }) { row -> SimilarRow(state, row) }
                    }
                }
            }
            // Back chevron top left (glass).
            Box(Modifier.align(Alignment.TopStart).padding(12.dp).size(40.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f))
                .clickable(onClick = onClose), Alignment.Center) { Icon(Icons.Default.ChevronLeft, tr(R.string.back), Modifier.size(24.dp), tint = Color.White) }
        }
        // Left edge: drag right to close.
        Box(Modifier.fillMaxHeight().width(20.dp).draggable(rememberDraggableState { d -> scope.launch { offX.snapTo((offX.value + d).coerceAtLeast(0f)) } },
            Orientation.Horizontal, onDragStopped = { settle() }))
    }

    if (showSources) SourcesSheet(api, title, media?.id ?: series?.aniListId, series?.id, onDownloads = { onClose(); state.tab = com.kurozetsubou.animeroll.ui.Tab.Downloads }) { showSources = false }
    if (showStatus) {
        val id = media?.id ?: series?.aniListId
        if (id != null) ListStatusSheet(api, id, media?.episodes, entry, onDismiss = { showStatus = false }, onError = { state.toast(it) }) { e ->
            entry = e; if (id !in state.inList) state.inList.add(id); state.refresh()
        }
    }
    if (naming) series?.let { s ->
        EpisodeNamesDialog(api, s, title, onDismiss = { naming = false }) { scope.launch { loadEpisodes() } }
    }
    moving?.let { eps ->
        MoveSheet(api, eps, title, onDismiss = { moving = null }) { newSeriesId ->
            moving = null
            if (newSeriesId != series?.id) { state.refresh(); onClose() } else scope.launch { loadEpisodes() }
        }
    }
    if (editingSeries) series?.let { s ->
        EditSeriesSheet(api, s, onDismiss = { editingSeries = false }) { updated, relinked ->
            editingSeries = false
            if (relinked) { state.refresh(); onClose() } else { series = updated; scope.launch { loadEpisodes() }; state.refresh() }
        }
    }
    editing?.let { ep ->
        var number by remember(ep.id) { mutableStateOf(ep.label.removePrefix("X")) }
        var extra by remember(ep.id) { mutableStateOf(ep.isExtra) }
        var name by remember(ep.id) { mutableStateOf(ep.title ?: "") }
        val parsed = number.replace(",", ".").toDoubleOrNull()
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(tr(R.string.edit_episode)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text(tr(R.string.episode_name_opt)) }, singleLine = true, shape = AR.cardShape)
                    OutlinedTextField(number, { number = it }, label = { Text(tr(R.string.number)) }, singleLine = true, shape = AR.cardShape,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr(R.string.extra_content), fontWeight = FontWeight.SemiBold)
                            Text(tr(R.string.extra_note, number), fontSize = 12.sp, color = AR.textTertiary)
                        }
                        Switch(extra, { extra = it })
                    }
                }
            },
            confirmButton = { TextButton({
                val n = parsed ?: return@TextButton
                editing = null
                // Send the name only when it was changed: an untouched online name must not become a hand-typed one.
                val newName = name.trim().takeIf { it != (ep.title ?: "") }
                scope.launch { runCatching { api.editEpisode(ep.id, n, extra, newName) }.onSuccess { loadEpisodes() }.onFailure { state.toast(it.message) } }
            }, enabled = parsed != null) { Text(tr(R.string.save)) } },
            dismissButton = { TextButton({ editing = null }) { Text(tr(R.string.cancel)) } },
        )
    }
    episodeToDelete?.let { ep ->
        AlertDialog(
            onDismissRequest = { episodeToDelete = null },
            title = { Text(tr(R.string.delete_episode_q)) },
            text = { Text(tr(R.string.delete_episode_note, ep.label)) },
            confirmButton = { TextButton({
                episodeToDelete = null
                scope.launch {
                    runCatching { api.deleteEpisode(ep.id) }
                        .onSuccess { episodes = episodes.filter { it.id != ep.id }; if (episodes.isEmpty()) series = null; state.refresh(); state.toast(tr(R.string.episode_deleted)) }
                        .onFailure { state.toast(it.message) }
                }
            }) { Text(tr(R.string.delete), color = AR.danger) } },
            dismissButton = { TextButton({ episodeToDelete = null }) { Text(tr(R.string.cancel)) } },
            containerColor = AR.surfaceStrong,
        )
    }
    if (confirmDeleteSeries) AlertDialog(
        onDismissRequest = { confirmDeleteSeries = false },
        title = { Text(tr(R.string.delete_series_q)) },
        text = { Text(tr(R.string.delete_series_note, title)) },
        confirmButton = { TextButton({
            confirmDeleteSeries = false
            series?.let { s -> scope.launch {
                runCatching { api.deleteSeries(s.id) }
                    .onSuccess { episodes = emptyList(); series = null; state.refresh(); state.toast(tr(R.string.series_deleted)) }
                    .onFailure { state.toast(it.message) }
            } }
        }) { Text(tr(R.string.delete_all), color = AR.danger) } },
        dismissButton = { TextButton({ confirmDeleteSeries = false }) { Text(tr(R.string.cancel)) } },
        containerColor = AR.surfaceStrong,
    )
    if (confirmRepair) AlertDialog(
        onDismissRequest = { confirmRepair = false },
        title = { Text(tr(R.string.repair_q)) },
        text = { Text(tr(R.string.repair_note, title)) },
        confirmButton = { TextButton({ confirmRepair = false; series?.let { s -> scope.launch {
            runCatching { api.repairSeries(s.id) }.onSuccess { state.toast(tr(R.string.repair_queued)) }.onFailure { state.toast(it.message) } } } }) {
            Text(tr(R.string.repair), color = AR.accent) } },
        dismissButton = { TextButton({ confirmRepair = false }) { Text(tr(R.string.cancel)) } },
        containerColor = AR.surfaceStrong,
    )
}

@Composable
private fun Banner(url: String?) {
    val zoom = remember { Animatable(1f) }
    LaunchedEffect(url) { zoom.animateTo(1.08f, tween(20_000, easing = LinearEasing)) }
    Box(Modifier.fillMaxWidth().height(300.dp)) {
        AsyncImage(url, null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value }.background(AR.surface))
        // Fades fully into the sheet so the title and the line under it never sit on a bright picture.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.4f to SheetBg.copy(alpha = .25f), 0.75f to SheetBg.copy(alpha = .85f), 1f to SheetBg)))
    }
}

@Composable
private fun MetaRow(media: Media?, series: Series?) {
    Row(Modifier.padding(top = 8.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val parts = listOfNotNull(
            (media?.year ?: series?.year)?.toString(), (media?.genres?.takeIf { it.isNotEmpty() } ?: series?.genreList)?.take(3)?.joinToString(" · ")?.ifBlank { null },
            (media?.episodes ?: series?.totalEpisodes)?.let { tr(R.string.n_episodes, it) }, media?.averageScore?.let { "★ $it%" },
        )
        Text(parts.joinToString(" · "), fontSize = 13.sp, color = AR.textSecondary, modifier = Modifier.weight(1f, false))
        if ((series?.episodeCount ?: 0) > 0) Badge(tr(R.string.on_server))
    }
    val at = media?.nextAiringAt
    val ep = media?.nextAiringEpisode
    if (at != null && ep != null) {
        val f = java.text.SimpleDateFormat("EEE d MMM, HH:mm", java.util.Locale.getDefault())
        Text(tr(R.string.next_airing, ep, f.format(java.util.Date(at * 1000))), fontSize = 13.sp, color = AR.teal,
            modifier = Modifier.padding(bottom = 10.dp))
    }
}

/** Status, episodes watched and rating of one title, on the list in use (AniList or MyAnimeList). */
@Composable
private fun ListStatusSheet(api: Api, mediaId: Int, total: Int?, entry: Entry?, onDismiss: () -> Unit, onError: (String?) -> Unit, onSaved: (Entry?) -> Unit) {
    val scope = rememberCoroutineScope()
    var cur by remember { mutableStateOf(entry) }
    var busy by remember { mutableStateOf(false) }
    val progress = cur?.progress ?: 0
    fun save(u: EntryUpdate) {
        busy = true
        scope.launch {
            runCatching { api.saveEntry(mediaId, u); api.entry(mediaId) }
                .onSuccess { cur = it; onSaved(it) }
                .onFailure { onError(if ((it as? ApiException)?.code == 409) tr(R.string.connect_list_profile) else it.message); onDismiss() }
            busy = false
        }
    }
    com.kurozetsubou.animeroll.ui.profiles.Sheet(tr(R.string.list_status), onDismiss) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr(R.string.episodes_watched), fontSize = 16.sp)
                total?.let { Text(tr(R.string.of_n, it), fontSize = 12.sp, color = AR.textTertiary) }
            }
            IconButton({ save(EntryUpdate(progress = progress - 1)) }, enabled = !busy && progress > 0) { Icon(Icons.Default.Remove, tr(R.string.one_less)) }
            Text("$progress", fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min = 32.dp), textAlign = TextAlign.Center)
            IconButton({ save(EntryUpdate(progress = progress + 1)) }, enabled = !busy && progress < (total ?: 9999)) { Icon(Icons.Default.Add, tr(R.string.one_more)) }
        }
        HorizontalDivider(color = AR.hairline)
        LIST_STATUSES.forEach { st ->
            Row(Modifier.fillMaxWidth().height(50.dp).clickable(enabled = !busy) { save(EntryUpdate(status = st)) }, verticalAlignment = Alignment.CenterVertically) {
                Text(listStatusLabel(st), fontSize = 16.sp, modifier = Modifier.weight(1f))
                if (st == cur?.status) Icon(Icons.Default.Check, null, tint = AR.accent)
            }
            HorizontalDivider(color = AR.hairline)
        }
        Text(tr(R.string.your_rating), fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        val score = Math.round(cur?.score ?: 0.0).toInt()
        (1..10).chunked(5).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { n ->
                    Box(Modifier.weight(1f).height(42.dp).clip(AR.chipShape).background(if (n == score) AR.accent else AR.surface)
                        .clickable(enabled = !busy && cur != null) { save(EntryUpdate(score = n)) }, Alignment.Center) {
                        Text("$n", fontWeight = FontWeight.Bold, color = if (n == score) AR.onAccent else if (cur == null) AR.textTertiary else Color.White)
                    }
                }
            }
        }
        if (score > 0) SecondaryButton(tr(R.string.remove_rating), null, small = true, ghost = true) { if (!busy) save(EntryUpdate(score = 0)) }
        if (cur == null) Text(tr(R.string.rating_hint), fontSize = 12.sp, color = AR.textTertiary)
    }
}

@Composable
private fun Description(text: String) {
    if (text.isBlank()) return
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 18.dp).animateContentSize(AR.motion()).clickable { expanded = !expanded }) {
        Text(text, fontSize = 14.sp, lineHeight = 21.sp, color = AR.textSecondary, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
        if (!expanded) Text(tr(R.string.more_text), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AR.textSecondary)
    }
}

/** "⬇ Scarica E3" on the device, showing progress while it downloads. */
@Composable
private fun DeviceDownloadButton(state: AppState, ep: Episode, series: Series, tick: Int) {
    val view = LocalView.current
    val item = state.offline.item(ep.id)
    val st = remember(item, tick) { item?.let { state.offline.state(it) } }
    val label = when {
        item == null -> tr(R.string.download_e, ep.label)
        st?.done == true -> tr(R.string.e_on_device, ep.label)
        st?.failed == true -> tr(R.string.download_failed)
        else -> tr(R.string.downloading_e, ep.label, ((st?.progress ?: 0f) * 100).toInt())
    }
    SecondaryButton(label, if (st?.done == true) Icons.Default.DownloadDone else Icons.Default.Download, Modifier.fillMaxWidth(),
        progress = st?.takeIf { !it.done && !it.failed }?.progress) {
        if (item == null) { view.tick(); startDeviceDownload(state, ep, series) }
        else if (st?.failed == true) { state.offline.delete(item); startDeviceDownload(state, ep, series) }
    }
}

fun startDeviceDownload(state: AppState, ep: Episode, series: Series) = state.scope.launch {
    runCatching {
        val info = state.api.stream(ep.id)
        state.offline.download(info.downloadUrl, ep, series)
        state.offline.saveSubtitles(ep.id, info.subtitles)
    }.onSuccess { state.toast(tr(R.string.device_download_started)) }.onFailure { state.toast(it.message) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeRow(state: AppState, ep: Episode, series: Series, all: List<Episode>, tick: Int, alProgress: Int, onDelete: () -> Unit, onMove: () -> Unit, onEdit: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    var menu by remember { mutableStateOf(false) }
    val item = state.offline.item(ep.id)
    val st = remember(item, tick) { item?.let { state.offline.state(it) } }
    val dur = ep.durationSeconds ?: 0.0
    val p = if (dur > 0) ((ep.positionSeconds ?: 0.0) / dur).toFloat() else 0f
    val seen = ep.completed || (!ep.isExtra && ep.number <= alProgress)
    Box {
        Row(Modifier.fillMaxWidth().combinedClickable(onLongClick = { menu = true }) { state.play(ep, series, all) }
            .padding(horizontal = AR.side, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(if (seen) AR.accentSoft else AR.surface), Alignment.Center) {
                if (seen) Icon(Icons.Default.Check, null, tint = AR.accent, modifier = Modifier.size(18.dp))
                else Text(ep.label, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = AR.display, color = AR.textSecondary)
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(ep.title ?: tr(R.string.episode_n, ep.label), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(ep.durationSeconds?.let { "${(it / 60).toInt()} min" }, ep.sizeBytes?.takeIf { it > 0 }?.fileSize(), ep.source?.replaceFirstChar { c -> c.uppercase() })
                Text(meta.joinToString(" · "), fontSize = 12.sp, color = AR.textTertiary)
                if (p > 0f && !ep.completed) LinearProgressIndicator({ p.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp).clip(CircleShape),
                    color = AR.accent, trackColor = Color.White.copy(alpha = .16f))
            }
            Box(Modifier.size(40.dp).clip(CircleShape).clickable {
                if (item == null) { view.tick(); startDeviceDownload(state, ep, series) } else menu = true
            }, Alignment.Center) {
                when {
                    item == null -> Icon(Icons.Default.Download, tr(R.string.download_to_device), tint = Color.White)
                    st?.done == true -> Icon(Icons.Default.DownloadDone, tr(R.string.on_device), tint = AR.accent)
                    st?.failed == true -> Icon(Icons.Default.ErrorOutline, tr(R.string.failed), tint = AR.danger)
                    else -> CircularProgressIndicator({ st?.progress ?: 0f }, Modifier.size(24.dp), color = AR.accent, strokeWidth = 2.5.dp, trackColor = AR.surfaceStrong)
                }
            }
        }
        HorizontalDivider(Modifier.align(Alignment.BottomCenter).padding(horizontal = AR.side), color = AR.hairline)
        DropdownMenu(menu, { menu = false }, Modifier.background(AR.surfaceStrong)) {
            DropdownMenuItem({ Text(tr(R.string.repair_on_server)) }, leadingIcon = { Icon(Icons.Default.Build, null) }, onClick = {
                menu = false
                state.scope.launch { runCatching { state.api.repairEpisode(ep.id) }.onSuccess { state.toast(tr(R.string.repair_queued)) }.onFailure { state.toast(it.message) } }
            })
            DropdownMenuItem({ Text(tr(R.string.open_with)) }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) }, onClick = {
                menu = false
                if (item != null && st?.done == true) state.offline.openWith(item)
                else state.scope.launch { runCatching { openUrlWith(context, state.api.stream(ep.id).url) }.onFailure { state.toast(it.message) } }
            })
            DropdownMenuItem({ Text(tr(R.string.edit_number_menu)) }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menu = false; onEdit() })
            DropdownMenuItem({ Text(tr(R.string.delete_from_server), color = AR.danger) }, leadingIcon = { Icon(Icons.Default.DeleteForever, null, tint = AR.danger) }, onClick = { menu = false; onDelete() })
            if (item != null) DropdownMenuItem({ Text(tr(R.string.delete_from_device)) }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = {
                menu = false; state.offline.delete(item)
            })
        }
    }
}

private data class Similar(val title: String, val poster: String?, val aniListId: Int?, val seriesId: Int?, val relation: String? = null)

@Composable
private fun SimilarRow(state: AppState, row: List<Similar>) {
    Row(Modifier.fillMaxWidth().offset(y = (-40).dp).padding(horizontal = AR.side).padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(AR.posterGap)) {
        row.forEach { s -> Box(Modifier.weight(1f)) { Poster(s.title, s.poster, width = null, meta = s.relation) { state.openDetail(s.aniListId, s.seriesId) } } }
        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** AniList's recommendations; titles we already have on the server open their server page. */
private suspend fun similarTitles(state: AppState, aniListId: Int?): List<Similar> {
    if (aniListId == null) return emptyList()
    val rec = runCatching { state.api.recommendations(aniListId) }.getOrDefault(emptyList())
    val rel = runCatching { state.api.relations(aniListId) }.getOrDefault(emptyList())
    val nas = state.library.mapNotNull { s -> s.aniListId?.let { it to s } }.toMap()
    fun pick(m: Media, relation: String?) = nas[m.id]?.let { Similar(it.title, it.posterUrl, it.aniListId, it.id, relation) } ?: Similar(m.title, m.coverUrl, m.id, null, relation)
    // Related titles first (with their relation), then the recommendations that are not already among them.
    val related = rel.map { pick(it.media, it.relation) }
    val relatedIds = rel.map { it.media.id }.toSet()
    return related + rec.filter { it.id != aniListId && it.id !in relatedIds }.map { pick(it, null) }
}


/** "Move to another series": pick the right AniList title (e.g. the correct season); files, subtitles and progress follow. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoveSheet(api: Api, eps: List<Episode>, fromTitle: String, onDismiss: () -> Unit, onDone: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(fromTitle) }
    var results by remember { mutableStateOf(emptyList<Media>()) }
    var picked by remember { mutableStateOf<Media?>(null) }
    var offset by remember { mutableStateOf("0") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        delay(350)
        if (query.length > 1) results = runCatching { api.search(query) }.getOrDefault(emptyList())
    }
    val shift = offset.replace(",", ".").toDoubleOrNull() ?: 0.0
    ModalBottomSheet(onDismiss, containerColor = AR.surfaceStrong, shape = AR.sheetShape) {
        Column(Modifier.padding(horizontal = 20.dp).fillMaxHeight(0.85f).verticalScroll(rememberScrollState()).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr(R.string.move_to_other), fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = AR.display)
            Text(if (eps.size == 1) tr(R.string.moving_what_one, eps[0].label, fromTitle) else tr(R.string.moving_what_many, eps.size, fromTitle), fontSize = 13.sp, color = AR.textSecondary)
            val p = picked
            if (p == null) {
                OutlinedTextField(query, { query = it }, label = { Text(tr(R.string.move_search)) }, singleLine = true, shape = AR.cardShape, modifier = Modifier.fillMaxWidth())
                results.forEach { m ->
                    Column(Modifier.fillMaxWidth().clickable { picked = m }.padding(vertical = 10.dp)) {
                        Text(m.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        Text(listOfNotNull(m.year?.toString(), m.format, m.episodes?.let { "$it ep" }).joinToString(" · "), fontSize = 12.sp, color = AR.textTertiary)
                    }
                    HorizontalDivider(color = AR.hairline)
                }
            } else {
                Text(p.title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(offset, { offset = it }, label = { Text(tr(R.string.move_shift)) }, singleLine = true, shape = AR.cardShape, modifier = Modifier.fillMaxWidth())
                Text(tr(R.string.move_example) +
                    (if (eps.size == 1) " " + tr(R.string.becomes, eps[0].label, (eps[0].number + shift).let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }) else ""),
                    fontSize = 12.sp, color = AR.textTertiary)
                error?.let { Text(it, color = AR.danger, fontSize = 13.sp) }
                PrimaryButton(if (busy) tr(R.string.moving) else tr(R.string.move_to_title, p.title), null, Modifier.fillMaxWidth(), enabled = !busy) {
                    busy = true; error = null
                    scope.launch {
                        runCatching { api.moveEpisodes(eps.map { it.id }, p.id, shift) }
                            .onSuccess { onDone(it.seriesId) }.onFailure { error = it.message; busy = false }
                    }
                }
                SecondaryButton(tr(R.string.choose_other), null, Modifier.fillMaxWidth(), ghost = true) { picked = null }
            }
        }
    }
}

/** "Edit info": fixes title, description, poster, banner and AniList link; "Aggiorna da AniList" re-reads them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditSeriesSheet(api: Api, s: Series, onDismiss: () -> Unit, onDone: (Series, Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var title by remember(s.id) { mutableStateOf(s.title) }
    var alId by remember(s.id) { mutableStateOf(s.aniListId?.toString() ?: "") }
    var poster by remember(s.id) { mutableStateOf(s.posterUrl ?: "") }
    var banner by remember(s.id) { mutableStateOf(s.bannerUrl ?: "") }
    var desc by remember(s.id) { mutableStateOf(s.description ?: "") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val newId = alId.trim().ifEmpty { "0" }.toIntOrNull()
    fun save(refresh: Boolean) {
        val id = newId ?: return
        busy = true; err = null
        scope.launch {
            runCatching {
                api.editSeries(s.id, SeriesEdit(title, desc, poster, banner, aniListId = id.takeIf { it != (s.aniListId ?: 0) }, refreshFromAniList = refresh))
            }.onSuccess { onDone(it, id != (s.aniListId ?: 0)) }.onFailure { err = it.message }
            busy = false
        }
    }
    ModalBottomSheet(onDismiss, containerColor = AR.surfaceStrong, shape = AR.sheetShape) {
        Column(Modifier.padding(horizontal = 20.dp).fillMaxHeight(0.9f).verticalScroll(rememberScrollState()).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr(R.string.edit_info), fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = AR.display)
            OutlinedTextField(title, { title = it }, label = { Text(tr(R.string.title)) }, shape = AR.cardShape, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(alId, { alId = it }, label = { Text(tr(R.string.anilist_id_hint)) }, singleLine = true, shape = AR.cardShape,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(poster, { poster = it }, label = { Text(tr(R.string.poster_url)) }, shape = AR.cardShape, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(banner, { banner = it }, label = { Text(tr(R.string.banner_url)) }, shape = AR.cardShape, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(desc, { desc = it }, label = { Text(tr(R.string.description)) }, minLines = 3, maxLines = 8, shape = AR.cardShape, modifier = Modifier.fillMaxWidth())
            err?.let { Text(it, color = AR.danger, fontSize = 13.sp) }
            PrimaryButton(tr(R.string.save), Icons.Default.Check, Modifier.fillMaxWidth()) { if (!busy && title.isNotBlank() && newId != null) save(false) }
            SecondaryButton(tr(R.string.save_refresh), Icons.Default.Refresh, Modifier.fillMaxWidth()) { if (!busy && (newId ?: 0) > 0) save(true) }
            Text(tr(R.string.refresh_note), fontSize = 12.sp, color = AR.textTertiary)
        }
    }
}
