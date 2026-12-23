@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package ru.maxzet2.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

internal data class Recent(val id: String, val title: String, val last: String)

class ChatState(
    private val scope: CoroutineScope,
    initialServer: String,
    private val saveServer: (String) -> Unit,
) {
    private enum class RefreshMode { Manual, Automatic }

    private val api = NexoApi()
    private val drafts = mutableMapOf<String?, String>()
    private val selected = mutableStateMapOf<String, String>()
    private val pending = mutableMapOf<Prompt, String>()
    private val chatModels = mutableMapOf<String, String>()
    private var refreshJob: Job? = null
    private var draftSaveJob: Job? = null
    private var services = ClientServices()

    internal var preferences by mutableStateOf(ClientPreferences())
        private set
    internal var foreground = true
    internal var systemLanguage = "ru"
    internal val english get() = preferences.language.isEnglish(systemLanguage)
    private fun words(ru: String, en: String) = if (english) en else ru
    internal var syncingError by mutableStateOf(false)
        private set
    internal var sending by mutableStateOf(false)
        private set
    var settingsOpen by mutableStateOf(false)

    fun configure(services: ClientServices) {
        this.services = services
        preferences = readPreferences(services.read("preferences"))
    }

    internal fun updatePreferences(next: ClientPreferences) {
        if (next == preferences) return
        val old = preferences
        preferences = next
        saveRecord("preferences", localFormat.encodeToString(next))
        if (!next.autoRefresh && refreshing && currentRefresh == RefreshMode.Automatic) cancelRefresh()
        if (next.defaultModel != old.defaultModel || next.rememberChatModel != old.rememberChatModel) {
            selectModelForChat()
        }
        if (next.keepDrafts != old.keepDrafts || next.saveLocalDrafts != old.saveLocalDrafts ||
            next.rememberChatModel != old.rememberChatModel || next.reopenChat != old.reopenChat
        ) persistLocalMemory()
    }

    internal fun exportPreferences(): String? {
        val json = localFormat.encodeToString(preferences)
        val export = services.exportSettings ?: return json
        return if (runCatching { export(json) }.isSuccess) null else json
    }

    internal fun sendTestNotice() {
        val title = words("Тестовое уведомление Nexo", "Nexo test notification")
        val detail = words("Проверьте выбранные параметры уведомлений.", "Check your notification preferences.")
        if (!systemNotice(title, detail, requestPermission = true)) refreshNotice = title
    }

    private fun systemNotice(title: String, body: String, requestPermission: Boolean = false): Boolean {
        if (preferences.quietMode && !requestPermission) return false
        val visibleTitle = if (preferences.notificationPreview == NoticePreview.Private) "Nexo" else title
        val visibleBody = if (preferences.notificationPreview == NoticePreview.Details) body else ""
        return services.notify(visibleTitle, visibleBody, preferences.notificationSound, requestPermission)
    }

    private var currentRefresh: RefreshMode? = null

    private fun cancelRefresh() {
        refreshJob?.cancel()
        refreshJob = null
        currentRefresh = null
        refreshing = false
    }

    private var session by mutableStateOf<Session?>(null)
    internal val username get() = session?.username
    private val token get() = checkNotNull(session).token

    internal var server by mutableStateOf(initialServer)
    internal var models by mutableStateOf(emptyList<Model>())
    internal var model by mutableStateOf("")
    internal var recent by mutableStateOf(emptyList<Recent>())
    internal var chat by mutableStateOf<String?>(null)
    internal var tree by mutableStateOf(emptyList<Message>())
    internal var draft by mutableStateOf("")
    internal var busy by mutableStateOf<String?>(null)
    internal var refreshing by mutableStateOf(false)
        private set
    internal var refreshNotice by mutableStateOf<String?>(null)
    internal var error by mutableStateOf<String?>(null)
    internal var retry by mutableStateOf<(() -> Unit)?>(null)
    var editing by mutableStateOf<String?>(null)
        private set
    var menuOpen by mutableStateOf(false)

    internal val branch: List<Message>
        get() {
            val byId = tree.associateBy { it.id }
            val leaf = selected[chat]?.let { byId[it] } ?: tree.lastOrNull()
            return generateSequence(leaf) { byId[it.parentId] }.take(tree.size).toList().asReversed()
        }

    internal val generating get() = tree.any { it.status == "GENERATING" }
    fun needsExitConfirmation(): Boolean = preferences.confirmWhileSending && (sending || generating)

    internal fun displayError(message: String): String {
        if (!english) return message
        return when (message) {
            "Сессия истекла. Войдите снова." -> "Your session expired. Sign in again."
            "Неверное имя пользователя или пароль." -> "Invalid username or password."
            "Это имя уже занято." -> "This username is already taken."
            "Слишком много попыток. Попробуйте позже." -> "Too many attempts. Try again later."
            "В чате уже идёт генерация. Обновите диалог позже." -> "A reply is already being generated. Refresh the chat later."
            "Модель недоступна. Выберите другую." -> "This model is unavailable. Choose another."
            "Диалог или сообщение не найдено." -> "Chat or message not found."
            "Модель не ответила. Попробуйте ещё раз." -> "The model did not reply. Try again."
            "Ответ ещё не получен. Повторите запрос для уточнения результата." -> "No reply yet. Retry to check the result."
            "Вы вышли на этом устройстве, но сервер не подтвердил завершение сеанса." ->
                "You signed out on this device. The server could not confirm the session ended."
            else -> "The request failed. Check your input, connection and server."
        }
    }

    internal val canSend get() = session != null && busy == null && !generating && model.isNotEmpty() &&
        (chat == null || editing != null || branch.lastOrNull()?.let { it.role == "ASSISTANT" && it.status == "DONE" } == true)

    private fun request(
        label: String? = null,
        onRetry: (() -> Unit)? = null,
        refresh: RefreshMode? = null,
        action: suspend () -> Unit,
    ) {
        if (busy != null || (refresh != null && refreshing)) return
        if (refresh == null) {
            cancelRefresh()
            busy = label
        } else {
            currentRefresh = refresh
            refreshing = true
        }
        if (refresh != RefreshMode.Automatic) {
            refreshNotice = null
            error = null
            retry = null
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val failure = e as? Failure
                val expired = failure?.status == 401 && session != null
                if (refresh == RefreshMode.Automatic && !expired) {
                    if (!syncingError && preferences.notifySyncFailure) {
                        systemNotice(words("Сбой синхронизации", "Sync failed"), words("Сервер не ответил.", "The server did not respond."))
                    }
                    syncingError = true
                    return@launch
                }
                if (refresh == RefreshMode.Manual && !expired) {
                    syncingError = true
                    if (!preferences.refreshFailures) return@launch
                }
                if (expired) {
                    persistLocalMemory()
                    clearAccount()
                }
                error = when {
                    expired -> "Сессия истекла. Войдите снова."
                    failure?.status == 401 -> "Неверное имя пользователя или пароль."
                    failure?.status == 409 && session == null -> "Это имя уже занято."
                    failure?.status == 429 -> "Слишком много попыток. Попробуйте позже."
                    else -> when (failure?.code) {
                        "insecure_server" -> "Для удалённого сервера нужен HTTPS. Измените адрес в настройках."
                        "chat_busy" -> "В чате уже идёт генерация. Обновите диалог позже."
                        "model_not_found" -> "Модель недоступна. Выберите другую."
                        "invalid_request" -> if (session == null) {
                            "Сервер отклонил данные. Проверьте имя и пароль."
                        } else {
                            "Сервер отклонил запрос. Проверьте текст и выбранную ветку."
                        }
                        "chat_not_found", "message_not_found" -> "Диалог или сообщение не найдено."
                        "inference_failed", "inference_timeout" -> "Модель не ответила. Попробуйте ещё раз."
                        "workflow_timeout" -> "Ответ ещё не получен. Повторите запрос для уточнения результата."
                        else -> "Не удалось выполнить запрос. Проверьте сервер и соединение."
                    }
                }
                if (!expired) retry = onRetry
            } finally {
                if (refresh == null) {
                    busy = null
                } else if (refreshJob === coroutineContext.job) {
                    refreshJob = null
                    currentRefresh = null
                    refreshing = false
                }
            }
        }
        if (refresh != null) refreshJob = job
        job.start()
    }

    internal fun authenticate(username: String, password: String, register: Boolean) {
        if (session != null) return
        request(if (register) words("Создаём аккаунт…", "Creating account…") else words("Входим…", "Signing in…")) {
            session = api.authenticate(server, username.trim(), password, register)
            val memory = readLocalMemory()
            if (preferences.keepDrafts && preferences.saveLocalDrafts) {
                drafts.putAll(memory.drafts)
                draft = memory.newChatDraft
            }
            if (preferences.rememberChatModel) chatModels.putAll(memory.models)
            loadAccount()
            val lastChat = memory.lastChat
            if (preferences.reopenChat && lastChat != null && recent.any { it.id == lastChat }) {
                showChat(lastChat, api.tree(server, token, lastChat))
            }
        }
    }

    internal fun logout() = connect(server, signOut = true)

    internal fun connect(address: String, signOut: Boolean = false) {
        if (busy != null) return
        if (address == server && !signOut) {
            if (session != null) request(words("Загружаем данные аккаунта…", "Loading account…")) { loadAccount() }
            return
        }
        val former = session
        val formerServer = server
        persistLocalMemory()
        clearAccount()
        error = null
        if (address != server) {
            server = address
            saveServer(address)
        }
        if (former != null) {
            request(words("Завершаем сеанс…", "Signing out…")) {
                try {
                    api.logout(formerServer, former.token)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if ((e as? Failure)?.status != 401) {
                        error = "Вы вышли на этом устройстве, но сервер не подтвердил завершение сеанса."
                    }
                }
            }
        }
    }

    private fun clearAccount() {
        session = null
        selected.clear()
        drafts.clear()
        chatModels.clear()
        pending.clear()
        syncingError = false
        recent = emptyList()
        chat = null
        tree = emptyList()
        editing = null
        draft = ""
        models = emptyList()
        model = ""
        menuOpen = false
        retry = null
    }

    internal fun refreshChats() = refreshChats(RefreshMode.Manual)

    internal suspend fun autoRefresh(intervalMillis: Long = 30_000) {
        while (session != null) {
            delay(intervalMillis)
            if (preferences.autoRefresh && (!preferences.refreshOnlyInForeground || foreground)) {
                refreshChats(RefreshMode.Automatic)
            }
        }
    }

    private fun refreshChats(mode: RefreshMode) {
        if (session == null) return
        request(onRetry = ::refreshChats, refresh = mode) {
            val started = TimeSource.Monotonic.markNow()
            val id = chat
            val historyChanged: Boolean
            val chatChanged: Boolean
            try {
                val updated = fetchRecent()
                historyChanged = recent != updated
                if (historyChanged) recent = updated
                chatChanged = id != null && refreshOpenChat(id)
                syncingError = false
            } finally {
                // Keep the spinner visible even when the response arrives before the next frame.
                if (preferences.motion != Motion.Reduced) delay(500.milliseconds - started.elapsedNow())
            }
            if (mode == RefreshMode.Manual) {
                val notice = when {
                    historyChanged && chatChanged -> words("Список и открытый чат обновлены", "History and open chat updated")
                    historyChanged -> words("Список чатов обновлён", "Chat history updated")
                    chatChanged -> words("Чат обновлён", "Chat updated")
                    else -> null
                }
                if (preferences.refreshSuccess) refreshNotice = notice
                if (preferences.notifyHistoryChange && notice != null) systemNotice(notice, "")
            }
        }
    }

    private suspend fun refreshOpenChat(id: String): Boolean {
        val updated = api.tree(server, token, id)
        if (tree == updated) return false
        val generatingIds = tree.filter { it.role == "ASSISTANT" && it.status == "GENERATING" }.map { it.id }.toSet()
        tree = updated
        if (updated.any { it.id in generatingIds && it.status == "DONE" }) answerReady()
        val selectedId = selected[id]
        updated.find { it.id == selectedId }?.let { selectTip(id, it) }
        return true
    }

    private suspend fun fetchRecent(): List<Recent> {
        val summaries = api.recent(server, token)
        val cached = recent.associateBy { it.id }
        return summaries.map { Recent(it.chatId, it.title.ifBlank { words("Пустой чат", "Empty chat") }, cached[it.chatId]?.last.orEmpty()) }
    }

    private suspend fun loadAccount() {
        recent = fetchRecent()
        models = api.models(server, token)
        selectModelForChat()
    }

    internal fun reloadModels() {
        if (session == null) return
        request(words("Загружаем модели…", "Loading models…"), ::reloadModels) {
            models = api.models(server, token)
            val previous = model
            selectModelForChat()
            if (preferences.suggestModelReplacement && previous.isNotEmpty() && previous != model && model.isNotEmpty()) {
                refreshNotice = words("Выбрана доступная модель: $model", "Using an available model: $model")
            }
        }
    }

    internal suspend fun testEndpoint(address: String): Boolean =
        withTimeoutOrNull(8_000) {
            try {
                api.probe(address)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        } ?: false

    internal fun chooseModel(id: String) {
        if (busy != null || models.none { it.id == id }) return
        model = id
        chat?.let {
            if (preferences.rememberChatModel) {
                chatModels[it] = id
                persistLocalMemory()
            }
        }
    }

    private fun selectModelForChat() {
        val remembered = if (preferences.rememberChatModel) chatModels[chat] else null
        val preferred = remembered ?: preferences.defaultModel
        val usable = models.filter { it.state == "READY" }.ifEmpty { models }
        model = usable.firstOrNull { it.id == preferred }?.id
            ?: usable.firstOrNull { preferred.isEmpty() || preferences.suggestModelReplacement }?.id
            ?: ""
    }

    internal fun open(id: String?) {
        if (busy != null || session == null) return
        menuOpen = false
        if (id == chat && editing == null) return
        request(words("Открываем чат…", "Opening chat…"), { open(id) }) {
            showChat(id, if (id == null) emptyList() else api.tree(server, token, id))
        }
    }

    private fun showChat(id: String?, nodes: List<Message>) {
        if (editing == null && preferences.keepDrafts) drafts[chat] = draft
        editing = null
        chat = id
        draft = if (preferences.keepDrafts) drafts[id].orEmpty() else ""
        tree = nodes
        selectModelForChat()
        if (id != null) {
            val last = recent.find { it.id == id }?.last
            if (!last.isNullOrEmpty() && id !in selected) selected[id] = last
            rememberChat(id)
        }
        persistLocalMemory()
    }

    private fun rememberChat(id: String) {
        val title = tree.firstOrNull { it.role == "USER" }?.content?.take(64) ?: words("Пустой чат", "Empty chat")
        recent = listOf(Recent(id, title, branch.lastOrNull()?.id.orEmpty())) + recent.filterNot { it.id == id }
    }

    internal fun switchBranch(node: Message) {
        val id = chat ?: return
        selectTip(id, node)
        error = null
        retry = null
    }

    private fun selectTip(id: String, node: Message) {
        var tip = node
        val children = tree.groupBy { it.parentId }
        while (true) tip = children[tip.id]?.lastOrNull() ?: break
        selected[id] = tip.id
    }

    internal fun edit(message: Message) {
        drafts[chat] = draft
        editing = message.id
        changeDraft(message.content)
    }

    fun cancelEdit() {
        if (busy != null) return
        editing = null
        changeDraft(drafts[chat].orEmpty())
    }

    internal fun changeDraft(value: String) {
        draft = value
        error = null
        retry = null
        if (editing == null && preferences.keepDrafts && preferences.saveLocalDrafts) {
            draftSaveJob?.cancel()
            draftSaveJob = scope.launch {
                delay(350)
                persistLocalMemory()
            }
        }
    }

    private val memoryKey get() = session?.let { "chat-memory|$server|${it.userId}" }

    private fun readLocalMemory(): LocalChatMemory = memoryKey?.let(services.read)?.let {
        runCatching { localFormat.decodeFromString<LocalChatMemory>(it) }.getOrNull()
    } ?: LocalChatMemory()

    private fun persistLocalMemory() {
        val key = memoryKey ?: return
        val saveDrafts = preferences.keepDrafts && preferences.saveLocalDrafts
        val saved = if (saveDrafts) drafts.toMutableMap() else mutableMapOf()
        if (saveDrafts && editing == null) saved[chat] = draft
        val value = LocalChatMemory(
            lastChat = chat.takeIf { preferences.reopenChat },
            newChatDraft = saved.remove(null).orEmpty(),
            drafts = saved.mapNotNull { (id, value) -> if (id != null && value.isNotBlank()) id to value else null }.toMap(),
            models = if (preferences.rememberChatModel) chatModels.toMap() else emptyMap(),
        )
        saveRecord(key, if (value == LocalChatMemory()) null else localFormat.encodeToString(value))
    }

    private fun saveRecord(key: String, value: String?) {
        runCatching { services.write(key, value) }.onFailure {
            refreshNotice = words("Не удалось сохранить данные на этом устройстве.", "Could not save data on this device.")
        }
    }

    internal fun clearDrafts() {
        draftSaveJob?.cancel()
        drafts.clear()
        if (editing == null) draft = ""
        persistLocalMemory()
    }

    private fun answerReady() {
        val title = words("Ответ готов", "Answer ready")
        if (preferences.notifyAnswer && !foreground) {
            systemNotice(title, recent.find { it.id == chat }?.title.orEmpty())
        }
    }

    internal fun send() {
        if (!canSend || draft.isBlank()) return
        val prompt = Prompt(chat, branch.lastOrNull()?.id, editing, model, draft.trim())
        sending = true
        request(words("Модель отвечает…", "The model is replying…"), ::send) {
            try {
                deliver(prompt)
            } finally {
                sending = false
            }
        }
    }

    private suspend fun deliver(prompt: Prompt) {
            val key = pending.getOrPut(prompt) { Uuid.random().toString() }
            val result = try {
                api.send(server, token, prompt, key)
            } catch (e: Failure) {
                if (e.code in setOf("inference_failed", "inference_timeout", "chat_busy", "invalid_request", "model_not_found")) {
                    pending.remove(prompt)
                }
                throw e
            }
            pending.remove(prompt)
            val parent = if (editing == null) prompt.parent else tree.find { it.id == editing }?.parentId
            tree = tree + listOf(
                Message(result.userNodeId, parent, "USER", prompt.text, "DONE"),
                Message(result.assistantNodeId, result.userNodeId, "ASSISTANT", result.text, "DONE", prompt.model),
            )
            if (editing == null) drafts.remove(chat)
            chat = result.chatId
            selected[result.chatId] = result.assistantNodeId
            editing = null
            draft = drafts[chat].orEmpty()
            if (preferences.rememberChatModel) chatModels[result.chatId] = model
            rememberChat(result.chatId)
            persistLocalMemory()
            answerReady()
    }

    fun close() {
        draftSaveJob?.cancel()
        persistLocalMemory()
        api.close()
    }
}
