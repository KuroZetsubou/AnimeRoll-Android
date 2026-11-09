package com.kurozetsubou.animeroll.ui.profiles

import com.kurozetsubou.animeroll.R

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kurozetsubou.animeroll.*
import com.kurozetsubou.animeroll.ui.components.PrimaryButton
import com.kurozetsubou.animeroll.ui.components.SecondaryButton
import com.kurozetsubou.animeroll.ui.theme.AR
import kotlinx.coroutines.launch

/** Same eight colours as the web app: the avatar is one colour plus the initial. */
val AvatarColors = listOf(0xFFFF6A1A, 0xFFE5484D, 0xFFF5A524, 0xFF30A46C, 0xFF12A594, 0xFF3E63DD, 0xFF8E4EC6, 0xFFD6409F).map { Color(it) }

@Composable
fun Avatar(name: String, index: Int, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(AvatarColors[Math.floorMod(index, AvatarColors.size)]), Alignment.Center) {
        Text(name.trim().take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold, fontFamily = AR.display, fontSize = (size.value * 0.46f).sp)
    }
}

@Composable
private fun ColorPicker(value: Int, name: String, onChange: (Int) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(AvatarColors.indices.toList()) { i ->
            Box(Modifier.clip(CircleShape).then(if (i == value) Modifier.border(2.dp, Color.White, CircleShape) else Modifier).padding(3.dp)
                .clickable { onChange(i) }) { Avatar(name.ifBlank { "?" }, i, 40.dp) }
        }
    }
}

private val fieldColors @Composable get() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AR.accent, unfocusedBorderColor = AR.hairline, focusedLabelColor = AR.accent,
    unfocusedContainerColor = AR.surface, focusedContainerColor = AR.surface, cursorColor = AR.accent)

@Composable
private fun PasswordField(value: String, label: String, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, shape = AR.cardShape, colors = fieldColors,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth())

/** A bottom sheet with a title; the body scrolls. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismiss, containerColor = AR.surfaceStrong, shape = AR.sheetShape) {
        Column(Modifier.padding(horizontal = 20.dp).verticalScroll(rememberScrollState()).padding(bottom = 32.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = AR.display)
            content()
        }
    }
}

@Composable
private fun ErrorText(e: String?) { e?.let { Text(it, color = AR.danger, fontSize = 13.sp) } }

/** "Chi sta guardando?": pick a profile (asks the passcode when it has one) or add a new one. */
@Composable
fun ProfilePicker(api: Api, onEnter: (User) -> Unit, onCancel: (() -> Unit)?) {
    val scope = rememberCoroutineScope()
    var profiles by remember { mutableStateOf<List<Profile>?>(null) }
    var locked by remember { mutableStateOf<Profile?>(null) }
    var adding by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    suspend fun load() { runCatching { api.profiles() }.onSuccess { profiles = it }.onFailure { error = it.message } }
    LaunchedEffect(Unit) { load() }

    suspend fun enter(p: Profile, code: String?) = api.enterProfile(p.id, code).also { onEnter(it.user) }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF4A1F0C), 0.5f to AR.background, 1f to AR.background))) {
        Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(tr(R.string.whos_watching), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, fontFamily = AR.display)
            Spacer(Modifier.height(24.dp))
            ErrorText(error)
            if (profiles == null && error == null) CircularProgressIndicator(color = AR.accent)
            val items = profiles.orEmpty()
            // Rows of three tiles.
            (items.map<Profile, Profile?> { it } + listOf(null)).chunked(3).forEach { row ->
                Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    row.forEach { p ->
                        Column(Modifier.width(92.dp).clip(AR.cardShape).clickable {
                            if (p == null) adding = true
                            else if (p.hasPasscode && !p.isCurrent) locked = p
                            else scope.launch { runCatching { enter(p, null) }.onFailure { error = it.message } }
                        }, horizontalAlignment = Alignment.CenterHorizontally) {
                            if (p == null) Box(Modifier.size(80.dp).clip(CircleShape).background(AR.surface), Alignment.Center) { androidx.compose.material3.Icon(Icons.Default.Add, null, Modifier.size(34.dp)) }
                            else Avatar(p.name, p.avatar, 80.dp)
                            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(p?.name ?: tr(R.string.add_profile), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                if (p?.hasPasscode == true) androidx.compose.material3.Icon(Icons.Default.Lock, null, Modifier.padding(start = 4.dp).size(13.dp), tint = AR.textSecondary)
                            }
                        }
                    }
                }
            }
            onCancel?.let { Spacer(Modifier.height(16.dp)); SecondaryButton(tr(R.string.cancel), null, ghost = true) { it() } }
        }
    }

    locked?.let { p ->
        PasscodeAsk(p.name, onDismiss = { locked = null }) { code -> enter(p, code) }
    }
    if (adding) NewProfileSheet(api, onDismiss = { adding = false }) { adding = false; scope.launch { load() } }
}

