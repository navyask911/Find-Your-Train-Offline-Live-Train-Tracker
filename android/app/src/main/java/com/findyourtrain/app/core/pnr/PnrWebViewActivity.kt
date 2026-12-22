package com.findyourtrain.app.core.pnr

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity

/**
 * Opens the official PNR enquiry in the user's external browser.
 *
 * Indian Railways content is never embedded, scraped, or loaded inside the app.
 * The 10-digit PNR is copied locally as a convenience; it is not appended to
 * the URL and is never sent to Supabase.
 */
object OfficialPnrEnquiry {
    const val OFFICIAL_PNR_URL =
        "https://www.indianrail.gov.in/enquiry/PNR/PnrEnquiry.html?locale=en"

    fun open(context: Context, pnrNumber: String): Boolean {
        val digits = pnrNumber.filter(Char::isDigit).take(10)
        if (digits.length != 10) {
            Toast.makeText(context, "PNR must be exactly 10 digits.", Toast.LENGTH_SHORT).show()
            return false
        }

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("PNR", digits))
        Toast.makeText(
            context,
            "PNR copied — paste it on the official Indian Railways page",
            Toast.LENGTH_SHORT
        ).show()

        return try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(OFFICIAL_PNR_URL))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(context, "No browser is available to open the official page.", Toast.LENGTH_LONG).show()
            false
        }
    }
}

/**
 * Backward-compatible redirect target for older app intents. This activity
 * contains no WebView, JavaScript bridge, DOM inspection, or HTML scraping.
 */
class PnrWebViewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        intent.getStringExtra(EXTRA_INITIAL_PNR)?.let { pnr ->
            OfficialPnrEnquiry.open(this, pnr)
        }
        finish()
    }

    companion object {
        const val EXTRA_INITIAL_PNR = "extra_initial_pnr"
    }
}
