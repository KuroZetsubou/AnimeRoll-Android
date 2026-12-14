package com.kurozetsubou.animeroll.ui.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kurozetsubou.animeroll.*
import com.kurozetsubou.animeroll.R
import com.kurozetsubou.animeroll.ui.theme.AR
import kotlinx.coroutines.launch

/** Takes the names of the episodes from AniList, MyAnimeList or Crunchyroll; names typed by hand are kept. */
@Composable
fun EpisodeNamesDialog(api: Api, series: Series, title: String, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var crunchyroll by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf(title) }
    var results by remember { mutableStateOf<List<SourceResult>?>(null) }
    var seasons by remember { mutableStateOf<List<String>?>(null) }
    var seriesRef by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { crunchyroll = runCatching { api.providers() }.getOrNull()?.any { it.id == "crunchyroll" && it.enabled } == true }

    val updatedText = tr(R.string.names_updated)
    val missingText = tr(R.string.names_missing)
    fun run(action: suspend () -> Unit) {
        busy = true; message = null
        scope.launch { runCatching { action() }.onFailure { message = it.message }; busy = false }
    }
    fun fetch(source: String, ref: String? = null, season: String? = null) = run {
        val r = api.episodeNames(series.id, source, ref, season)
        if (r.seasons != null) { seriesRef = ref ?: ""; seasons = r.seasons }
        else {
            seasons = null; results = null
            val list = r.missing.joinToString(", ") { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }
            message = updatedText.format(r.updated) + if (r.missing.isEmpty()) "" else " " + missingText.format(list)
            onChanged()
        }
    }
    fun search() = run { seasons = null; results = api.sourceSearch("crunchyroll", query) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.episode_names)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr(R.string.episode_names_note), fontSize = 13.sp, color = AR.textSecondary)
                OutlinedButton({ fetch("anilist") }, Modifier.fillMaxWidth(), enabled = !busy && series.aniListId != null) { Text(tr(R.string.from_source, "AniList")) }
                OutlinedButton({ fetch("mal") }, Modifier.fillMaxWidth(), enabled = !busy && series.aniListId != null) { Text(tr(R.string.from_source, "MyAnimeList")) }
                if (crunchyroll) OutlinedButton({ search() }, Modifier.fillMaxWidth(), enabled = !busy) { Text(tr(R.string.from_source, "Crunchyroll")) }
                val options = seasons
                val found = results
                if (options != null) {
                    Text(tr(R.string.which_season), fontWeight = FontWeight.SemiBold)
                    options.forEach { s -> Text(s, Modifier.fillMaxWidth().clickable(enabled = !busy) { fetch("crunchyroll", seriesRef, s) }.padding(vertical = 10.dp)) }
                } else if (found != null) {
                    OutlinedTextField(query, { query = it }, singleLine = true, shape = AR.cardShape,
                        trailingIcon = { TextButton({ search() }, enabled = !busy) { Text(tr(R.string.search)) } })
                    if (found.isEmpty() && !busy) Text(tr(R.string.no_results), color = AR.textTertiary)
                    found.forEach { r -> Text(r.title, Modifier.fillMaxWidth().clickable(enabled = !busy) { fetch("crunchyroll", r.ref) }.padding(vertical = 10.dp)) }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = AR.accent)
                message?.let { Text(it, fontSize = 13.sp) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(tr(R.string.close)) } },
    )
}
