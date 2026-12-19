package com.kurozetsubou.animeroll.ui.detail

import com.kurozetsubou.animeroll.R

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kurozetsubou.animeroll.*
import com.kurozetsubou.animeroll.ui.components.*
import com.kurozetsubou.animeroll.ui.theme.AR
import kotlinx.coroutines.launch

/** "Find episodes": guided sheet. 1 Fonte, 2 Cerca (or a manual link), 3 Risultati → episodes → Scarica on the server.
 *  It stays open after sending, so more can be queued without starting over. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesSheet(api: Api, title: String, aniListId: Int?, seriesId: Int?, onDownloads: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var providers by remember { mutableStateOf(emptyList<Provider>()) }
    var provider by remember { mutableStateOf<Provider?>(null) }
    var query by remember { mutableStateOf(title) }
    var searchTick by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf(emptyList<SourceResult>()) }
    var picked by remember { mutableStateOf<SourceResult?>(null) }
    var episodes by remember { mutableStateOf(emptyList<SourceEpisode>()) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableIntStateOf(0) }
    var link by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var subtitleNote by remember { mutableStateOf<String?>(null) }
    var subSeason by remember { mutableStateOf<String?>(null) }             // season of the source that matches this series
    var subTarget by remember { mutableStateOf<Int?>(null) }                // library episode that gets one source episode's subtitles
    var libEpisodes by remember { mutableStateOf(emptyList<Episode>()) }
    var targetMenu by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var queued by remember { mutableStateOf(emptySet<String>()) }          // "source|ref" already on the server's queue
    var keywords by remember { mutableStateOf(emptyMap<String, String>()) } // words used last time, by source
    var typed by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf<String?>(null) }              // words behind the results on screen

    LaunchedEffect(Unit) {
        keywords = runCatching { api.searchKeywords(title, aniListId) }.getOrDefault(emptyMap())
        queued = runCatching { api.jobs() }.getOrDefault(emptyList())
            .filter { it.status in setOf("Queued", "Running", "PostProcessing", "Paused") }.map { "${it.source}|${it.sourceRef}" }.toSet()
        providers = runCatching { api.providers() }.getOrDefault(emptyList()).filter { it.enabled }
        provider = providers.firstOrNull()
        if (providers.isEmpty()) error = tr(R.string.no_active_source)
    }
    fun isQueued(ref: String) = "${provider?.id}|$ref" in queued
    fun toggle(ref: String) { selected = if (ref in selected) selected - ref else selected + ref }
    fun chooseProvider(p: Provider) {
        if (p == provider) return
        provider = p; selected = emptySet(); subtitleNote = null; error = null
    }
    LaunchedEffect(provider) {
        val p = provider ?: return@LaunchedEffect
        query = keywords[p.id] ?: typed ?: title
        searchTick++
    }
    LaunchedEffect(searchTick) {
        val p = provider ?: return@LaunchedEffect
        picked = null; episodes = emptyList(); results = emptyList()
        if (!p.canSearch) return@LaunchedEffect
        // Sources without episode lists keep the selection: results can be added from several searches.
        if (p.canListEpisodes) selected = emptySet()
        searched = query
        searching = true
        results = runCatching { api.sourceSearch(p.id, query) }.onFailure { error = it.message }.getOrDefault(emptyList())
        searching = false
    }
    suspend fun send(p: Provider, items: List<DownloadItem>, alHint: Int?) {
        if (sending || items.isEmpty()) return
        sending = true; error = null
        val words = if (p.canSearch) searched else null
        runCatching { api.sendToNas(DownloadRequest(p.id, title, aniListId ?: alHint, items, words)) }
            .onSuccess {
                if (words != null) keywords = keywords + (p.id to words)
                queued = queued + items.map { "${p.id}|${it.sourceRef}" }
                sent += items.size; selected = emptySet(); link = ""; number = ""
            }.onFailure { error = it.message }
        sending = false
    }
    val manual = provider?.canSearch == false

    ModalBottomSheet(onDismiss, containerColor = Color(0xFF15151D).copy(alpha = .98f), shape = AR.sheetShape) {
        Column(Modifier.padding(horizontal = 20.dp).fillMaxHeight(0.88f).verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text(tr(R.string.find_episodes), fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = AR.display)
            Text(title, fontSize = 13.sp, color = AR.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)

            StepLabel(1, tr(R.string.source))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                providers.forEach { p -> ArChip(p.name, p == provider) { chooseProvider(p) } }
            }
            provider?.hint?.let { Text(it, fontSize = 12.sp, color = AR.textSecondary, modifier = Modifier.padding(top = 8.dp)) }

            if (manual) {
                StepLabel(2, tr(R.string.link_or_ref))
                Field(link, { link = it }, tr(R.string.link_hint))
                Spacer(Modifier.height(10.dp))
                Field(number, { number = it }, tr(R.string.episode_number_opt))
            } else {
                StepLabel(2, tr(R.string.search))
                OutlinedTextField(query, { query = it; typed = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(50),
                    leadingIcon = { Icon(Icons.Default.Search, null) }, placeholder = { Text(tr(R.string.title_to_search)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { searchTick++ },
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = AR.accent, unfocusedBorderColor = AR.hairline,
                        focusedContainerColor = AR.surface, unfocusedContainerColor = AR.surface))
                if (query != title) {
                    TextButton({ query = title; typed = title; searchTick++ }) { Text(tr(R.string.search_series_title), color = AR.accent) }
                }
                val p = picked
                if (p == null) {
                    val multi = provider?.canListEpisodes == false
                    StepLabel(3, tr(R.string.results))
                    if (searching) LinearProgressIndicator(Modifier.fillMaxWidth(), color = AR.accent, trackColor = AR.surface)
                    else if (results.isEmpty()) Text(tr(R.string.no_results), color = AR.textSecondary, fontSize = 14.sp)
                    if (multi && selected.isNotEmpty()) {
                        TextButton({ selected = emptySet() }) { Text(tr(R.string.none), color = AR.accent) }
                    }
                    results.forEach { r ->
                        if (multi) {
                            PickRow(r.title, r.subtitle, r.ref in selected, isQueued(r.ref)) { toggle(r.ref) }
                        } else Row(Modifier.fillMaxWidth().clickable {
                            val pr = provider ?: return@clickable
                            picked = r; searching = true; subSeason = null; subTarget = null; subtitleNote = null
                            scope.launch {
                                if (seriesId != null && libEpisodes.isEmpty()) libEpisodes = runCatching { api.episodes(seriesId) }.getOrDefault(emptyList()).filterNot { it.isExtra }
                                episodes = runCatching { api.sourceEpisodes(pr.id, r.ref) }.onFailure { error = it.message }.getOrDefault(emptyList())
                                selected = episodes.map { it.ref }.filterNot { isQueued(it) }.toSet(); searching = false
                            }
                        }.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                r.subtitle?.let { Text(it, fontSize = 12.sp, color = AR.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = AR.textTertiary)
                        }
                        HorizontalDivider(color = AR.hairline)
                    }
                } else {
                    Row(Modifier.padding(top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(22.dp).clip(androidx.compose.foundation.shape.CircleShape).background(AR.accent), Alignment.Center) {
                            Text("3", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, fontFamily = AR.display, color = AR.onAccent)
                        }
                        Text(p.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 10.dp))
                        Text(tr(R.string.all), color = AR.accent, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { selected = episodes.map { it.ref }.filterNot { isQueued(it) }.toSet() }.padding(8.dp))
                        Text(tr(R.string.none), color = AR.accent, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { selected = emptySet() }.padding(8.dp))
                    }
                    if (searching) LinearProgressIndicator(Modifier.fillMaxWidth(), color = AR.accent, trackColor = AR.surface)
                    val seasons = episodes.mapNotNull { it.extra?.get("season") }.distinct()
                    val subs = provider?.canSubtitles == true && seriesId != null
                    if (subs) {
                        if (seasons.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            seasons.forEach { s -> ArChip(s, selected = s == subSeason) { subSeason = if (s == subSeason) null else s } }
                        }
                        Text(tr(R.string.subs_single_title), color = AR.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                        Box {
                            ArChip(libEpisodes.firstOrNull { it.id == subTarget }?.let { tr(R.string.subs_episode_n, it.label) } ?: tr(R.string.subs_none), selected = subTarget != null) { targetMenu = true }
                            DropdownMenu(targetMenu, { targetMenu = false }) {
                                DropdownMenuItem(text = { Text(tr(R.string.subs_none)) }, onClick = { subTarget = null; targetMenu = false })
                                libEpisodes.forEach { le -> DropdownMenuItem(text = { Text(tr(R.string.subs_episode_n, le.label)) }, onClick = { subTarget = le.id; targetMenu = false }) }
                            }
                        }
                    }
                    episodes.filter { !subs || subSeason == null || it.extra?.get("season") == subSeason }.forEach { e ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { PickRow(e.title, null, e.ref in selected, isQueued(e.ref)) { toggle(e.ref) } }
                            val target = subTarget
                            if (subs && target != null) IconButton({
                                val p0 = provider ?: return@IconButton
                                subtitleNote = tr(R.string.sending)
                                scope.launch {
                                    subtitleNote = runCatching { api.refreshSubtitles(seriesId!!, p0.id, p.ref, episodeId = target, episodeRef = e.ref) }
                                        .map { tr(R.string.subs_queued_one) }.getOrElse { it.message }
                                }
                            }) { Icon(Icons.Default.ClosedCaption, tr(R.string.subs_use_these), tint = AR.accent) }
                        }
                    }
                    TextButton({ picked = null; selected = emptySet() }) { Text(tr(R.string.back_results), color = AR.textSecondary) }
                }
            }
            error?.let { Text(it, color = AR.danger, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }

            if (!manual && picked != null && provider?.canSubtitles == true && seriesId != null) {
                SecondaryButton(tr(R.string.update_subs_only), Icons.Default.ClosedCaption, Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    val p = provider ?: return@SecondaryButton
                    val ref = picked?.ref ?: return@SecondaryButton
                    if (episodes.mapNotNull { it.extra?.get("season") }.distinct().size > 1 && subSeason == null) { subtitleNote = tr(R.string.subs_pick_season); return@SecondaryButton }
                    subtitleNote = tr(R.string.sending)
                    scope.launch {
                        subtitleNote = runCatching { api.refreshSubtitles(seriesId, p.id, ref, season = subSeason) }
                            .map { r -> tr(R.string.subs_queued, r.queued, if (r.notFound.isEmpty()) "" else tr(R.string.subs_not_found, p.name, r.notFound.joinToString(", ") { n -> if (n % 1.0 == 0.0) n.toInt().toString() else n.toString() })) }
                            .getOrElse { it.message }
                    }
                }
                subtitleNote?.let { Text(it, color = AR.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
            }

            if (sent > 0) {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, null, tint = AR.accent, modifier = Modifier.size(20.dp))
                    Text(tr(R.string.sent_downloads, sent), fontSize = 13.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    TextButton({ onDownloads(); onDismiss() }) { Text(tr(R.string.go_downloads), color = AR.accent) }
                }
            }
            val count = if (manual) (if (link.isNotBlank()) 1 else 0) else selected.size
            PrimaryButton(tr(R.string.download_to_server, count), Icons.Default.Download, Modifier.fillMaxWidth().padding(top = 20.dp), enabled = count > 0 && !sending) {
                val p = provider ?: return@PrimaryButton
                scope.launch {
                    if (manual) send(p, listOf(DownloadItem(link.trim(), number.replace(",", ".").toDoubleOrNull())), null)
                    else if (picked == null) send(p, selected.map { DownloadItem(it) }, null)
                    else {
                        val items = episodes.filter { it.ref in selected }.map { DownloadItem(it.ref, it.number) }
                        send(p, items, episodes.firstOrNull()?.extra?.get("anilistId")?.toIntOrNull())
                    }
                }
            }
        }
    }
}

/** A row with a checkbox; what the server already has in its queue is shown and can't be picked again. */
@Composable
private fun PickRow(title: String, detail: String?, selected: Boolean, queued: Boolean, onToggle: () -> Unit) {
    val on = selected && !queued
    Row(Modifier.fillMaxWidth().clickable(enabled = !queued, onClick = onToggle).heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp).alpha(if (queued) 0.4f else 1f).clip(RoundedCornerShape(6.dp)).background(if (on || queued) AR.accent else Color.Transparent)
            .border(1.5.dp, if (on || queued) AR.accent else AR.borderStrong, RoundedCornerShape(6.dp)), Alignment.Center) {
            if (on || queued) Icon(Icons.Default.Check, null, tint = AR.onAccent, modifier = Modifier.size(16.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, maxLines = if (detail == null) 1 else 3, overflow = TextOverflow.Ellipsis)
            detail?.let { Text(it, fontSize = 12.sp, color = AR.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (queued) Text(tr(R.string.queued), fontSize = 12.sp, color = AR.textTertiary)
    }
    HorizontalDivider(color = AR.hairline)
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, hint: String) {
    OutlinedTextField(value, onChange, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = AR.cardShape, placeholder = { Text(hint) },
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = AR.accent, unfocusedBorderColor = AR.hairline,
            focusedContainerColor = AR.surface, unfocusedContainerColor = AR.surface))
}
