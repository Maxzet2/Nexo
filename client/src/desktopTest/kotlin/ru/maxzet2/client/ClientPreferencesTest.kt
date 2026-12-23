package ru.maxzet2.client

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ClientPreferencesTest {
    @Test
    fun savesBothThemesAndBehaviorWithoutSavingAccountCredentials() {
        val records = mutableMapOf<String, String>()
        val storage = ClientServices(
            read = records::get,
            write = { key, value -> if (value == null) records.remove(key) else records[key] = value },
        )
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val state = ChatState(scope, "http://localhost:8080") {}
        try {
            state.configure(storage)
            state.updatePreferences(state.preferences.selectKit(ThemeKit.Ocean).selectKit(ThemeKit.Sage).copy(
                themeMode = ThemeMode.System, readingSize = 21, readingFont = ReadingFont.Serif,
                autoRefresh = false, refreshSeconds = 120, sendKey = SendKey.ModifiedEnter,
            ))

            val restarted = ChatState(scope, "http://localhost:8080") {}
            try {
                restarted.configure(storage)
                assertEquals(state.preferences, restarted.preferences)
                assertEquals(ThemeKit.Ocean, restarted.preferences.kit(systemDark = true))
                assertEquals(ThemeKit.Sage, restarted.preferences.kit(systemDark = false))
                assertEquals(21, restarted.preferences.readingSize)
                assertFalse(restarted.preferences.autoRefresh)
                val exported = assertNotNull(restarted.exportPreferences())
                assertEquals(setOf("preferences"), records.keys)
                assertFalse(exported.contains("token", ignoreCase = true))
                assertFalse(exported.contains("localhost"))
            } finally {
                restarted.close()
            }
        } finally {
            state.close()
        }
    }

    @Test
    fun invalidSavedValuesFallBackToSupportedOptions() {
        val loaded = readPreferences("""{"darkKit":"Peach","readingSize":99,"themeMode":"unknown","refreshSeconds":0}""")
        assertEquals(ThemeKit.Lavender, loaded.darkKit)
        assertEquals(24, loaded.readingSize)
        assertEquals(30, loaded.refreshSeconds)
        assertTrue(loaded.autoRefresh)
    }
}
