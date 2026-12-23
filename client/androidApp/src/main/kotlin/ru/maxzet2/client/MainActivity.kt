package ru.maxzet2.client

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope

class ChatViewModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("nexo", 0)
    private var noticeId = 0
    var requestNotifications: (() -> Unit)? = null
    var pendingTest: (() -> Unit)? = null

    val state = ChatState(viewModelScope, prefs.getString("server", null) ?: "http://10.0.2.2:8080") {
        prefs.edit().putString("server", it).apply()
    }.apply {
        configure(ClientServices(
            read = { prefs.getString(it, null) },
            write = { key, value -> prefs.edit().putString(key, value).apply() },
            notify = ::postNotice,
        ))
    }

    private fun postNotice(title: String, body: String, sound: Boolean, requestPermission: Boolean): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            val request = requestNotifications
            if (requestPermission && request != null) {
                pendingTest = { postNotice(title, body, sound, false) }
                request()
                return true
            }
            return false
        }
        val manager = app.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        val channelId = if (sound) "nexo_sound" else "nexo_silent"
        val channel = NotificationChannel(channelId, if (sound) "Nexo" else "Nexo · Silent",
            if (sound) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_LOW)
        if (!sound) channel.setSound(null, null)
        manager.createNotificationChannel(channel)
        val intent = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(app, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = Notification.Builder(app, channelId).setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title).setContentIntent(open).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE)
        if (body.isNotBlank()) builder.setContentText(body)
        manager.notify(++noticeId, builder.build())
        return true
    }

    override fun onCleared() = state.close()
}

class MainActivity : ComponentActivity() {
    private val model by viewModels<ChatViewModel>()
    private var foreground by mutableStateOf(false)
    private var confirmExit by mutableStateOf(false)
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val test = model.pendingTest
        model.pendingTest = null
        if (allowed) test?.invoke()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        model.requestNotifications = { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        setContent {
            val state = model.state
            BackHandler(enabled = state.settingsOpen || state.menuOpen || state.editing != null || state.needsExitConfirmation()) {
                when {
                    state.settingsOpen -> state.settingsOpen = false
                    state.menuOpen -> state.menuOpen = false
                    state.needsExitConfirmation() -> confirmExit = true
                    else -> state.cancelEdit()
                }
            }
            App(state, foreground, if (confirmExit) ::finish else null, { confirmExit = false })
        }
    }

    override fun onResume() {
        super.onResume()
        foreground = true
    }

    override fun onPause() {
        foreground = false
        super.onPause()
    }

    override fun onDestroy() {
        model.requestNotifications = null
        super.onDestroy()
    }
}
