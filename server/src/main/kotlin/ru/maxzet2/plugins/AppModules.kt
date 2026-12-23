package ru.maxzet2.plugins

import org.koin.dsl.module
import ru.maxzet2.db.ExposedChatRepository
import ru.maxzet2.db.ExposedMessageRepository
import ru.maxzet2.service.ChatService
import ru.maxzet2.service.ChatWorkflows
import ru.maxzet2.service.RemoteModels
import ru.maxzet2.service.RemoteNotifications

fun appModule(
    chats: ChatService,
    models: RemoteModels,
    workflows: ChatWorkflows,
    notifications: RemoteNotifications,
) = module {
    single { chats }
    single { models }
    single { workflows }
    single { notifications }
}

fun chatService() = ChatService(ExposedChatRepository(), ExposedMessageRepository())
