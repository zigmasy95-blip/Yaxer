package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.i18n.AppLanguage
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.yaksirDataStore: DataStore<Preferences> by preferencesDataStore(name = "yaksir_prefs")

data class SavedAccountInfo(
    val uid: String,
    val email: String,
    val displayName: String
)

data class LocalAppSettings(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val language: AppLanguage = AppLanguage.AR,
    val notificationsEnabled: Boolean = true,
    val chatPassphrases: Map<String, String> = emptyMap(),
    val keepSignedIn: Boolean = false,
    val savedAccount: SavedAccountInfo? = null
)

class YaksirPreferences(private val context: Context) {
    private object Keys {
        val THEME = stringPreferencesKey("theme_pref")
        val LANGUAGE = stringPreferencesKey("language_pref")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val PASSPHRASES = stringPreferencesKey("chat_passphrases_json")
        val KEEP_SIGNED_IN = booleanPreferencesKey("keep_signed_in")
        val SAVED_UID = stringPreferencesKey("saved_account_uid")
        val SAVED_EMAIL = stringPreferencesKey("saved_account_email")
        val SAVED_NAME = stringPreferencesKey("saved_account_name")
    }

    val settingsFlow: Flow<LocalAppSettings> = context.yaksirDataStore.data.map { prefs ->
        val theme = prefs[Keys.THEME]?.let { raw ->
            ThemePreference.entries.firstOrNull { it.name == raw }
        } ?: ThemePreference.SYSTEM

        val lang = prefs[Keys.LANGUAGE]?.let { raw ->
            AppLanguage.entries.firstOrNull { it.name == raw }
        } ?: AppLanguage.AR

        val notif = prefs[Keys.NOTIFICATIONS] ?: true

        val passphrases = parsePassphrases(prefs[Keys.PASSPHRASES])

        val keepSignedIn = prefs[Keys.KEEP_SIGNED_IN] ?: false
        val savedUid = prefs[Keys.SAVED_UID].orEmpty()
        val savedAccount = if (keepSignedIn && savedUid.isNotBlank()) {
            SavedAccountInfo(
                uid = savedUid,
                email = prefs[Keys.SAVED_EMAIL].orEmpty(),
                displayName = prefs[Keys.SAVED_NAME].orEmpty()
            )
        } else {
            null
        }

        LocalAppSettings(
            themePreference = theme,
            language = lang,
            notificationsEnabled = notif,
            chatPassphrases = passphrases,
            keepSignedIn = keepSignedIn,
            savedAccount = savedAccount
        )
    }

    suspend fun saveSignedInAccount(uid: String, email: String, displayName: String) {
        context.yaksirDataStore.edit { prefs ->
            prefs[Keys.KEEP_SIGNED_IN] = true
            prefs[Keys.SAVED_UID] = uid
            prefs[Keys.SAVED_EMAIL] = email
            prefs[Keys.SAVED_NAME] = displayName
        }
    }

    suspend fun clearSavedAccount() {
        context.yaksirDataStore.edit { prefs ->
            prefs[Keys.KEEP_SIGNED_IN] = false
            prefs.remove(Keys.SAVED_UID)
            prefs.remove(Keys.SAVED_EMAIL)
            prefs.remove(Keys.SAVED_NAME)
        }
    }

    suspend fun setThemePreference(theme: ThemePreference) {
        context.yaksirDataStore.edit { it[Keys.THEME] = theme.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.yaksirDataStore.edit { it[Keys.LANGUAGE] = language.name }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.yaksirDataStore.edit { it[Keys.NOTIFICATIONS] = enabled }
    }

    suspend fun setChatPassphrase(chatId: String, passphrase: String?) {
        context.yaksirDataStore.edit { prefs ->
            val current = parsePassphrases(prefs[Keys.PASSPHRASES]).toMutableMap()
            if (passphrase.isNullOrBlank()) {
                current.remove(chatId)
            } else {
                current[chatId] = passphrase.trim()
            }
            val json = JSONObject()
            current.forEach { (k, v) -> json.put(k, v) }
            prefs[Keys.PASSPHRASES] = json.toString()
        }
    }

    private fun parsePassphrases(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { key ->
                    val valStr = obj.optString(key, "")
                    if (valStr.isNotBlank()) put(key, valStr)
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }
}
