package ru.maxzet2.client

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ColumnScope.ChatBody(state: ChatState, compact: Boolean) {
    val p = LocalPalette.current
    val prefs = state.preferences
    val messages = state.branch
    val list = rememberLazyListState()
    val width = Modifier.widthIn(max = prefs.width.max.dp).fillMaxWidth().padding(horizontal = if (compact) 15.dp else 24.dp)
    val chat = state.chat
    var previousChat by remember { mutableStateOf<String?>(null) }
    var previousTail by remember { mutableStateOf<String?>(null) }
    val tail = messages.lastOrNull()?.id
    LaunchedEffect(chat, tail) {
        val wasAtEnd = list.layoutInfo.visibleItemsInfo.lastOrNull()?.key == previousTail || !list.canScrollForward
        if (messages.isNotEmpty() && (chat != previousChat || prefs.followMessages && wasAtEnd)) {
            list.scrollToItem(messages.lastIndex)
        }
        previousChat = chat
        previousTail = tail
    }

    if (chat == null) {
        Box(width.weight(1f).background(Brush.verticalGradient(listOf(p.background, p.soft.copy(alpha = .37f), p.background))),
            contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
                NexoMark()
                Text(tr("Чем могу помочь?", "How can I help?"), style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold)
                Text(tr("Напишите сообщение, чтобы начать диалог.", "Write a message to start a conversation."), color = p.muted)
            }
        }
    } else {
        LazyColumn(width.weight(1f), state = list, contentPadding = PaddingValues(top = 22.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (messages.isEmpty()) item {
                Text(tr("В этом чате пока нет сообщений.", "This chat has no messages yet."), color = p.muted)
            }
            items(messages, key = { it.id }) { message ->
                if (message.role == "USER") Question(state, message, compact) else Answer(state, message, tail == message.id)
            }
        }
    }

    Column(width) {
        val status = when {
            state.busy != null -> state.busy
            state.error != null -> state.displayError(state.error.orEmpty())
            state.models.isEmpty() -> tr("Нет доступных моделей. Проверьте сервер.", "No available models. Check the server.")
            state.generating -> tr("Ждём ответ модели…", "Waiting for the model…")
            else -> null
        }
        if (status != null) {
            Row(Modifier.fillMaxWidth().padding(bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.busy != null && prefs.motion != Motion.Reduced) {
                    CircularProgressIndicator(Modifier.size(15.dp), color = p.accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(status, Modifier.weight(1f).padding(vertical = 5.dp),
                    color = if (state.error == null) p.muted else p.error, fontSize = 13.sp)
                state.retry?.let { TextButton(onClick = it) { Text(tr("Повторить", "Retry")) } }
            }
        }
        Composer(state)
        if (!compact && prefs.keyboardHints) {
            val hint = when (prefs.sendKey) {
                SendKey.Enter -> tr("Enter — отправить · Shift + Enter — новая строка", "Enter to send · Shift + Enter for a new line")
                SendKey.ModifiedEnter -> tr("⌘ / Ctrl + Enter — отправить", "⌘ / Ctrl + Enter to send")
                SendKey.Button -> tr("Enter — новая строка", "Enter for a new line")
            }
            Text(hint, Modifier.padding(start = 9.dp, top = 7.dp), color = p.muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(if (compact) 8.dp else 15.dp))
    }
}

@Composable
private fun Question(state: ChatState, message: Message, compact: Boolean) {
    val p = LocalPalette.current
    val siblings = state.tree.filter { it.role == "USER" && it.parentId == message.parentId }
    val index = siblings.indexOf(message)
    val enabled = state.busy == null && state.editing == null && !state.generating
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(tr("Вы", "You"), fontSize = 12.sp, color = p.muted, modifier = Modifier.padding(end = 4.dp))
        Surface(Modifier.widthIn(max = if (compact) 330.dp else 485.dp), shape = RoundedCornerShape(15.dp),
            color = p.soft, border = androidx.compose.foundation.BorderStroke(1.dp, p.softLine)) {
            SelectionContainer {
                Text(message.content, Modifier.padding(horizontal = 13.dp, vertical = 10.dp), style = state.preferences.readingStyle(),
                    color = p.ink)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { state.edit(message) }, enabled = enabled, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Edit, tr("Изменить вопрос", "Edit question"), Modifier.size(16.dp), tint = if (enabled) p.muted else p.line)
            }
            if (state.preferences.showBranches && siblings.size > 1) {
                IconButton(onClick = { siblings.getOrNull(index - 1)?.let(state::switchBranch) },
                    enabled = enabled && index > 0, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, tr("Предыдущая ветка", "Previous branch"))
                }
                Text("${index + 1} / ${siblings.size}", color = p.muted, fontSize = 12.sp)
                IconButton(onClick = { siblings.getOrNull(index + 1)?.let(state::switchBranch) },
                    enabled = enabled && index < siblings.lastIndex, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, tr("Следующая ветка", "Next branch"))
                }
            }
        }
    }
}

