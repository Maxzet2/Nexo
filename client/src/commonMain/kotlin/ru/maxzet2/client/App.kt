package ru.maxzet2.client

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun App(state: ChatState, foreground: Boolean = true, confirmExit: (() -> Unit)? = null, cancelExit: () -> Unit = {}) {
    var page by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    var searchRequested by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val prefs = state.preferences
    val username = state.username
    val language = Locale.current.language
    val notice = state.refreshNotice
    SideEffect {
        state.foreground = foreground
        state.systemLanguage = language
    }
    LaunchedEffect(state, username, state.server, prefs.autoRefresh, prefs.refreshSeconds) {
        if (username != null && prefs.autoRefresh) state.autoRefresh(prefs.refreshSeconds * 1_000L)
    }
    LaunchedEffect(state, notice) {
        if (notice != null) {
            snackbar.showSnackbar(notice, duration = SnackbarDuration.Short)
            if (state.refreshNotice == notice) state.refreshNotice = null
        }
    }
    val showSettings: (SettingsPage?) -> Unit = {
        state.menuOpen = false
        page = it
        state.settingsOpen = true
    }
    NexoTheme(prefs) {
        Surface(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding().onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val command = it.isCtrlPressed || it.isMetaPressed
                when {
                    it.key == Key.Escape && state.settingsOpen -> { state.settingsOpen = false; true }
                    it.key == Key.Escape && state.menuOpen -> { state.menuOpen = false; true }
                    it.key == Key.Escape && state.editing != null && state.busy == null -> { state.cancelEdit(); true }
                    command && it.key == Key.Comma -> { showSettings(null); true }
                    command && it.key == Key.K && username != null -> {
                        state.settingsOpen = false
                        state.menuOpen = true
                        searchRequested = true
                        true
                    }
                    command && it.key == Key.N && username != null && state.editing == null -> { state.open(null); true }
                    else -> false
                }
            }) {
                val compact = maxWidth < 800.dp
                if (state.settingsOpen) {
                    ClientSettings(state, page, { page = it }) {
                        state.settingsOpen = false
                        page = null
                    }
                } else if (username == null) {
                    SignIn(state, { showSettings(null) }, { showSettings(SettingsPage.Server) })
                } else {
                    Row(Modifier.fillMaxSize()) {
                        if (!compact) Sidebar(state, showSettings, searchRequested = searchRequested) { searchRequested = false }
                        Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Header(state, compact, { showSettings(null) })
                            ChatBody(state, compact)
                        }
                    }
                    if (compact && state.menuOpen) {
                        Sidebar(state, showSettings, compact = true, searchRequested = searchRequested) { searchRequested = false }
                    }
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.TopCenter).padding(top = 65.dp)
                    .padding(horizontal = 12.dp).widthIn(max = 410.dp).then(
                        if (prefs.announceRefresh) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
                    ))
                if (confirmExit != null) {
                    Confirm(tr("Закрыть Nexo?", "Close Nexo?"),
                        tr("Модель ещё готовит ответ. После следующего входа история обновится.",
                            "The model is still replying. History will refresh after you sign in again."),
                        tr("Закрыть", "Close"), dismiss = cancelExit, confirm = confirmExit)
                }
            }
        }
    }
}

@Composable
internal fun NexoMark(modifier: Modifier = Modifier, small: Boolean = false) {
    val p = LocalPalette.current
    Box(modifier.size(if (small) 29.dp else 38.dp).background(p.accent, RoundedCornerShape(if (small) 8.dp else 11.dp)),
        contentAlignment = Alignment.Center) {
        Text("N", fontSize = if (small) 15.sp else 21.sp, fontWeight = FontWeight.ExtraBold, color = p.onAccent)
    }
}

private val accountName = Regex("[A-Za-z0-9._-]{3,64}")

