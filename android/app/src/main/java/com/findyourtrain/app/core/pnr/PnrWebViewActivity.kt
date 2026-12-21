package com.findyourtrain.app.core.pnr

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.findyourtrain.app.data.user.UserDataDatabase
import com.findyourtrain.app.ui.theme.FindYourTrainTheme

/**
 * Sandboxed WebView activity for official Indian Railways PNR Enquiry.
 * - Displays saved PNRs strictly from local user_data.db as tappable chips.
 * - On tap, injects ONLY the 10-digit PNR number into the input field via evaluateJavascript().
 * - User solves the captcha and taps Submit manually (no scraping, no captcha bypass).
 * - Provides one-tap Copy PNR fallback.
 */
class PnrWebViewActivity : ComponentActivity() {

    companion object {
        const val EXTRA_INITIAL_PNR = "extra_initial_pnr"
        const val OFFICIAL_PNR_URL =
            "https://www.indianrail.gov.in/enquiry/PNR/PnrEnquiry.html?locale=en"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialPnr = intent.getStringExtra(EXTRA_INITIAL_PNR)
        val userDb = UserDataDatabase.getInstance(applicationContext)

        setContent {
            FindYourTrainTheme {
                PnrWebViewScreen(
                    userDb = userDb,
                    initialPnr = initialPnr,
                    onBack = { finish() }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PnrWebViewScreen(
    userDb: UserDataDatabase,
    initialPnr: String?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val cutoff = System.currentTimeMillis() - UserDataDatabase.ARCHIVE_THRESHOLD_MS
    val activePnrs by userDb.dao().observeActivePnrs(cutoff).collectAsState(initial = emptyList())
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun injectPnrOnly(pnr: String) {
        // Strictly sanitizes to 10 digits and fills ONLY the PNR input box (never touches captcha/submit)
        val digitsOnly = pnr.filter { it.isDigit() }.take(10)
        if (digitsOnly.length != 10) return
        val js = """
            (function() {
              var input = document.getElementById('inputPnrNo')
                || document.querySelector('input[name*="pnr" i], input[placeholder*="PNR" i]');
              if (input) {
                input.focus();
                input.value = '$digitsOnly';
                input.dispatchEvent(new Event('input', { bubbles: true }));
                input.dispatchEvent(new Event('change', { bubbles: true }));
                return 'FILLED';
              }
              return 'NOT_FOUND';
            })();
        """.trimIndent()
        webViewRef?.evaluateJavascript(js) { result ->
            val msg = if (result?.contains("FILLED") == true) {
                "Filled $digitsOnly. Please solve the captcha manually."
            } else {
                "Field not ready yet — tap the chip again or use Copy."
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    fun copyToClipboard(pnr: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("PNR", pnr))
        Toast.makeText(context, "Copied PNR $pnr", Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("PNR Enquiry Portal") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (activePnrs.isNotEmpty()) {
                Text(
                    text = "Tap a saved PNR to autofill (100% local · captcha manual):",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    activePnrs.forEach { saved ->
                        AssistChip(
                            onClick = { injectPnrOnly(saved.pnrNumber) },
                            label = { Text("${saved.pnrNumber}${saved.label?.let { " · $it" } ?: ""}") },
                            trailingIcon = {
                                IconButton(
                                    onClick = { copyToClipboard(saved.pnrNumber) }
                                ) {
                                    Icon(
                                        Icons.Default.ContentCopy,
                                        contentDescription = "Copy PNR ${saved.pnrNumber}"
                                    )
                                }
                            }
                        )
                    }
                }
            }

            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    createSandboxedWebView(ctx, initialPnr, ::injectPnrOnly).also {
                        webViewRef = it
                    }
                }
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createSandboxedWebView(
    context: Context,
    initialPnr: String?,
    onPageReadyAutofill: (String) -> Unit
): WebView = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = false
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            // Keep navigation strictly on official Indian Railways HTTPS domain
            val host = request?.url?.host.orEmpty()
            return !(host.endsWith("indianrail.gov.in") || host.endsWith("irctc.co.in"))
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (initialPnr != null) {
                onPageReadyAutofill(initialPnr)
            }
        }
    }
    loadUrl(PnrWebViewActivity.OFFICIAL_PNR_URL)
}
