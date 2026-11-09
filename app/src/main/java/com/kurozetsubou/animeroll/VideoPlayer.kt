package com.kurozetsubou.animeroll

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import io.github.peerless2012.ass.media.type.AssRenderType
import io.github.peerless2012.ass.media.kt.buildWithAssSupport
import com.kurozetsubou.animeroll.ui.PlayRequest
import com.kurozetsubou.animeroll.ui.components.PrimaryButton
import com.kurozetsubou.animeroll.ui.theme.AR
import com.kurozetsubou.animeroll.ui.theme.tick
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * ExoPlayer full screen with AnimeRoll controls; reports progress every 15 s (the server syncs AniList at 85%).
 * Behaviour (subtitles, resume, progress) is the same as before the restyle.
 */
@Composable
fun VideoPlayer(req: PlayRequest, onProgress: (Double, Double?) -> Unit, onNext: (() -> Unit)?, onClose: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    // libass draws into the PlayerView's SubtitleView: without handing it over, ASS tracks are selected but never shown.
    val playerView = remember { PlayerView(context).apply { useController = false; setShutterBackgroundColor(android.graphics.Color.BLACK) } }
    val player = remember {
        // WebVTT sidecars from the server: ExoPlayer keeps them in sync and shows overlapping lines.
        val subtitles = req.subtitles
        val chosen = pickSubtitle(subtitles)
        val tracks = subtitles.map { s ->
            // ASS tracks go to libass with the original file (fonts embedded by the server); the rest stay WebVTT.
            val ass = s.assUrl?.let { if (it.startsWith("file:")) it else it + (if ('?' in it) "&" else "?") + "embed=1" }
            MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(ass ?: s.url))
                .setMimeType(if (ass != null) MimeTypes.TEXT_SSA else MimeTypes.TEXT_VTT)
                .setId((128 + s.index).toString())
                .setLanguage(s.language)
                .setLabel(s.label)
                .setSelectionFlags(if (s == chosen) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }
        ExoPlayer.Builder(context).buildWithAssSupport(context, AssRenderType.OVERLAY_CANVAS, subtitleView = playerView.subtitleView).apply {
            setMediaItem(MediaItem.Builder().setUri(req.url).setSubtitleConfigurations(tracks).build())
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredTextLanguage(chosen?.language ?: Locale.getDefault().language)
                .also { b -> context.getSharedPreferences("player", Context.MODE_PRIVATE).getString("audioLanguage", null)?.let { b.setPreferredAudioLanguage(it) } }
                .setIgnoredTextSelectionFlags(0)
                .build()
            prepare()
            req.resumeAt?.takeIf { it > 5 }?.let { seekTo((it * 1000).toLong()) }
            playWhenReady = true
        }
    }
    fun report() {
        if (player.currentPosition > 1000) onProgress(player.currentPosition / 1000.0, player.duration.takeIf { it > 0 }?.div(1000.0))
    }
    LaunchedEffect(player) { while (true) { delay(15_000); if (player.isPlaying) report() } }
    DisposableEffect(player) { onDispose { report(); player.release() } }
    BackHandler { onClose() }

    // Landscape + immersive while playing.
    DisposableEffect(Unit) {
        val activity = context as? Activity
        val window = activity?.window
        val prev = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val ctl = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        ctl?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctl?.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = true
        onDispose {
            ctl?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = prev ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            view.keepScreenOn = false
        }
    }

    var playing by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var textTracks by remember { mutableStateOf<List<Tracks.Group>>(emptyList()) }
    var audioTracks by remember { mutableStateOf<List<Tracks.Group>>(emptyList()) }
    var controls by remember { mutableStateOf(true) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying || player.playWhenReady }
            override fun onPlaybackStateChanged(state: Int) { buffering = state == Player.STATE_BUFFERING }
            override fun onTracksChanged(tracks: Tracks) {
                textTracks = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                audioTracks = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition; duration = player.duration.coerceAtLeast(0)
            playing = player.playWhenReady
            if (controls && player.isPlaying && System.currentTimeMillis() - lastTouch > 3500) controls = false
            delay(400)
        }
    }
    fun touch() { lastTouch = System.currentTimeMillis() }
    val nearEnd = duration > 0 && (duration - position < 90_000 || position.toFloat() / duration > 0.92f)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ playerView.also { it.player = player } }, Modifier.fillMaxSize())
        // Tap anywhere: show / hide the controls.
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { controls = !controls; touch() })

        if (buffering) CircularProgressIndicator(Modifier.align(Alignment.Center).size(56.dp), color = AR.accent)

        AnimatedVisibility(controls, enter = fadeIn(AR.motion(250)), exit = fadeOut(AR.motion(300))) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .7f), 0.3f to Color.Transparent,
                0.7f to Color.Transparent, 1f to Color.Black.copy(alpha = .8f)))) {
                // Title top-left, subtitles top-right.
                Row(Modifier.fillMaxWidth().safeDrawingPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr(R.string.close), tint = Color.White) }
                    Column(Modifier.weight(1f)) {
                        Text(req.series.title, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, fontFamily = AR.display, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(tr(R.string.episode_n, req.episode.label) + (req.episode.title?.let { " · $it" } ?: "") + (if (req.local) tr(R.string.on_device_suffix) else ""),
                            fontSize = 13.sp, color = AR.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (audioTracks.size > 1) AudioMenu(player, audioTracks) { touch() }
                    if (textTracks.isNotEmpty()) SubtitleMenu(player, textTracks) { touch() }
                }
                // Centre: ⏪10 ▶ ⏩10
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundIcon(Icons.Default.Replay10, tr(R.string.back_10), 56) { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)); touch() }
                    RoundIcon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) tr(R.string.pause) else tr(R.string.play), 76, accent = true) {
                        view.tick(); if (player.playWhenReady) player.pause() else player.play(); playing = player.playWhenReady; touch()
                    }
                    RoundIcon(Icons.Default.Forward10, tr(R.string.forward_10), 56) { player.seekTo(player.currentPosition + 10_000); touch() }
                }
                // Bottom: seek bar in accent.
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    val shown = seeking ?: if (duration > 0) position.toFloat() / duration else 0f
                    Slider(shown, { seeking = it; touch() }, onValueChangeFinished = {
                        seeking?.let { player.seekTo((it * duration).toLong()) }; seeking = null
                    }, colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = AR.accent, inactiveTrackColor = Color.White.copy(alpha = .22f)))
                    Row {
                        Text(fmt((shown * duration).toLong()), fontSize = 12.sp, color = Color.White)
                        Spacer(Modifier.weight(1f))
                        Text("-" + fmt((duration - (shown * duration).toLong()).coerceAtLeast(0)), fontSize = 12.sp, color = Color.White)
                    }
                }
            }
        }

        // "Skip intro" at the start (jumps 85 s), "Next episode" card near the end.
        val glass = Brush.verticalGradient(listOf(Color.White.copy(alpha = .22f), Color.White.copy(alpha = .10f)))
        if (position < 150_000 && duration > 300_000) {
            Row(Modifier.align(Alignment.BottomStart).safeDrawingPadding().padding(start = 24.dp, bottom = if (controls) 96.dp else 28.dp)
                .height(40.dp).clip(AR.buttonShape).background(glass).clickable { view.tick(); player.seekTo(player.currentPosition + 85_000); touch() }
                .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.FastForward, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr(R.string.skip_intro), color = Color.White, fontWeight = FontWeight.Bold, fontFamily = AR.display, fontSize = 14.sp)
            }
        }
        val nxt = req.next
        if (onNext != null && nxt != null && nearEnd) {
            Row(Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(end = 24.dp, bottom = if (controls) 96.dp else 28.dp)
                .clip(AR.cardShape).background(glass).padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.padding(end = 12.dp)) {
                    Text(tr(R.string.next_episode), fontSize = 11.sp, color = AR.textSecondary)
                    Text("E${nxt.label}${nxt.title?.let { " · $it" } ?: ""}", fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 200.dp))
                }
                PrimaryButton(tr(R.string.start), null, small = true) { view.tick(); report(); onNext() }
            }
        }
    }
}

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, size: Int, accent: Boolean = false, onClick: () -> Unit) {
    val base = if (accent) Modifier.shadow(20.dp, CircleShape, ambientColor = AR.accent, spotColor = AR.accent).background(AR.accent, CircleShape)
    else Modifier.background(Brush.verticalGradient(listOf(Color.White.copy(alpha = .22f), Color.White.copy(alpha = .10f))), CircleShape)
    Box(Modifier.size(size.dp).then(base).clip(CircleShape).clickable(onClick = onClick), Alignment.Center) {
        Icon(icon, label, tint = if (accent) AR.onAccent else Color.White, modifier = Modifier.size((size * (if (accent) 0.5f else 0.55f)).dp))
    }
}