@Composable
private fun SignIn(state: ChatState, settings: () -> Unit, server: () -> Unit) {
    var register by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val p = LocalPalette.current
    val idle = state.busy == null
    val secure = validServerAddress(state.server)
    val enabled = idle && secure && accountName.matches(name.trim()) && password.length in 8..128
    val submit = { if (enabled) { state.authenticate(name, password, register); password = "" }; Unit }
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(p.soft, p.background, p.background)))) {
        val showPreview = maxWidth >= 950.dp
        IconButton(onClick = settings, modifier = Modifier.align(Alignment.TopEnd).padding(15.dp)) {
            Icon(Icons.Default.Settings, tr("Настройки", "Settings"))
        }
        Row(Modifier.align(Alignment.Center).widthIn(max = if (showPreview) 1040.dp else 455.dp)
            .fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 25.dp, vertical = 60.dp),
            horizontalArrangement = Arrangement.spacedBy(45.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(Modifier.weight(1f), color = p.panel, shape = RoundedCornerShape(22.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, p.line)) {
                Column(Modifier.padding(23.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        NexoMark()
                        Text("Nexo", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                    }
                    Text(if (register) tr("Создать аккаунт", "Create an account") else tr("Войти в Nexo", "Sign in to Nexo"),
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                    Text(tr("Чаты хранятся в вашем аккаунте на выбранном сервере.", "Your chats are stored in your account on the selected server."),
                        color = p.muted)
                    if (!secure) Text(tr("Для удалённого сервера нужен HTTPS.", "Use HTTPS for a remote server."), color = p.error)
                    OutlinedTextField(name, { name = it; state.error = null }, enabled = idle,
                        label = { Text(tr("Имя пользователя", "Username")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        colors = fieldColors(state.preferences.focusOutline),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                    OutlinedTextField(password, { password = it; state.error = null }, enabled = idle,
                        label = { Text(tr("Пароль", "Password")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        supportingText = if (register) {{ Text(tr("От 8 до 128 символов", "8–128 characters")) }} else null,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = fieldColors(state.preferences.focusOutline),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }))
                    state.error?.let { Text(state.displayError(it), color = p.error) }
                    Button(onClick = submit, enabled = enabled, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(11.dp)) {
                        Text(state.busy ?: if (register) tr("Зарегистрироваться", "Create account") else tr("Войти", "Sign in"))
                    }
                    TextButton(onClick = { register = !register; password = ""; state.error = null }, enabled = idle) {
                        Text(if (register) tr("Уже есть аккаунт? Войти", "Already have an account? Sign in")
                            else tr("Нет аккаунта? Зарегистрироваться", "New to Nexo? Create an account"))
                    }
                    ServerTile(state, server)
                }
            }
            if (showPreview) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Предпросмотр диалога", "Conversation preview"), color = p.muted, fontWeight = FontWeight.Bold)
                ReadingPreview(state.preferences)
            }
        }
    }
}

@Composable
private fun Sidebar(
    state: ChatState,
    settings: (SettingsPage?) -> Unit,
    compact: Boolean = false,
    searchRequested: Boolean,
    didFocus: () -> Unit,
) {
    val p = LocalPalette.current
    val idle = state.busy == null
    var search by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val rows = state.recent.filter { it.title.contains(search.trim(), ignoreCase = true) }
    val rowPadding = when (state.preferences.density) {
        Spacing.Compact -> 7.dp
        Spacing.Normal -> 10.dp
        Spacing.Relaxed -> 14.dp
    }
    val base = if (compact) Modifier.fillMaxSize() else Modifier.width(263.dp).fillMaxHeight()
    LaunchedEffect(searchRequested) { if (searchRequested) { focus.requestFocus(); didFocus() } }
    Row(base.background(p.sidebar)) {
        Column(Modifier.weight(1f).fillMaxHeight().padding(15.dp)) {
            Row(Modifier.fillMaxWidth().height(49.dp), verticalAlignment = Alignment.CenterVertically) {
                NexoMark()
                Text("Nexo", Modifier.weight(1f).padding(start = 11.dp), fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
                if (compact) IconButton(onClick = { state.menuOpen = false }) {
                    Icon(Icons.Default.Close, tr("Закрыть историю", "Close history"))
                }
            }
            Spacer(Modifier.height(15.dp))
            Button(onClick = { state.open(null) }, enabled = idle && state.editing == null,
                modifier = Modifier.fillMaxWidth().height(44.dp), shape = RoundedCornerShape(11.dp)) {
                Icon(Icons.Default.Add, null, Modifier.size(19.dp))
                Text(tr("Новый чат", "New chat"), Modifier.weight(1f).padding(start = 7.dp), fontWeight = FontWeight.Bold)
            }
            OutlinedTextField(search, { search = it },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 10.dp).focusRequester(focus),
                singleLine = true, shape = RoundedCornerShape(10.dp), colors = fieldColors(state.preferences.focusOutline),
                leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(18.dp), tint = p.muted) },
                placeholder = { Text(tr("Поиск по чатам", "Search chats"), fontSize = 13.sp) })
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("История", "History"), Modifier.weight(1f), fontWeight = FontWeight.ExtraBold)
                RefreshButton(state)
            }
            LazyColumn(Modifier.weight(1f).padding(top = 7.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (rows.isEmpty()) item {
                    Text(if (search.isBlank()) tr("Здесь появятся ваши чаты", "Your chats will appear here")
                        else tr("Чаты не найдены", "No chats found"), Modifier.padding(vertical = 9.dp), color = p.muted)
                }
                items(rows, key = { it.id }) { row ->
                    val active = row.id == state.chat
                    Surface(onClick = { state.open(row.id) }, enabled = idle && state.editing == null,
                        shape = RoundedCornerShape(9.dp), color = if (active) p.soft else p.sidebar,
                        border = if (active) androidx.compose.foundation.BorderStroke(1.dp, p.softLine) else null) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = rowPadding),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Filled.List, null, Modifier.size(16.dp), tint = if (active) p.accent else p.muted)
                            Text(row.title, Modifier.padding(start = 8.dp), color = if (active) p.ink else p.muted,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                        }
                    }
                }
            }
            HorizontalDivider(color = p.line, modifier = Modifier.padding(vertical = 9.dp))
            ServerTile(state) { settings(SettingsPage.Server) }
            Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(31.dp).background(p.soft, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                    Text(state.username.orEmpty().take(1).uppercase(), color = p.accent, fontWeight = FontWeight.Bold)
                }
                Text(state.username.orEmpty(), Modifier.weight(1f).padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { settings(null) }) { Icon(Icons.Default.Settings, tr("Настройки", "Settings")) }
            }
        }
        if (!compact) VerticalDivider(color = p.line)
    }
}

