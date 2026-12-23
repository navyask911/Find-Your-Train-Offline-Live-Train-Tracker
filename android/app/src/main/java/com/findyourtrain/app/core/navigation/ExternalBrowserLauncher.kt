package com.findyourtrain.app.core.navigation

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent

/**
 * Launches official railway pages outside the app.
 */
object ExternalBrowserLauncher {
    const val OFFICIAL_NTES_URL = "https://enquiry.indianrail.gov.in/ntes/"

    /**
     * Opens the fixed NTES landing page in an external browser with ACTION_VIEW.
     * Search text and personal identifiers are never appended to this URL.
     */
    fun openOfficialNtes(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(OFFICIAL_NTES_URL)).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    fun open(context: Context, url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        return try {
            val customTab = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            if (context !is Activity) {
                customTab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            customTab.launchUrl(context, uri)
            true
        } catch (_: ActivityNotFoundException) {
            openWithTaskSeparation(context, uri)
        } catch (_: SecurityException) {
            openWithTaskSeparation(context, uri)
        } catch (_: IllegalStateException) {
            openWithTaskSeparation(context, uri)
        }
    }

    private fun openWithTaskSeparation(context: Context, uri: Uri): Boolean = try {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalStateException) {
        false
    }
}