private fun audioLabel(f: androidx.media3.common.Format, index: Int): String {
    val lang = f.language?.takeIf { it != "und" }?.let { runCatching { Locale.forLanguageTag(it).getDisplayLanguage(Locale.getDefault()).replaceFirstChar { c -> c.uppercase() } }.getOrNull() }
    return f.label ?: lang ?: tr(R.string.track_n, index + 1)
}

/** Dub picker for episodes with several audio tracks; the choice is remembered for the next episodes. */
@Composable
private fun AudioMenu(player: ExoPlayer, groups: List<Tracks.Group>, onUse: () -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true; onUse() }) { Icon(Icons.Default.GraphicEq, tr(R.string.audio_language), tint = Color.White) }
        DropdownMenu(open, { open = false }, Modifier.background(AR.surfaceStrong)) {
            groups.forEachIndexed { i, g ->
                val f = g.getTrackFormat(0)
                DropdownMenuItem({ Text(audioLabel(f, i), fontWeight = if (g.isSelected) FontWeight.Bold else FontWeight.Normal) }, {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0)).build()
                    f.language?.let { context.getSharedPreferences("player", Context.MODE_PRIVATE).edit().putString("audioLanguage", it).apply() }
                    open = false
                }, leadingIcon = { if (g.isSelected) Icon(Icons.Default.Check, null) else Spacer(Modifier.size(24.dp)) })
            }
        }
    }
}

