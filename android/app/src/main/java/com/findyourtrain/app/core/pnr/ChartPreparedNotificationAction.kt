package com.findyourtrain.app.core.pnr

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.findyourtrain.app.R
import com.findyourtrain.app.core.work.ChartPreparedSchedulePolicy

/**
 * Copies the PNR locally and opens only the fixed bare NTES page in an external browser.
 */
object ChartPreparedNotificationAction {
    const val ACTION_OPEN_CHART_PREPARED =
        "com.findyourtrain.app.ACTION_OPEN_CHART_PREPARED"
    const val EXTRA_PNR_NUMBER = "extra_chart_prepared_pnr"

    fun copyAndOpenOfficialEnquiry(context: Context, pnrNumber: String): Boolean {
        if (!ChartPreparedSchedulePolicy.isValidPnr(pnrNumber)) return false

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("PNR", pnrNumber))
        Toast.makeText(context, R.string.chart_prepared_pnr_copied, Toast.LENGTH_SHORT).show()

        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(ChartPreparedSchedulePolicy.OFFICIAL_NTES_URL)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.chart_prepared_browser_unavailable, Toast.LENGTH_LONG).show()
            false
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.chart_prepared_browser_unavailable, Toast.LENGTH_LONG).show()
            false
        }
    }
}