@Composable
private fun ServerTile(state: ChatState, open: () -> Unit) {
    val p = LocalPalette.current
    val isError = state.syncingError && state.preferences.refreshFailures
    val connected = state.username != null
    Surface(onClick = open, color = p.panel, shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, p.line)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Сервер", "Server"), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).background(if (isError) p.error else if (connected) p.success else p.muted, CircleShape))
                    Text(when {
                        isError -> tr("Проблема соединения", "Connection issue")
                        connected -> tr("Подключён", "Connected")
                        else -> state.server
                    }, Modifier.padding(start = 5.dp), color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp)
                }
            }
            Icon(Icons.Default.Settings, null, Modifier.size(16.dp), tint = p.muted)
        }
    }
}

@Composable
private fun Header(state: ChatState, compact: Boolean, settings: () -> Unit) {
    val p = LocalPalette.current
    var expanded by remember { mutableStateOf(false) }
    val title = state.recent.find { it.id == state.chat }?.title ?: tr("Новый чат", "New chat")
    Row(Modifier.fillMaxWidth().height(if (compact) 59.dp else 68.dp).padding(horizontal = if (compact) 7.dp else 22.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (compact) IconButton(onClick = { state.menuOpen = true }) { Icon(Icons.Default.Menu, tr("История чатов", "Chat history")) }
        else Text(tr("Диалоги  ›", "Chats  ›"), color = p.muted, fontSize = 13.sp)
        Text(title, Modifier.weight(1f), maxLines = if (compact) 2 else 1, overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.ExtraBold, fontSize = if (compact) 14.sp else 17.sp)
        Box {
            OutlinedButton(onClick = {
                if (state.models.isEmpty()) state.reloadModels() else expanded = true
            }, enabled = state.busy == null, modifier = Modifier.widthIn(max = if (compact) 145.dp else 235.dp),
                shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                Box(Modifier.size(6.dp).background(p.success, CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(state.model.ifEmpty { tr("Модель", "Model") }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false), color = p.ink)
                Icon(Icons.Default.ArrowDropDown, tr("Выбрать модель", "Choose model"), Modifier.size(18.dp))
            }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                state.models.forEach { model ->
                    DropdownMenuItem(text = { Text(model.id) }, onClick = { state.chooseModel(model.id); expanded = false },
                        trailingIcon = { Text(model.state, color = p.muted, fontSize = 11.sp) })
                }
                DropdownMenuItem(text = { Text(tr("Настройки", "Settings")) }, onClick = { expanded = false; settings() })
            }
        }
        if (!compact) IconButton(onClick = settings) { Icon(Icons.Default.Settings, tr("Настройки", "Settings"), tint = p.muted) }
    }
    HorizontalDivider(color = p.line)
}

@Composable
private fun RefreshButton(state: ChatState) {
    val p = LocalPalette.current
    val refreshing = state.refreshing
    val reduced = state.preferences.motion == Motion.Reduced
    OutlinedButton(onClick = state::refreshChats, enabled = state.busy == null && !refreshing,
        shape = RoundedCornerShape(9.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        colors = ButtonDefaults.outlinedButtonColors(disabledContentColor = if (refreshing) p.ink else p.muted)) {
        Crossfade(refreshing, modifier = Modifier.size(16.dp), animationSpec = tween(if (reduced) 0 else 220),
            label = "Refresh indicator") { spinning ->
            if (spinning && !reduced) CircularProgressIndicator(Modifier.fillMaxSize(), color = p.accent, strokeWidth = 2.dp)
            else Icon(Icons.Default.Refresh, null, Modifier.fillMaxSize(), tint = if (spinning) p.accent else p.muted)
        }
        Spacer(Modifier.width(5.dp))
        Text(if (refreshing && reduced) tr("Обновляем", "Refreshing") else tr("Обновить", "Refresh"),
            color = p.ink, fontSize = 12.sp, maxLines = 1)
    }
}
