package ru.maxzet2.client

import androidx.compose.runtime.*
import androidx.compose.ui.window.ComposeUIViewController
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIViewController
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter

fun MainViewController(): UIViewController = ComposeUIViewController {
    val scope = rememberCoroutineScope()
    var foreground by remember { mutableStateOf(UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive) }
    val state = remember {
        val prefs = NSUserDefaults.standardUserDefaults
        ChatState(scope, prefs.stringForKey("server") ?: "http://localhost:8080") {
            prefs.setObject(it, forKey = "server")
        }.apply {
            configure(ClientServices(
                read = { prefs.stringForKey(it) },
                write = { key, value ->
                    if (value == null) prefs.removeObjectForKey(key) else prefs.setObject(value, forKey = key)
                },
                notify = ::notifyIos,
            ))
        }
    }
    DisposableEffect(state) {
        val center = NSNotificationCenter.defaultCenter
        val active = center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) {
            foreground = true
        }
        val inactive = center.addObserverForName(UIApplicationWillResignActiveNotification, null, NSOperationQueue.mainQueue) {
            foreground = false
        }
        onDispose {
            center.removeObserver(active)
            center.removeObserver(inactive)
            state.close()
        }
    }
    App(state, foreground)
}

private fun notifyIos(title: String, body: String, sound: Boolean, requestPermission: Boolean): Boolean {
    val center = UNUserNotificationCenter.currentNotificationCenter()
    if (requestPermission) {
        center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { _, _ -> }
        // The app also shows the test in place while the system keeps it in the foreground.
        return false
    }
    val content = UNMutableNotificationContent().apply {
        setTitle(title)
        setBody(body)
        if (sound) setSound(UNNotificationSound.defaultSound)
    }
    val request = UNNotificationRequest.requestWithIdentifier("nexo-${platform.Foundation.NSUUID().UUIDString}", content, null)
    center.addNotificationRequest(request) { _ -> }
    return true
}
