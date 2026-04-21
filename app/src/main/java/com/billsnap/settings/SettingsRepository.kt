package com.billsnap.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class AppSettings(
    val reminderHour: Int = 9,
    val reminderMinute: Int = 0,
    val biometricLock: Boolean = false
)

private val Context.dataStore by preferencesDataStore("billsnap_settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val HOUR = intPreferencesKey("reminder_hour")
        val MINUTE = intPreferencesKey("reminder_minute")
        val BIOMETRIC = booleanPreferencesKey("biometric_lock")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            reminderHour = prefs[Keys.HOUR] ?: 9,
            reminderMinute = prefs[Keys.MINUTE] ?: 0,
            biometricLock = prefs[Keys.BIOMETRIC] ?: false
        )
    }

    suspend fun setReminderTime(hour: Int, minute: Int) {
        context.dataStore.edit {
            it[Keys.HOUR] = hour
            it[Keys.MINUTE] = minute
        }
    }

    suspend fun setBiometricLock(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BIOMETRIC] = enabled }
    }
}