/** Subtitle picker: off, or one of the server tracks. */
@Composable
private fun SubtitleMenu(player: ExoPlayer, groups: List<Tracks.Group>, onUse: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true; onUse() }) { Icon(Icons.Default.ClosedCaption, tr(R.string.subtitles), tint = Color.White) }
        DropdownMenu(open, { open = false }, Modifier.background(AR.surfaceStrong)) {
            val disabled = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
            DropdownMenuItem({ Text(tr(R.string.off), fontWeight = if (disabled || groups.none { it.isSelected }) FontWeight.Bold else FontWeight.Normal) }, {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                open = false
            })
            groups.forEach { g ->
                val f = g.getTrackFormat(0)
                val selected = !disabled && g.isSelected
                DropdownMenuItem({ Text(f.label ?: f.language ?: tr(R.string.track), fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) }, {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0)).build()
                    open = false
                }, leadingIcon = { if (selected) Icon(Icons.Default.Check, null) else Spacer(Modifier.size(24.dp)) })
            }
        }
    }
}

private fun fmt(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Same rule as the Apple apps: device language first, full tracks before "signs & songs". */
fun pickSubtitle(subs: List<Subtitle>): Subtitle? {
    if (subs.isEmpty()) return null
    val full = subs.filter { !it.isSignsOnly }
    fun two(l: String?) = l?.let { runCatching { Locale.forLanguageTag(it).language.take(2) }.getOrNull() }
    val device = Locale.getDefault().language
    return full.firstOrNull { two(it.language) == device || it.language?.startsWith(device) == true }
        ?: full.firstOrNull { two(it.language) == "en" || it.language == "eng" }
        ?: full.firstOrNull { it.isDefault } ?: full.firstOrNull() ?: subs.first()
}
