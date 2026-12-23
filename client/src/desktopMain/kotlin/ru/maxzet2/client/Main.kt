package ru.maxzet2.client

import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Color
import java.awt.Font
import java.awt.FileDialog
import java.awt.Frame
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.image.BufferedImage
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import java.util.prefs.Preferences

fun main() = application {
    val scope = rememberCoroutineScope()
    val prefs = remember { Preferences.userRoot().node("ru/maxzet2/nexo") }
    val notices = remember { DesktopNotices() }
    val state = remember {
        val records = DesktopRecords()
        ChatState(scope, prefs.get("server", "http://localhost:8080")) { prefs.put("server", it) }.apply {
            configure(ClientServices(read = records::read, write = records::write, notify = notices::show,
                exportSettings = { json -> exportJson(json, english) }))
        }
    }
    DisposableEffect(state) { onDispose { state.close(); notices.close() } }
    var confirmExit by remember { mutableStateOf(false) }
    Window(
        onCloseRequest = { if (state.needsExitConfirmation()) confirmExit = true else exitApplication() },
        title = "Nexo",
        state = rememberWindowState(width = 1120.dp, height = 780.dp),
    ) {
        var foreground by remember(window) { mutableStateOf(window.isFocused) }
        DisposableEffect(window) {
            val listener = object : WindowAdapter() {
                override fun windowGainedFocus(e: WindowEvent) { foreground = true }
                override fun windowLostFocus(e: WindowEvent) { foreground = false }
            }
            window.addWindowFocusListener(listener)
            onDispose { window.removeWindowFocusListener(listener) }
        }
        App(state, foreground, if (confirmExit) ::exitApplication else null, { confirmExit = false })
    }
}

private fun exportJson(json: String, english: Boolean) {
    val dialog = FileDialog(null as Frame?, if (english) "Export Nexo settings" else "Экспорт настроек Nexo", FileDialog.SAVE)
    try {
        dialog.file = "nexo-settings.json"
        dialog.isVisible = true
        val file = dialog.file ?: return
        val directory = dialog.directory ?: return
        Files.writeString(Path.of(directory).resolve(file), json)
    } finally {
        dialog.dispose()
    }
}

private class DesktopRecords {
    private val os = System.getProperty("os.name").lowercase()
    private val home = Path.of(System.getProperty("user.home"))
    private val root = when {
        "mac" in os -> home.resolve("Library/Application Support/Nexo")
        "win" in os -> Path.of(System.getenv("APPDATA") ?: home.toString()).resolve("Nexo")
        else -> Path.of(System.getenv("XDG_CONFIG_HOME") ?: home.resolve(".config").toString()).resolve("nexo")
    }

    private fun path(key: String): Path {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return root.resolve(HexFormat.of().formatHex(digest) + ".json")
    }

    fun read(key: String): String? = runCatching { Files.readString(path(key)) }.getOrNull()

    fun write(key: String, data: String?) {
        val destination = path(key)
        if (data == null) {
            Files.deleteIfExists(destination)
            return
        }
        Files.createDirectories(root)
        val temp = Files.createTempFile(root, "nexo-", ".tmp")
        try {
            Files.writeString(temp, data)
            try {
                Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, destination, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temp)
        }
    }
}

private class DesktopNotices {
    private var trayIcon: TrayIcon? = null

    fun show(title: String, body: String, sound: Boolean, requestPermission: Boolean): Boolean {
        if (!SystemTray.isSupported()) return false
        return runCatching {
            val icon = trayIcon ?: createIcon().also { SystemTray.getSystemTray().add(it); trayIcon = it }
            icon.displayMessage(title, body, TrayIcon.MessageType.NONE)
            true
        }.getOrDefault(false)
    }

    fun close() {
        val icon = trayIcon ?: return
        SystemTray.getSystemTray().remove(icon)
        trayIcon = null
    }

    private fun createIcon(): TrayIcon {
        val image = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        try {
            g.color = Color(0xD4C5FF)
            g.fillRoundRect(0, 0, 32, 32, 9, 9)
            g.color = Color(0x23183D)
            g.font = Font(Font.SANS_SERIF, Font.BOLD, 21)
            g.drawString("N", 8, 24)
        } finally {
            g.dispose()
        }
        return TrayIcon(image, "Nexo").apply { isImageAutoSize = true }
    }
}