@Composable
private fun PasscodeAsk(title: String, onDismiss: () -> Unit, onSubmit: suspend (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Sheet(title, onDismiss) {
        PasswordField(code, tr(R.string.passcode)) { code = it }
        ErrorText(error)
        PrimaryButton(tr(R.string.enter), null, Modifier.fillMaxWidth(), enabled = !busy && code.length >= 4) {
            busy = true; error = null
            scope.launch { runCatching { onSubmit(code) }.onFailure { error = it.message; busy = false } }
        }
    }
}

@Composable
private fun NewProfileSheet(api: Api, onDismiss: () -> Unit, onCreated: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var avatar by remember { mutableIntStateOf((0 until AvatarColors.size).random()) }
    var passcode by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Sheet(tr(R.string.new_profile), onDismiss) {
        OutlinedTextField(name, { if (it.length <= 24) name = it }, label = { Text(tr(R.string.name)) }, singleLine = true, shape = AR.cardShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
        ColorPicker(avatar, name) { avatar = it }
        PasswordField(passcode, tr(R.string.passcode_optional)) { passcode = it }
        Text(tr(R.string.new_profile_note), fontSize = 12.sp, color = AR.textTertiary)
        ErrorText(error)
        PrimaryButton(tr(R.string.create_profile), null, Modifier.fillMaxWidth(),
            enabled = !busy && name.trim().length >= 2 && (passcode.isEmpty() || passcode.length >= 4)) {
            busy = true; error = null
            scope.launch { runCatching { api.createProfile(name.trim(), avatar, passcode.ifEmpty { null }) }.onSuccess { onCreated() }.onFailure { error = it.message; busy = false } }
        }
    }
}

@Composable
fun EditProfileSheet(api: Api, user: User, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(user.username) }
    var avatar by remember { mutableIntStateOf(user.avatar) }
    var error by remember { mutableStateOf<String?>(null) }
    Sheet(tr(R.string.edit_profile), onDismiss) {
        OutlinedTextField(name, { if (it.length <= 24) name = it }, label = { Text(tr(R.string.name)) }, singleLine = true, shape = AR.cardShape, colors = fieldColors, modifier = Modifier.fillMaxWidth())
        ColorPicker(avatar, name) { avatar = it }
        ErrorText(error)
        PrimaryButton(tr(R.string.save), null, Modifier.fillMaxWidth(), enabled = name.trim().length >= 2) {
            scope.launch { runCatching { api.updateProfile(user.id, name.trim(), avatar) }.onSuccess { onSaved() }.onFailure { error = it.message } }
        }
    }
}

@Composable
fun PasscodeSheet(api: Api, user: User, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    fun save(remove: Boolean) = scope.launch {
        error = null
        runCatching { api.setPasscode(if (user.hasPasscode) current else null, if (remove) null else next) }
            .onSuccess { onSaved() }
            .onFailure { error = if ((it as? ApiException)?.code == 401) tr(R.string.wrong_passcode) else it.message }
    }
    Sheet(tr(R.string.passcode), onDismiss) {
        if (user.hasPasscode) PasswordField(current, tr(R.string.current_passcode)) { current = it }
        PasswordField(next, tr(R.string.new_passcode)) { next = it }
        Text(tr(R.string.passcode_note), fontSize = 12.sp, color = AR.textTertiary)
        ErrorText(error)
        PrimaryButton(tr(R.string.save), null, Modifier.fillMaxWidth(), enabled = next.length in 4..12 && (!user.hasPasscode || current.isNotEmpty())) { save(false) }
        if (user.hasPasscode) SecondaryButton(tr(R.string.remove_passcode), null, Modifier.fillMaxWidth(), ghost = true) { if (current.isNotEmpty()) save(true) }
    }
}
