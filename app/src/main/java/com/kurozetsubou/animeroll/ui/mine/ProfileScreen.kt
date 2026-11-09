package com.kurozetsubou.animeroll.ui.mine

import com.kurozetsubou.animeroll.R

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kurozetsubou.animeroll.*
import com.kurozetsubou.animeroll.ui.profiles.*
import com.kurozetsubou.animeroll.ui.AppState
import com.kurozetsubou.animeroll.ui.components.*
import com.kurozetsubou.animeroll.ui.theme.AR
import kotlinx.coroutines.launch

/** Profile: this profile, lists (AniList / MyAnimeList), language, passkeys, server queue, Telegram sources, sign out. */
@Composable
fun ProfileScreen(state: AppState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = state.api
    var passkeys by remember { mutableStateOf(emptyList<PasskeyInfo>()) }
    var queue by remember { mutableStateOf<QueueSettings?>(null) }
    var storage by remember { mutableStateOf<StorageInfo?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var tg by remember { mutableStateOf<TelegramStatus?>(null) }
    var tgNext by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var channels by remember { mutableStateOf(emptyList<TelegramChannel>()) }
    val user = state.user
    var tracker by remember { mutableStateOf<TrackerInfo?>(null) }
    var editProfile by remember { mutableStateOf(false) }
    var passcodeSheet by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var profileCount by remember { mutableIntStateOf(1) }
    var langSheet by remember { mutableStateOf(false) }
    suspend fun loadTracker() { tracker = runCatching { api.tracker() }.getOrNull() }
    /** The list in use changed or was (dis)connected: reload the user and the cached lists. */
    suspend fun trackerChanged() { loadTracker(); state.refreshUser(); state.inList.clear(); state.planning = emptyList(); state.refresh() }
    // Back from the browser sign-in: the user changed, reload which lists are connected.
    LaunchedEffect(state.user?.tracker, state.user?.malConnected, state.user?.aniListConnected) { loadTracker() }
    LaunchedEffect(state.user?.id) { profileCount = runCatching { api.profiles().size }.getOrDefault(1) }

    suspend fun loadTelegram() {
        tg = runCatching { api.telegramStatus() }.getOrNull()
        if (tg?.loggedIn == true) channels = runCatching { api.telegramChannels() }.getOrDefault(emptyList())
    }
    LaunchedEffect(Unit) {
        state.refreshUser()
        loadTracker()
        passkeys = runCatching { api.passkeys() }.getOrDefault(emptyList())
        queue = runCatching { api.queueSettings() }.getOrNull()
        storage = runCatching { api.storage() }.getOrNull()
        loadTelegram()
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = AR.side, end = AR.side, bottom = 128.dp)) {
        item { ScreenTitle(tr(R.string.profile), Modifier.statusBarsPadding().padding(top = 16.dp)) }
        group(tr(R.string.profile)) {
            if (user != null) Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(user.username, user.avatar, 44.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(user.username, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(tr(if (user.hasPasscode) R.string.locked_with_passcode else R.string.open_to_everyone), fontSize = 12.sp, color = AR.textTertiary)
                }
                IconButton({ editProfile = true }) { Icon(Icons.Default.Edit, tr(R.string.edit_profile), tint = AR.textSecondary) }
            }
            Action(tr(if (user?.hasPasscode == true) R.string.change_passcode else R.string.set_passcode), Icons.Default.Lock) { passcodeSheet = true }
            Action(tr(R.string.switch_profile), Icons.Default.SwitchAccount) { state.pickerCancelable = true; state.pickingProfile = true }
            if (profileCount > 1) Action(tr(R.string.delete_this_profile), Icons.Default.Delete, AR.danger) { confirmDelete = true }
            Line(Icons.Default.Dns, tr(R.string.server), runCatching { Uri.parse(api.baseUrl).host }.getOrNull() ?: api.baseUrl)
        }
        group(tr(R.string.lists), tr(R.string.lists_note)) {
            tracker?.let { t ->
                TrackerRow("anilist", "AniList", t.aniList, t.active, onUse = {
                    scope.launch { runCatching { api.setActiveTracker("anilist") }.onFailure { message = it.message }; trackerChanged() }
                }, onConnect = { api.aniListConnectUrl() }, onDisconnect = { scope.launch { runCatching { api.aniListDisconnect() }.onFailure { message = it.message }; trackerChanged() } },
                    onError = { message = it })
                TrackerRow("mal", "MyAnimeList", t.mal, t.active, onUse = {
                    scope.launch { runCatching { api.setActiveTracker("mal") }.onFailure { message = it.message }; trackerChanged() }
                }, onConnect = { api.malConnectUrl() }, onDisconnect = { scope.launch { runCatching { api.malDisconnect() }.onFailure { message = it.message }; trackerChanged() } },
                    onError = { message = it })
            } ?: Box(Modifier.padding(16.dp)) { CircularProgressIndicator(Modifier.size(22.dp), color = AR.accent, strokeWidth = 2.dp) }
        }
        group(tr(R.string.language), tr(R.string.language_note)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { langSheet = true }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Language, null, tint = AR.textSecondary, modifier = Modifier.size(22.dp))
                Text(tr(R.string.app_language), fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(start = 14.dp))
                Text(L.chosen(context)?.let { L.nativeName(it) } ?: tr(R.string.system_default), fontSize = 14.sp, color = AR.textTertiary)
            }
        }
        group("Passkey") {
            passkeys.forEach { p ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Key, null, tint = AR.textSecondary, modifier = Modifier.size(22.dp))
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(p.name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(p.lastUsedAt?.take(10)?.let { tr(R.string.last_used, it) } ?: tr(R.string.never_used), fontSize = 12.sp, color = AR.textTertiary)
                    }
                    IconButton({ scope.launch { runCatching { api.deletePasskey(p.id) }; passkeys = runCatching { api.passkeys() }.getOrDefault(passkeys) } }) {
                        Icon(Icons.Default.Delete, tr(R.string.delete), tint = AR.textSecondary)
                    }
                }
            }
            Action(tr(R.string.add_passkey), Icons.Default.Add) {
                scope.launch {
                    runCatching { api.passkeyRegister(context as Activity, Build.MODEL) }
                        .onSuccess { message = tr(R.string.passkey_created); passkeys = runCatching { api.passkeys() }.getOrDefault(passkeys) }
                        .onFailure { message = it.message }
                }
            }
        }
        group(tr(R.string.server_storage), tr(R.string.storage_note)) {
            val st = storage
            if (st == null) Box(Modifier.padding(16.dp)) { CircularProgressIndicator(Modifier.size(22.dp), color = AR.accent, strokeWidth = 2.dp) }
            else {
                val low = st.freeBytes < st.reserveBytes * 2
                val col = if (low) AR.danger else AR.accent
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(tr(R.string.free_size, st.freeBytes.fileSize()), fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = AR.display, color = if (low) AR.danger else Color.White, modifier = Modifier.weight(1f))
                        Text(tr(R.string.of_size, st.totalBytes.fileSize()), fontSize = 14.sp, color = AR.textTertiary)
                    }
                    LinearProgressIndicator({ if (st.totalBytes > 0) (st.usedBytes.toFloat() / st.totalBytes).coerceIn(0f, 1f) else 0f },
                        Modifier.fillMaxWidth().height(6.dp).clip(AR.chipShape), color = col, trackColor = Color.White.copy(alpha = .16f))
                    Row {
                        Text(tr(R.string.library_size, st.libraryBytes.fileSize()), fontSize = 13.sp, color = AR.textSecondary, modifier = Modifier.weight(1f))
                        Text(tr(R.string.reserve_size, st.reserveBytes.fileSize()), fontSize = 13.sp, color = AR.textTertiary)
                    }
                }
            }
        }
        group(tr(R.string.server_downloads), tr(R.string.queue_note)) {
            val q = queue
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr(R.string.simultaneous), fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                if (q == null) CircularProgressIndicator(Modifier.size(20.dp), color = AR.accent, strokeWidth = 2.dp)
                else {
                    fun set(v: Int) = scope.launch { queue = runCatching { api.setQueueSettings(QueueSettings(v)) }.getOrDefault(q) }
                    IconButton({ set(q.maxConcurrentDownloads - 1) }, enabled = q.maxConcurrentDownloads > 1) { Icon(Icons.Default.Remove, tr(R.string.one_less)) }
                    Text("${q.maxConcurrentDownloads}", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    IconButton({ set(q.maxConcurrentDownloads + 1) }, enabled = q.maxConcurrentDownloads < 10) { Icon(Icons.Default.Add, tr(R.string.one_more)) }
                }
            }
        }
        group(tr(R.string.telegram_sources)) {
            val s = tg
            when {
                s == null -> Box(Modifier.padding(16.dp)) { CircularProgressIndicator(Modifier.size(22.dp), color = AR.accent, strokeWidth = 2.dp) }
                !s.configured -> Text(tr(R.string.telegram_setup), color = AR.textSecondary, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
                !s.loggedIn -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (tgNext != null) {
                        OutlinedTextField(code, { code = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = AR.cardShape,
                            label = { Text(if (tgNext == "password") tr(R.string.pw_2fa) else tr(R.string.telegram_code)) },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = if (tgNext == "password") KeyboardType.Password else KeyboardType.Number))
                        PrimaryButton(tr(R.string.verify), null, small = true) {
                            scope.launch { runCatching { api.telegramLogin(code) }.onSuccess { tgNext = it.next; code = ""; loadTelegram() }.onFailure { message = it.message } }
                        }
                    } else {
                        Text(tr(R.string.telegram_connect), fontSize = 14.sp, color = AR.textSecondary)
                        PrimaryButton(tr(R.string.send_code), null, small = true) {
                            scope.launch { runCatching { api.telegramLogin(null) }.onSuccess { tgNext = it.next ?: "code" }.onFailure { message = it.message } }
                        }
                    }
                }
                else -> {
                    channels.forEach { c ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(c.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Switch(c.enabled, { on -> channels = channels.map { if (it.id == c.id) it.copy(enabled = on) else it } },
                                colors = SwitchDefaults.colors(checkedTrackColor = AR.accent, checkedThumbColor = Color.White))
                        }
                    }
                    if (channels.isEmpty()) Text(tr(R.string.no_channels), color = AR.textSecondary, modifier = Modifier.padding(16.dp))
                    Box(Modifier.padding(start = 16.dp, bottom = 14.dp, top = 4.dp)) {
                        PrimaryButton(tr(R.string.save), null, small = true) {
                            scope.launch { runCatching { api.saveTelegramChannels(channels) }.onSuccess { state.toast(tr(R.string.channels_saved)) }.onFailure { message = it.message } }
                        }
                    }
                }
            }
        }
        message?.let { m -> item { Text(m, fontSize = 13.sp, color = AR.accent, modifier = Modifier.padding(top = 16.dp)) } }
        group(null) { Action(tr(R.string.sign_out), Icons.AutoMirrored.Filled.Logout, AR.danger) { state.logout() } }
    }

    if (editProfile && user != null) EditProfileSheet(api, user, { editProfile = false }) { editProfile = false; scope.launch { state.refreshUser() } }
    if (passcodeSheet && user != null) PasscodeSheet(api, user, { passcodeSheet = false }) {
        passcodeSheet = false; message = tr(R.string.passcode_updated); scope.launch { state.refreshUser() }
    }
    if (confirmDelete && user != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(tr(R.string.delete_profile_q)) },
        text = { Text(tr(R.string.delete_profile_note)) },
        confirmButton = { TextButton({
            confirmDelete = false
            scope.launch { runCatching { api.deleteProfile(user.id) }.onSuccess { state.logout() }.onFailure { message = it.message } }
        }) { Text(tr(R.string.delete_profile), color = AR.danger) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text(tr(R.string.cancel)) } },
        containerColor = AR.surfaceStrong,
    )
    if (langSheet) LanguageSheet(context, onDismiss = { langSheet = false }) { tag ->
        langSheet = false
        L.choose(context, tag)
        (context as? Activity)?.recreate()
    }
}

