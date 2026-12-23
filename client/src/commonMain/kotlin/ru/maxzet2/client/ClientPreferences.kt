package ru.maxzet2.client

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal enum class ThemeMode { System, Light, Dark }
internal enum class ThemeKit(val dark: Boolean) {
    Lavender(true), Ocean(true), Amber(true), Porcelain(false), Sage(false), Peach(false)
}
internal enum class ReadingFont { Manrope, Golos, Plex, Serif, System }
internal enum class Spacing { Compact, Normal, Relaxed }
internal enum class ReadingWidth(val max: Int) { Narrow(560), Medium(746), Wide(930) }
internal enum class SendKey { Enter, ModifiedEnter, Button }
internal enum class CopyStyle { Plain, Markdown }
internal enum class Motion { System, Standard, Reduced }
internal enum class NoticePreview { Title, Details, Private }
internal enum class AppLanguage { Russian, English, System }

@Immutable
@Serializable
internal data class ClientPreferences(
    val themeMode: ThemeMode = ThemeMode.Dark,
    val darkKit: ThemeKit = ThemeKit.Lavender,
    val lightKit: ThemeKit = ThemeKit.Porcelain,
    val readingFont: ReadingFont = ReadingFont.Manrope,
    val readingSize: Int = 16,
    val lineSpacing: Spacing = Spacing.Normal,
    val density: Spacing = Spacing.Normal,
    val width: ReadingWidth = ReadingWidth.Medium,
    val sendKey: SendKey = SendKey.Enter,
    val growComposer: Boolean = true,
    val keyboardCorrections: Boolean = true,
    val keepDrafts: Boolean = true,
    val showBranches: Boolean = true,
    val followMessages: Boolean = true,
    val showMessageModel: Boolean = true,
    val copyStyle: CopyStyle = CopyStyle.Plain,
    val autoRefresh: Boolean = true,
    val refreshSeconds: Int = 30,
    val refreshOnlyInForeground: Boolean = false,
    val refreshSuccess: Boolean = true,
    val refreshFailures: Boolean = true,
    val notifyAnswer: Boolean = true,
    val notifySyncFailure: Boolean = false,
    val notifyHistoryChange: Boolean = false,
    val notificationSound: Boolean = false,
    val notificationPreview: NoticePreview = NoticePreview.Title,
    val quietMode: Boolean = false,
    val defaultModel: String = "",
    val rememberChatModel: Boolean = true,
    val suggestModelReplacement: Boolean = true,
    val highContrast: Boolean = false,
    val motion: Motion = Motion.System,
    val focusOutline: Boolean = true,
    val systemTextScale: Boolean = true,
    val announceAnswers: Boolean = true,
    val announceRefresh: Boolean = false,
    val saveLocalDrafts: Boolean = true,
    val language: AppLanguage = AppLanguage.Russian,
    val reopenChat: Boolean = true,
    val confirmWhileSending: Boolean = true,
    val keyboardHints: Boolean = true,
) {
    fun kit(systemDark: Boolean): ThemeKit = when (themeMode) {
        ThemeMode.Dark -> darkKit
        ThemeMode.Light -> lightKit
        ThemeMode.System -> if (systemDark) darkKit else lightKit
    }

    fun selectKit(kit: ThemeKit): ClientPreferences = if (kit.dark) {
        copy(darkKit = kit, themeMode = ThemeMode.Dark)
    } else {
        copy(lightKit = kit, themeMode = ThemeMode.Light)
    }
}

@Serializable
internal data class LocalChatMemory(
    val lastChat: String? = null,
    val newChatDraft: String = "",
    val drafts: Map<String, String> = emptyMap(),
    val models: Map<String, String> = emptyMap(),
)

internal val localFormat = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }

internal fun readPreferences(value: String?): ClientPreferences {
    val decoded = value?.let { runCatching { localFormat.decodeFromString<ClientPreferences>(it) }.getOrNull() }
        ?: ClientPreferences()
    return decoded.copy(
        darkKit = decoded.darkKit.takeIf { it.dark } ?: ThemeKit.Lavender,
        lightKit = decoded.lightKit.takeUnless { it.dark } ?: ThemeKit.Porcelain,
        readingSize = decoded.readingSize.coerceIn(13, 24),
        refreshSeconds = decoded.refreshSeconds.takeIf { it in listOf(15, 30, 60, 120) } ?: 30,
    )
}

class ClientServices(
    val read: (String) -> String? = { null },
    val write: (String, String?) -> Unit = { _, _ -> },
    val notify: (title: String, body: String, sound: Boolean, requestPermission: Boolean) -> Boolean =
        { _, _, _, _ -> false },
    val exportSettings: ((String) -> Unit)? = null,
)
