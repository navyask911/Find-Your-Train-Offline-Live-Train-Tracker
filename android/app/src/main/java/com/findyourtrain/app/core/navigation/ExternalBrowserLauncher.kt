package com.findyourtrain.app.core.navigation

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent

/**
 * Opens official railway pages in the external browser's Custom Tab.
 * The page is never hosted in an app WebView, scraped, or modified.
 */
object ExternalBrowserLauncher {
    const val OFFICIAL_NTES_URL = "https://enquiry.indianrail.gov.in/mntes/"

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
