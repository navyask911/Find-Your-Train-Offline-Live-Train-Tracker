package com.findyourtrain.app.core.util

import android.content.Context
import com.findyourtrain.app.ui.theme.ThemeMode

data class UserSettingsData(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val localeCode: String = "en-US",
    val defaultAlarmMode: String = "DISTANCE", // "DISTANCE" or "TIME"
    val defaultAlarmThreshold: Int = 10,
    val shareLiveStatusDefault: Boolean = false,
    val insideTrainEnabled: Boolean = false,
    val autoLearnTowers: Boolean = false,
    val pingSyncMode: String = "BALANCED"
)

/**
 * 100% local SharedPreferences store for user preferences (theme, language,
 * default destination alarm threshold, and opt-in live status sharing default).
 */
class UserSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): UserSettingsData {
        val insideTrainEnabled = prefs.getBoolean(KEY_INSIDE_TRAIN_ENABLED, false)
        return UserSettingsData(
            themeMode = ThemeMode.fromKey(prefs.getString(KEY_THEME, ThemeMode.SYSTEM.storageKey)),
            localeCode = prefs.getString(KEY_LOCALE, "en-US") ?: "en-US",
            defaultAlarmMode = prefs.getString(KEY_ALARM_MODE, "DISTANCE") ?: "DISTANCE",
            defaultAlarmThreshold = prefs.getInt(KEY_ALARM_THRESHOLD, 10),
            shareLiveStatusDefault = prefs.getBoolean(KEY_SHARE_DEFAULT, false),
            insideTrainEnabled = insideTrainEnabled,
            autoLearnTowers = prefs.getBoolean(KEY_AUTO_LEARN_TOWERS, insideTrainEnabled) && insideTrainEnabled,
            pingSyncMode = prefs.getString(KEY_PING_SYNC_MODE, "BALANCED") ?: "BALANCED"
        )
    }

    fun save(settings: UserSettingsData) {
        prefs.edit()
            .putString(KEY_THEME, settings.themeMode.storageKey)
            .putString(KEY_LOCALE, settings.localeCode)
            .putString(KEY_ALARM_MODE, settings.defaultAlarmMode)
            .putInt(KEY_ALARM_THRESHOLD, settings.defaultAlarmThreshold)
            .putBoolean(KEY_SHARE_DEFAULT, settings.shareLiveStatusDefault)
            .putBoolean(KEY_INSIDE_TRAIN_ENABLED, settings.insideTrainEnabled)
            .putBoolean(KEY_AUTO_LEARN_TOWERS, settings.autoLearnTowers && settings.insideTrainEnabled)
            .putString(KEY_PING_SYNC_MODE, settings.pingSyncMode)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "find_your_train_settings"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_LOCALE = "locale_code"
        private const val KEY_ALARM_MODE = "default_alarm_mode"
        private const val KEY_ALARM_THRESHOLD = "default_alarm_threshold"
        private const val KEY_SHARE_DEFAULT = "share_live_status_default"
        private const val KEY_INSIDE_TRAIN_ENABLED = "inside_train_enabled"
        private const val KEY_AUTO_LEARN_TOWERS = "auto_learn_towers"
        private const val KEY_PING_SYNC_MODE = "ping_sync_mode"
    }
}