@Composable
private fun Answer(state: ChatState, message: Message, last: Boolean) {
    val p = LocalPalette.current
    val prefs = state.preferences
    val style = prefs.readingStyle()
    val clipboard = LocalClipboardManager.current
    val answer = when (message.status) {
        "FAILED" -> tr("Не удалось получить ответ. Измените вопрос и отправьте заново.",
            "A reply could not be generated. Edit your question and try again.")
        "GENERATING" -> tr("Идёт генерация…", "Generating…")
        else -> message.content.ifBlank { tr("Модель вернула пустой ответ.", "The model returned an empty reply.") }
    }
    Column(Modifier.fillMaxWidth().then(if (last && message.status == "DONE" && prefs.announceAnswers) {
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    } else Modifier), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            NexoMark(small = true)
            Text("Nexo", fontWeight = FontWeight.ExtraBold)
            if (prefs.showMessageModel) message.modelName?.let { Text(it, color = p.muted, fontSize = 11.sp) }
        }
        SelectionContainer {
            val blocks = remember(answer) { replyBlocks(answer) }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val pairCards = maxWidth >= 570.dp && prefs.readingSize <= 20
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val sections = blocks.fold(mutableListOf<MutableList<ReplyBlock>>()) { groups, block ->
                        val lastGroup = groups.lastOrNull()
                        if (pairCards && block.card && lastGroup?.size == 1 && lastGroup.first().card) {
                            lastGroup.add(block)
                        } else groups.add(mutableListOf(block))
                        groups
                    }
                    sections.forEach { section ->
                        if (!section.first().card) {
                            val text = section.single()
                            text.title?.let {
                                Text(it, style = style.copy(fontSize = (prefs.readingSize + 13).sp,
                                    lineHeight = (prefs.readingSize + 18).sp), fontWeight = FontWeight.ExtraBold, color = p.ink)
                            }
                            if (text.body.isNotBlank()) Text(text.body, style = style, color = p.ink)
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                section.forEach { block ->
                                    Surface(Modifier.weight(1f), color = p.panel, shape = RoundedCornerShape(12.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, p.line)) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            block.title?.let {
                                                Text(it, style = style.copy(fontSize = (prefs.readingSize + 2).sp),
                                                    fontWeight = FontWeight.Bold, color = p.accent)
                                            }
                                            if (block.body.isNotBlank()) Text(block.body, style = style, color = p.ink)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (message.status == "DONE" && message.content.isNotBlank()) {
            TextButton(onClick = {
                val copy = if (prefs.copyStyle == CopyStyle.Markdown) message.content else plainReply(message.content)
                clipboard.setText(AnnotatedString(copy))
                state.refreshNotice = if (state.english) "Reply copied" else "Ответ скопирован"
            }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 3.dp)) {
                Text(tr("Копировать", "Copy"), color = p.muted, fontSize = 12.sp)
            }
        }
    }
}

private data class ReplyBlock(val title: String?, val body: String, val card: Boolean = false)

private fun replyBlocks(reply: String): List<ReplyBlock> {
    val result = mutableListOf<ReplyBlock>()
    for (paragraph in reply.split(Regex("\\n\\s*\\n")).filter(String::isNotBlank)) {
        val heading = paragraph.lineSequence().firstOrNull()
        val level = heading?.takeWhile { it == '#' }?.length ?: 0
        if (heading != null && level in 1..4 && heading.getOrNull(level) == ' ') {
            result += ReplyBlock(heading.substring(level + 1), paragraph.substringAfter('\n', ""), card = level >= 3)
        } else {
            val previous = result.lastOrNull()
            if (previous?.title != null && previous.body.isEmpty()) result[result.lastIndex] = previous.copy(body = paragraph)
            else result += ReplyBlock(null, paragraph)
        }
    }
    return result
}

internal fun plainReply(value: String): String = value.lineSequence()
    .filterNot { it.trimStart().startsWith("```") }
    .joinToString("\n") { it.replace(Regex("^#{1,6}\\s+"), "") }
    .replace(Regex("\\*\\*([^*]+)\\*\\*|__([^_]+)__")) { it.groupValues[1].ifEmpty { it.groupValues[2] } }
    .replace(Regex("`([^`]+)`")) { it.groupValues[1] }
    .replace(Regex("\\[([^]]+)]\\(([^)]+)\\)"), "$1 ($2)")

@Composable
private fun Composer(state: ChatState) {
    val p = LocalPalette.current
    val prefs = state.preferences
    val shape = RoundedCornerShape(15.dp)
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(p.raised, shape)
        .border(if (focused && prefs.focusOutline) 2.dp else 1.dp, if (focused && prefs.focusOutline) p.accent else p.softLine, shape)
        .padding(7.dp)) {
        if (state.editing != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Новая ветка", "New branch"), Modifier.weight(1f).padding(start = 9.dp),
                    color = p.accent, fontWeight = FontWeight.Bold)
                TextButton(onClick = state::cancelEdit, enabled = state.busy == null) { Text(tr("Отмена", "Cancel")) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val text = prefs.readingStyle()
            BasicTextField(value = state.draft, onValueChange = state::changeDraft, enabled = state.busy == null,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp)
                    .onFocusChanged { focused = it.hasFocus }.onPreviewKeyEvent {
                        if (it.key != Key.Enter || it.isShiftPressed || it.type != KeyEventType.KeyDown) {
                            false
                        } else {
                            val send = when (prefs.sendKey) {
                                SendKey.Enter -> true
                                SendKey.ModifiedEnter -> it.isCtrlPressed || it.isMetaPressed
                                SendKey.Button -> false
                            }
                            if (send) state.send()
                            send
                        }
                    },
                textStyle = text.copy(color = p.ink), maxLines = if (prefs.growComposer) 6 else 3,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = prefs.keyboardCorrections),
                cursorBrush = SolidColor(p.accent),
                decorationBox = { field ->
                    Box {
                        if (state.draft.isEmpty()) Text(tr("Спросите Nexo…", "Ask Nexo…"), color = p.muted,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = text)
                        field()
                    }
                })
            FilledIconButton(onClick = state::send, enabled = state.canSend && state.draft.isNotBlank(), shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Default.KeyboardArrowUp, tr("Отправить", "Send"), Modifier.size(23.dp))
            }
        }
    }
}