/** One list service (AniList or MyAnimeList): state, "Use this list", connect / disconnect. */
@Composable
private fun TrackerRow(id: String, name: String, acc: TrackerAccount, active: String?, onUse: () -> Unit,
                       onConnect: suspend () -> String, onDisconnect: () -> Unit, onError: (String?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Line(Icons.Default.Link, name, when {
        acc.connected -> (acc.userName ?: "") + (if (active == id) " · " + tr(R.string.in_use) else "")
        acc.configured -> tr(R.string.not_connected)
        else -> tr(R.string.not_set_up_on_server)
    })
    Row(Modifier.padding(start = 16.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (acc.connected) {
            if (active != id) PrimaryButton(tr(R.string.use_this_list), null, small = true) { onUse() }
            SecondaryButton(tr(R.string.disconnect), null, small = true) { onDisconnect() }
        } else if (acc.configured) PrimaryButton(tr(R.string.connect_name, name), null, small = true) {
            // Sign-in happens in the browser; the server redirects back to animeroll:// and the app refreshes.
            scope.launch {
                runCatching { onConnect() }
                    .onSuccess { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
                    .onFailure { onError(it.message) }
            }
        }
    }
}

/** "App language": System default + every language declared in res/xml/locales_config.xml. */
@Composable
private fun LanguageSheet(context: android.content.Context, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    val chosen = L.chosen(context)
    Sheet(tr(R.string.language), onDismiss) {
        (listOf<String?>(null) + L.available(context)).forEach { tag ->
            Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable { onPick(tag) }, verticalAlignment = Alignment.CenterVertically) {
                Text(tag?.let { L.nativeName(it) } ?: tr(R.string.system_default), fontSize = 16.sp, modifier = Modifier.weight(1f))
                if (tag == chosen) Icon(Icons.Default.Check, null, tint = AR.accent)
            }
            HorizontalDivider(color = AR.hairline)
        }
    }
}

private fun LazyListScope.group(title: String?, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    item {
        Column {
            if (title != null) GroupTitle(title) else Spacer(Modifier.height(24.dp))
            Column(Modifier.fillMaxWidth().clip(AR.cardShape).background(AR.surface).padding(vertical = 4.dp), content = content)
            note?.let { Text(it, fontSize = 12.sp, color = AR.textTertiary, lineHeight = 17.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
        }
    }
}

@Composable
private fun Line(icon: ImageVector, label: String, value: String?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = AR.textSecondary, modifier = Modifier.size(22.dp))
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(start = 14.dp))
        value?.let { Text(it, fontSize = 14.sp, color = AR.textTertiary) }
    }
}

@Composable
private fun Action(label: String, icon: ImageVector, tint: Color = Color.White, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (tint == Color.White) AR.textSecondary else tint, modifier = Modifier.size(22.dp))
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = tint, modifier = Modifier.padding(start = 14.dp).weight(1f))
        if (tint == Color.White) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = AR.textTertiary)
    }
}
