package com.findyourtrain.app.core.enrichment

import android.content.Context

class UnknownTrainEnrichmentPreferences(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREF_FILE, Context.MODE_PRIVATE
    )

    fun isOptedIn(): Boolean = preferences.getBoolean(KEY_OPTED_IN, false)

    fun setOptedIn(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_OPTED_IN, enabled).apply()
    }

    companion object {
        const val PREF_FILE = "unknown_train_enrichment_preferences"
        const val KEY_OPTED_IN = "enrichment_opted_in"
    }
}
