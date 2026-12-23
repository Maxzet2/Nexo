package ru.maxzet2.client

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

internal enum class SettingsPage(val ru: String, val en: String, val icon: ImageVector) {
    Appearance("Внешний вид", "Appearance", Icons.Default.Star),
    Type("Шрифт и текст", "Fonts & text", Icons.Default.Info),
    Chat("Чаты и ввод", "Chats & input", Icons.AutoMirrored.Filled.List),
    Sync("Синхронизация", "Sync", Icons.Default.Refresh),
    Notifications("Уведомления", "Notifications", Icons.Default.Notifications),
    Server("Сервер и модели", "Server & models", Icons.Default.Settings),
    Access("Доступность", "Accessibility", Icons.Default.Check),
    Account("Аккаунт и данные", "Account & data", Icons.Default.AccountCircle),
    General("Общие", "General", Icons.Default.Settings),
}

@Composable
internal fun ClientSettings(
    state: ChatState,
    page: SettingsPage?,
    setPage: (SettingsPage?) -> Unit,
    close: () -> Unit,
) {
    val p = LocalPalette.current
    var demo by rememberSaveable { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize().background(p.background)) {
        val availableWidth = maxWidth
        val wide = availableWidth >= 820.dp
        val current = page ?: if (wide) SettingsPage.Appearance else null
        Row(Modifier.fillMaxSize()) {
            if (wide || current == null) {
                Column(
                    Modifier.width(if (wide) 230.dp else availableWidth).fillMaxHeight().background(p.sidebar)
                        .padding(if (wide) 14.dp else 18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NexoMark()
                        Text(tr("Настройки", "Settings"), Modifier.padding(start = 11.dp).weight(1f),
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        if (!wide) IconButton(onClick = close) { Icon(Icons.Default.Close, tr("Закрыть", "Close")) }
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().padding(top = 18.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        SettingsPage.entries.forEach { item ->
                            val chosen = item == current
                            Surface(
                                onClick = { setPage(item) }, shape = RoundedCornerShape(10.dp),
                                color = if (chosen) p.soft else p.sidebar,
                                border = if (chosen) androidx.compose.foundation.BorderStroke(1.dp, p.softLine) else null,
                            ) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Icon(item.icon, null, Modifier.size(19.dp), tint = if (chosen) p.accent else p.muted)
                                    Text(tr(item.ru, item.en), Modifier.padding(start = 10.dp), color = if (chosen) p.ink else p.muted,
                                        fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium)
                                }
                            }
                        }
                    }
                    state.username?.let {
                        HorizontalDivider(color = p.line)
                        Text(it, Modifier.padding(12.dp), color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (current != null) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Row(Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { if (wide) close() else setPage(null) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, if (wide) tr("К чатам", "Back to chats") else tr("К настройкам", "Back to settings"))
                        }
                        Text(tr(current.ru, current.en), Modifier.weight(1f).padding(start = 5.dp),
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (current == SettingsPage.Appearance || current == SettingsPage.Type) {
                            TextButton(onClick = { demo = true }) { Text(tr("Демо", "Preview")) }
                        }
                        if (!wide) IconButton(onClick = close) { Icon(Icons.Default.Close, tr("К чатам", "Back to chats")) }
                    }
                    HorizontalDivider(color = p.line)
                    key(current) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(horizontal = if (wide) 27.dp else 16.dp, vertical = 22.dp),
                            verticalArrangement = Arrangement.spacedBy(15.dp)) {
                            Text(tr(current.ru, current.en), style = if (wide) MaterialTheme.typography.headlineLarge
                                else MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                            when (current) {
                                SettingsPage.Appearance -> AppearanceSettings(state) { setPage(SettingsPage.Type) }
                                SettingsPage.Type -> TypographySettings(state)
                                SettingsPage.Chat -> ChatSettings(state)
                                SettingsPage.Sync -> SyncSettings(state)
                                SettingsPage.Notifications -> NotificationSettings(state)
                                SettingsPage.Server -> ServerSettings(state)
                                SettingsPage.Access -> AccessibilitySettings(state)
                                SettingsPage.Account -> AccountSettings(state, close)
                                SettingsPage.General -> GeneralSettings(state)
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }
        }
        if (demo) {
            AlertDialog(onDismissRequest = { demo = false },
                title = { Text(tr("Демо диалога", "Chat preview")) },
                text = { ReadingPreview(state.preferences) },
                confirmButton = { TextButton(onClick = { demo = false }) { Text(tr("Готово", "Done")) } })
        }
    }
}

@Composable
private fun AppearanceSettings(state: ChatState, openFonts: () -> Unit) {
    val prefs = state.preferences
    val current = prefs.kit(isSystemInDarkTheme())
    val english = LocalEnglish.current
    val palette = LocalPalette.current
    SettingsGroup(tr("Режим оформления", "Appearance mode")) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(tr("Для светлого и тёмного режима запоминаются разные комплекты.", "Light and dark modes remember separate palettes."),
                color = palette.muted, fontSize = 12.sp)
            val choices = listOf(ThemeMode.System to tr("Системный", "System"), ThemeMode.Light to tr("Светлый", "Light"),
                ThemeMode.Dark to tr("Тёмный", "Dark"))
            Row(Modifier.widthIn(max = 350.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                choices.forEach { (mode, label) ->
                    val active = prefs.themeMode == mode
                    Surface(onClick = { state.updatePreferences(prefs.copy(themeMode = mode)) }, modifier = Modifier.weight(1f),
                        color = if (active) palette.soft else palette.background, shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (active) palette.softLine else palette.line)) {
                        Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 34.dp).padding(horizontal = 5.dp),
                            contentAlignment = Alignment.Center) {
                            Text(label, fontSize = 12.sp, color = if (active) palette.ink else palette.muted,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
    for (dark in listOf(true, false)) {
        Text(if (dark) tr("Тёмные темы", "Dark themes") else tr("Светлые темы", "Light themes"),
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val perRow = when {
                maxWidth >= 640.dp -> 3
                maxWidth >= 290.dp -> 2
                else -> 1
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ThemeKit.entries.filter { it.dark == dark }.chunked(perRow).forEach { kits ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        kits.forEach { kit ->
                            ThemeCard(kit, kit == current, english, Modifier.weight(1f)) {
                                state.updatePreferences(prefs.selectKit(kit))
                            }
                        }
                        repeat(perRow - kits.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
    SettingsGroup(tr("Шрифт и размер текста", "Fonts and text size")) {
        Action(tr("Шрифт диалога", "Conversation typography"),
            tr("Гарнитура, интервалы и плотность меняются отдельно от темы.", "Typeface, spacing and density are independent from the theme."),
            tr("Настроить", "Customize"), onClick = openFonts)
    }
}

@Composable
private fun ThemeCard(kit: ThemeKit, selected: Boolean, english: Boolean, modifier: Modifier, apply: () -> Unit) {
    val p = LocalPalette.current
    val c = kit.palette
    val miniature = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 10.sp)
    Surface(onClick = apply, modifier = modifier, color = p.panel, shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, if (selected) p.accent else p.line)) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth().height(100.dp).background(c.background, RoundedCornerShape(8.dp))
                .border(1.dp, c.line, RoundedCornerShape(8.dp))) {
                Column(Modifier.weight(.28f).fillMaxHeight().background(c.sidebar, RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp))
                    .padding(5.dp)) {
                    Text("Nexo", color = c.ink, style = miniature.copy(fontSize = 9.sp), fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    Text(tr("Чаты", "Chats"), Modifier.padding(top = 5.dp).background(c.soft, RoundedCornerShape(4.dp)).padding(3.dp),
                        color = c.ink, style = miniature, maxLines = 1)
                }
                Column(Modifier.weight(.72f).padding(horizontal = 5.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(tr("Выходные", "Weekend"), color = c.ink, style = miniature, fontWeight = FontWeight.Bold, maxLines = 1)
                    HorizontalDivider(color = c.line)
                    Text(tr("Куда пойти?", "Where to go?"), Modifier.align(Alignment.End)
                        .background(c.soft, RoundedCornerShape(5.dp)).padding(horizontal = 4.dp, vertical = 2.dp),
                        color = c.ink, style = miniature, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tr("Два дня в Казани", "Two days in Kazan"), color = c.ink, style = miniature,
                        fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tr("Начните с Кремля и набережной.", "Start at the Kremlin and waterfront."),
                        color = c.muted, style = miniature, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.fillMaxWidth().background(c.raised, RoundedCornerShape(5.dp)).padding(3.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Спросите Nexo", "Ask Nexo"), Modifier.weight(1f), color = c.muted, style = miniature, maxLines = 1)
                        Box(Modifier.size(11.dp).background(c.accent, RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                            Text("↑", color = c.onAccent, style = miniature)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(kit.name(english), fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(when (kit) {
                        ThemeKit.Lavender -> tr("Графит + лиловый", "Graphite + lilac")
                        ThemeKit.Ocean -> tr("Сине-чёрный + мятный", "Midnight + mint")
                        ThemeKit.Amber -> tr("Какао + золотой", "Cocoa + gold")
                        ThemeKit.Porcelain -> tr("Холодный белый + индиго", "Cool white + indigo")
                        ThemeKit.Sage -> tr("Тёплый белый + зелёный", "Warm white + green")
                        ThemeKit.Peach -> tr("Сливочный + терракота", "Cream + terracotta")
                    }, fontSize = 10.sp, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (selected) Icon(Icons.Default.Check, tr("Выбрана", "Selected"), Modifier.size(17.dp), tint = p.accent)
                else Box(Modifier.size(11.dp).background(c.accent, CircleShape))
            }
        }
    }
}

@Composable
private fun TypographySettings(state: ChatState) {
    val prefs = state.preferences
    SettingsColumns(
        first = {
            SettingsGroup(tr("Гарнитура диалогов", "Conversation typeface")) {
                ReadingFont.entries.forEach { font ->
                    val label = when (font) {
                        ReadingFont.Manrope -> "Manrope"
                        ReadingFont.Golos -> "Golos Text"
                        ReadingFont.Plex -> "IBM Plex Sans"
                        ReadingFont.Serif -> "PT Serif"
                        ReadingFont.System -> tr("Системный", "System")
                    }
                    SettingRow(label, "", Modifier.clickable { state.updatePreferences(prefs.copy(readingFont = font)) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Аа Aa", fontFamily = font.family(), fontSize = 23.sp, color = LocalPalette.current.accent)
                            RadioButton(selected = prefs.readingFont == font, onClick = null, modifier = Modifier.padding(start = 10.dp))
                        }
                    }
                }
            }
            SettingsGroup(tr("Размер и плотность", "Size and density")) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Text(tr("Размер текста", "Text size") + " · ${prefs.readingSize} sp", fontWeight = FontWeight.SemiBold)
                    Slider(prefs.readingSize.toFloat(), { state.updatePreferences(prefs.copy(readingSize = it.toInt())) },
                        valueRange = 13f..24f, steps = 10)
                }
                Choice(tr("Межстрочный интервал", "Line spacing"), "", prefs.lineSpacing, spacingChoices()) {
                    state.updatePreferences(prefs.copy(lineSpacing = it))
                }
                Choice(tr("Ширина текста", "Text width"), "", prefs.width,
                    listOf(ReadingWidth.Narrow to tr("Узкая", "Narrow"), ReadingWidth.Medium to tr("Средняя", "Medium"),
                        ReadingWidth.Wide to tr("Широкая", "Wide"))) { state.updatePreferences(prefs.copy(width = it)) }
                Choice(tr("Плотность интерфейса", "Interface density"), "", prefs.density, spacingChoices()) {
                    state.updatePreferences(prefs.copy(density = it))
                }
            }
        },
        second = {
            Text(tr("Предпросмотр", "Preview"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            ReadingPreview(prefs)
        },
    )
}

@Composable
private fun spacingChoices() = listOf(Spacing.Compact to tr("Компактный", "Compact"), Spacing.Normal to tr("Обычный", "Normal"),
    Spacing.Relaxed to tr("Свободный", "Relaxed"))

@Composable
internal fun ReadingPreview(prefs: ClientPreferences) {
    val p = LocalPalette.current
    val text = prefs.readingStyle()
    Surface(color = p.panel, shape = RoundedCornerShape(15.dp), border = androidx.compose.foundation.BorderStroke(1.dp, p.line)) {
        val spacing = when (prefs.density) {
            Spacing.Compact -> 6.dp
            Spacing.Normal -> 10.dp
            Spacing.Relaxed -> 14.dp
        }
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(spacing)) {
            Text(tr("Выходные в Казани", "A weekend in Kazan"), fontWeight = FontWeight.Bold)
            HorizontalDivider(color = p.line)
            Text(tr("Что посмотреть за два дня?", "What can I see in two days?"), Modifier.align(Alignment.End)
                .widthIn(max = (prefs.width.max / 2).dp)
                .background(p.soft, RoundedCornerShape(12.dp)).padding(9.dp), style = text, color = p.ink)
            Text("Nexo", color = p.accent, fontWeight = FontWeight.Bold)
            Text(tr("Два дня в Казани", "Two days in Kazan"), style = text.copy(fontSize = (prefs.readingSize + 7).sp),
                fontWeight = FontWeight.ExtraBold)
            Text(tr("Один день оставьте на исторический центр, второй — на прогулку у воды.",
                "Spend one day in the historic centre and another walking along the waterfront."),
                modifier = Modifier.widthIn(max = (prefs.width.max / 2).dp), style = text, color = p.muted)
            Text(tr("Спросите Nexo…", "Ask Nexo…"), Modifier.fillMaxWidth().background(p.raised, RoundedCornerShape(9.dp))
                .padding(8.dp), color = p.muted)
        }
    }
}

@Composable
private fun ChatSettings(state: ChatState) {
    val p = state.preferences
    SettingsColumns(
        first = {
            SettingsGroup(tr("Ввод сообщения", "Message input")) {
                Choice(tr("Отправка с клавиатуры", "Send using the keyboard"), "", p.sendKey,
                    listOf(SendKey.Enter to "Enter", SendKey.ModifiedEnter to "⌘ / Ctrl + Enter",
                        SendKey.Button to tr("Только кнопкой", "Button only"))) { state.updatePreferences(p.copy(sendKey = it)) }
                Toggle(tr("Растягивать поле ввода", "Grow the composer"), tr("По мере набора нескольких строк.", "As you type multiple lines."),
                    p.growComposer) { state.updatePreferences(p.copy(growComposer = it)) }
                Toggle(tr("Проверка орфографии", "Keyboard corrections"), tr("Если клавиатура устройства поддерживает подсказки.",
                    "When supported by your device keyboard."), p.keyboardCorrections) { state.updatePreferences(p.copy(keyboardCorrections = it)) }
                Toggle(tr("Восстанавливать черновики", "Restore drafts"), tr("При переключении между чатами.", "When switching chats."),
                    p.keepDrafts) { state.updatePreferences(p.copy(keepDrafts = it)) }
            }
        },
        second = {
            SettingsGroup(tr("Чтение диалога", "Reading conversations")) {
                Toggle(tr("Показывать управление ветками", "Show branch controls"), "", p.showBranches) {
                    state.updatePreferences(p.copy(showBranches = it))
                }
                Toggle(tr("Следовать за новыми сообщениями", "Follow new messages"),
                    tr("Если вы находитесь в конце диалога.", "When you are at the end of the conversation."), p.followMessages) {
                    state.updatePreferences(p.copy(followMessages = it))
                }
                Toggle(tr("Показывать название модели", "Show model name"), "", p.showMessageModel) {
                    state.updatePreferences(p.copy(showMessageModel = it))
                }
                Choice(tr("Копирование ответа", "Copy replies as"), "", p.copyStyle,
                    listOf(CopyStyle.Plain to tr("Текст", "Plain text"), CopyStyle.Markdown to "Markdown")) {
                    state.updatePreferences(p.copy(copyStyle = it))
                }
            }
        },
    )
}

@Composable
private fun SyncSettings(state: ChatState) {
    val p = state.preferences
    val sec = tr("с", "s")
    SettingsColumns(
        first = {
            SettingsGroup(tr("Автообновление", "Automatic refresh")) {
                Toggle(tr("Обновлять чаты автоматически", "Refresh chats automatically"),
                    tr("Обновляет историю и открытый диалог.", "Refreshes history and the current conversation."), p.autoRefresh) {
                    state.updatePreferences(p.copy(autoRefresh = it))
                }
                Choice(tr("Интервал обновления", "Refresh interval"), "", p.refreshSeconds,
                    listOf(15, 30, 60, 120).map { it to "$it $sec" }, enabled = p.autoRefresh) {
                    state.updatePreferences(p.copy(refreshSeconds = it))
                }
                Toggle(tr("Только при активном окне", "Only while active"), "", p.refreshOnlyInForeground,
                    enabled = p.autoRefresh) { state.updatePreferences(p.copy(refreshOnlyInForeground = it)) }
            }
        },
        second = {
            SettingsGroup(tr("Результат обновления", "Refresh feedback")) {
                Toggle(tr("Уведомлять об изменениях", "Show changes"), tr("Плашка после ручного обновления при изменениях.",
                    "Show a message when a manual refresh finds changes."), p.refreshSuccess) {
                    state.updatePreferences(p.copy(refreshSuccess = it))
                }
                Toggle(tr("Показывать ошибки подключения", "Show connection errors"),
                    tr("Статус и повторный запрос при сбое.", "Show an error state and allow retrying."), p.refreshFailures) {
                    state.updatePreferences(p.copy(refreshFailures = it))
                }
            }
        },
    )
    Text(tr("Ручное обновление находится в списке чатов.", "Manual refresh is in the chat history."), color = LocalPalette.current.muted)
}

@Composable
private fun NotificationSettings(state: ChatState) {
    val p = state.preferences
    SettingsColumns(first = {
        SettingsGroup(tr("События", "Events")) {
            Toggle(tr("Ответ готов", "Answer ready"), tr("Когда окно Nexo в фоне.", "When Nexo is not active."), p.notifyAnswer) {
                state.updatePreferences(p.copy(notifyAnswer = it))
            }
            Toggle(tr("Сбой синхронизации", "Sync failed"), "", p.notifySyncFailure) {
                state.updatePreferences(p.copy(notifySyncFailure = it))
            }
            Toggle(tr("Изменения в истории", "History changes"), tr("Системное уведомление при ручном обновлении.",
                "A system notification after a manual refresh finds changes."), p.notifyHistoryChange) {
                state.updatePreferences(p.copy(notifyHistoryChange = it))
            }
            Toggle(tr("Звук", "Sound"), tr("Если системные уведомления поддерживают звук.", "When supported by system notifications."),
                p.notificationSound) { state.updatePreferences(p.copy(notificationSound = it)) }
        }
    }, second = {
        SettingsGroup(tr("Приватность и тишина", "Privacy & quiet hours")) {
            Choice(tr("Содержимое уведомления", "Notification preview"), "", p.notificationPreview,
                listOf(NoticePreview.Title to tr("Заголовок", "Title"), NoticePreview.Details to tr("С подробностями", "Details"),
                    NoticePreview.Private to tr("Скрыто", "Hidden"))) { state.updatePreferences(p.copy(notificationPreview = it)) }
            Toggle(tr("Тихий режим Nexo", "Nexo quiet mode"), tr("Приостановить системные уведомления Nexo.",
                "Pause Nexo system notifications."), p.quietMode) { state.updatePreferences(p.copy(quietMode = it)) }
            Action(tr("Пробное уведомление", "Test notification"), tr("Может потребоваться системное разрешение.",
                "Your device may ask for notification permission."), tr("Показать", "Show"), onClick = state::sendTestNotice)
        }
    })
}

@Composable
private fun ServerSettings(state: ChatState) {
    val prefs = state.preferences
    val scope = rememberCoroutineScope()
    var input by rememberSaveable(state.server) { mutableStateOf(state.server) }
    var check by remember { mutableStateOf<Boolean?>(null) }
    var probing by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val address = input.trim().trimEnd('/')
    val valid = validServerAddress(address)
    SettingsColumns(first = {
        SettingsGroup(tr("Подключение", "Connection")) {
            Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                OutlinedTextField(input, { if (!probing) { input = it; check = null } }, Modifier.fillMaxWidth(),
                    label = { Text(tr("Адрес сервера", "Server address")) }, singleLine = true, colors = fieldColors(prefs.focusOutline),
                    isError = input.isNotEmpty() && !valid,
                    supportingText = { Text(tr("Для удалённого сервера используйте HTTPS.", "Use HTTPS for remote servers.")) })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedButton(enabled = valid && !probing, onClick = {
                        probing = true
                        scope.launch {
                            try { check = state.testEndpoint(address) } finally { probing = false }
                        }
                    }) { Text(if (probing) tr("Проверяем…", "Checking…") else tr("Проверить", "Test")) }
                    Button(enabled = valid && address != state.server && state.busy == null && !probing, onClick = {
                        if (state.username != null) confirm = true else state.connect(address)
                    }) { Text(tr("Сохранить", "Save")) }
                }
                check?.let {
                    Text(if (it) tr("Сервер отвечает", "Server is reachable") else tr("Сервер не ответил", "Server did not respond"),
                        color = if (it) LocalPalette.current.success else LocalPalette.current.error)
                }
            }
            Action(tr("Каталог моделей", "Model catalog"), tr("Обновить список моделей сервера.", "Reload available models."),
                tr("Загрузить", "Reload"), enabled = state.username != null && state.busy == null, onClick = state::reloadModels)
        }
    }, second = {
        SettingsGroup(tr("Модели", "Models")) {
            val options = listOf("" to tr("Автовыбор", "Automatic")) +
                (state.models.map { it.id } + listOfNotNull(prefs.defaultModel.takeIf(String::isNotBlank))).distinct().map { it to it }
            Choice(tr("Модель по умолчанию", "Default model"), tr("Для новых чатов.", "Used for new chats."), prefs.defaultModel,
                options, enabled = options.size > 1) { state.updatePreferences(prefs.copy(defaultModel = it)) }
            Toggle(tr("Запоминать модель в чате", "Remember each chat’s model"), "", prefs.rememberChatModel) {
                state.updatePreferences(prefs.copy(rememberChatModel = it))
            }
            Toggle(tr("Выбирать замену", "Pick a replacement"), tr("Если предпочтительная модель недоступна.",
                "Choose an available model if the preferred one is unavailable."), prefs.suggestModelReplacement) {
                state.updatePreferences(prefs.copy(suggestModelReplacement = it))
            }
        }
    })
    state.error?.let { Text(state.displayError(it), color = LocalPalette.current.error) }
    if (confirm) Confirm(tr("Сменить сервер?", "Change server?"),
        tr("На новом сервере нужно войти заново.", "You’ll need to sign in on the new server."),
        tr("Сменить", "Change"), dismiss = { confirm = false }) {
        confirm = false
        state.connect(address)
    }
}

@Composable
private fun AccessibilitySettings(state: ChatState) {
    val p = state.preferences
    SettingsColumns(first = {
        SettingsGroup(tr("Визуальные параметры", "Visual options")) {
            Toggle(tr("Повышенный контраст", "Higher contrast"), "", p.highContrast) { state.updatePreferences(p.copy(highContrast = it)) }
            Choice(tr("Анимации", "Motion"), "", p.motion,
                listOf(Motion.System to tr("Системные", "System"), Motion.Standard to tr("Обычные", "Standard"),
                    Motion.Reduced to tr("Минимальные", "Reduced"))) { state.updatePreferences(p.copy(motion = it)) }
            Toggle(tr("Рамка фокуса", "Focus outline"), tr("Выделяет поля при клавиатурной навигации.",
                "Highlights fields during keyboard navigation."), p.focusOutline) { state.updatePreferences(p.copy(focusOutline = it)) }
            Toggle(tr("Учитывать масштаб системы", "Use system text scaling"), "", p.systemTextScale) {
                state.updatePreferences(p.copy(systemTextScale = it))
            }
        }
    }, second = {
        SettingsGroup(tr("Клавиатура и озвучивание", "Keyboard & screen reader")) {
            Toggle(tr("Озвучивать новые ответы", "Announce new replies"), "", p.announceAnswers) {
                state.updatePreferences(p.copy(announceAnswers = it))
            }
            Toggle(tr("Озвучивать обновление", "Announce refresh status"), "", p.announceRefresh) {
                state.updatePreferences(p.copy(announceRefresh = it))
            }
            SettingRow(tr("Поиск по чатам", "Search chats"), "") { Text("⌘ / Ctrl + K") }
            SettingRow(tr("Новый чат", "New chat"), "") { Text("⌘ / Ctrl + N") }
            SettingRow(tr("Настройки", "Settings"), "") { Text("⌘ / Ctrl + ,") }
            SettingRow(tr("Закрыть панель", "Close panel"), "") { Text("Esc") }
        }
    })
}

@Composable
private fun AccountSettings(state: ChatState, close: () -> Unit) {
    val p = state.preferences
    val clipboard = LocalClipboardManager.current
    var confirm by remember { mutableStateOf<String?>(null) }
    var exported by remember { mutableStateOf(false) }
    SettingsColumns(first = {
        SettingsGroup(tr("Аккаунт", "Account")) {
            SettingRow(tr("Имя пользователя", "Username"), "") { Text(state.username ?: tr("Вы не вошли", "Signed out")) }
            Action(tr("Выйти из аккаунта", "Sign out"), tr("Завершить текущий сеанс.", "End the current session."),
                tr("Выйти", "Sign out"), enabled = state.username != null && state.busy == null) { confirm = "logout" }
        }
    }, second = {
        SettingsGroup(tr("Данные и конфиденциальность", "Data & privacy")) {
            Action(tr("Экспорт настроек", "Export settings"), if (exported) tr("JSON скопирован.", "JSON copied.")
                else tr("Файл JSON или копирование, в зависимости от платформы.", "Save or copy a JSON file, depending on platform."),
                tr("Экспорт", "Export")) {
                state.exportPreferences()?.let { clipboard.setText(AnnotatedString(it)); exported = true }
            }
            Toggle(tr("Сохранять локальные черновики", "Save local drafts"), tr("Между запусками на этом устройстве.",
                "Keep drafts on this device between launches."), p.saveLocalDrafts, enabled = p.keepDrafts) {
                state.updatePreferences(p.copy(saveLocalDrafts = it))
            }
            Action(tr("Очистить черновики", "Clear drafts"), tr("Удалить только локальные черновики этого аккаунта.",
                "Remove this account’s local drafts."), tr("Очистить", "Clear"), enabled = state.username != null && state.busy == null) {
                confirm = "drafts"
            }
        }
    })
    confirm?.let { action ->
        val logout = action == "logout"
        Confirm(
            if (logout) tr("Выйти из аккаунта?", "Sign out?") else tr("Очистить черновики?", "Clear drafts?"),
            if (logout) tr("Нужно будет войти снова.", "You’ll need to sign in again.")
                else tr("Сохранённые черновики этого аккаунта будут удалены с устройства.", "This account’s saved drafts will be removed from this device."),
            if (logout) tr("Выйти", "Sign out") else tr("Очистить", "Clear"), dismiss = { confirm = null },
        ) {
            confirm = null
            if (logout) { state.logout(); close() } else state.clearDrafts()
        }
    }
}

@Composable
private fun GeneralSettings(state: ChatState) {
    val p = state.preferences
    var reset by remember { mutableStateOf(false) }
    SettingsColumns(first = {
        SettingsGroup(tr("Приложение", "Application")) {
            Choice(tr("Язык интерфейса", "Interface language"), "", p.language,
                listOf(AppLanguage.Russian to "Русский", AppLanguage.English to "English", AppLanguage.System to tr("Системный", "System"))) {
                state.updatePreferences(p.copy(language = it))
            }
            Toggle(tr("Открывать последний чат", "Reopen the last chat"), tr("После входа в аккаунт.", "After signing in."),
                p.reopenChat) { state.updatePreferences(p.copy(reopenChat = it)) }
            Toggle(tr("Подтверждать выход при отправке", "Confirm exit while sending"), tr("При закрытии окна или выходе кнопкой назад.",
                "When closing the window or leaving via Back."), p.confirmWhileSending) {
                state.updatePreferences(p.copy(confirmWhileSending = it))
            }
            Toggle(tr("Подсказки клавиатуры", "Keyboard hints"), "", p.keyboardHints) {
                state.updatePreferences(p.copy(keyboardHints = it))
            }
        }
    }, second = {
        SettingsGroup(tr("О Nexo", "About Nexo")) {
            SettingRow(tr("Версия", "Version"), "") { Text("1.0") }
            SettingRow(tr("Платформы", "Platforms"), "") { Text("Desktop · Android · iOS") }
            Action(tr("Восстановить настройки", "Restore defaults"), tr("Оформление и параметры клиента вернутся к исходным.",
                "Reset appearance and client preferences."), tr("Сбросить", "Reset")) { reset = true }
        }
    })
    if (reset) Confirm(tr("Сбросить настройки?", "Reset preferences?"),
        tr("Будут восстановлены исходные параметры оформления и работы клиента.", "Restore all appearance and client preferences."),
        tr("Сбросить", "Reset"), dismiss = { reset = false }) {
        reset = false
        state.updatePreferences(ClientPreferences())
    }
}

@Composable
internal fun Confirm(title: String, detail: String, label: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = { Text(detail) },
        confirmButton = { TextButton(onClick = confirm) { Text(label) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(tr("Отмена", "Cancel")) } })
}

@Composable
private fun SettingsColumns(first: @Composable ColumnScope.() -> Unit, second: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = Arrangement.spacedBy(13.dp)
        if (maxWidth >= 720.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = gap) {
                Column(Modifier.weight(1f), verticalArrangement = gap, content = first)
                Column(Modifier.weight(1f), verticalArrangement = gap, content = second)
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = gap) { first(); second() }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Surface(Modifier.fillMaxWidth(), color = p.panel, shape = RoundedCornerShape(15.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, p.line)) {
        Column {
            Text(title, Modifier.padding(horizontal = 14.dp, vertical = 11.dp), fontWeight = FontWeight.ExtraBold)
            content()
        }
    }
}

@Composable
private fun SettingRow(title: String, detail: String, modifier: Modifier = Modifier, control: @Composable RowScope.() -> Unit) {
    val p = LocalPalette.current
    HorizontalDivider(color = p.line)
    Row(modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).padding(horizontal = 13.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            if (detail.isNotEmpty()) Text(detail, color = p.muted, fontSize = 12.sp)
        }
        control()
    }
}

@Composable
private fun Toggle(title: String, detail: String, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    SettingRow(title, detail) { Switch(checked = checked, onCheckedChange = change, enabled = enabled,
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = title }) }
}

@Composable
private fun <T> Choice(title: String, detail: String, value: T, options: List<Pair<T, String>>, enabled: Boolean = true,
    change: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    SettingRow(title, detail) {
        Box {
            OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.widthIn(max = 164.dp),
                contentPadding = PaddingValues(start = 9.dp, end = 4.dp, top = 5.dp, bottom = 5.dp)) {
                Text(options.find { it.first == value }?.second.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                Icon(Icons.Default.ArrowDropDown, null, Modifier.size(19.dp))
            }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (key, label) ->
                    DropdownMenuItem(text = { Text(label) }, onClick = { change(key); expanded = false },
                        trailingIcon = if (value == key) { { Icon(Icons.Default.Check, null) } } else null)
                }
            }
        }
    }
}

@Composable
private fun Action(title: String, detail: String, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    SettingRow(title, detail) { OutlinedButton(onClick = onClick, enabled = enabled) { Text(label) } }
}
