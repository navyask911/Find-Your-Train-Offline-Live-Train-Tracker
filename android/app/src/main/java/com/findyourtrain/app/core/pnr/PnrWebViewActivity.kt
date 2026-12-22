package com.findyourtrain.app.core.pnr

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.webkit.JavascriptInterface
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
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.findyourtrain.app.data.user.UserDataDatabase
import com.findyourtrain.app.ui.theme.FindYourTrainTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Official Indian Railways enquiry in a sandboxed WebView.
 * The local PNR is filled and copied for convenience; CAPTCHA and Submit
 * remain manual. Result parsing is performed only in this WebView on-device.
 */
class PnrWebViewActivity : ComponentActivity() {

    companion object {
        const val EXTRA_INITIAL_PNR = "extra_initial_pnr"
        const val OFFICIAL_PNR_URL =
            "https://www.indianrail.gov.in/enquiry/PNR/PnrEnquiry.html?locale=en"
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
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

private data class PnrResultSummary(
    val pnrNumber: String,
    val status: String,
    val details: String,
    val checkedAt: Long
)

private class PnrResultJavascriptBridge(
    private val onResult: (String) -> Unit
) {
    @JavascriptInterface
    fun onOfficialResult(payload: String) {
        onResult(payload)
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
    val scope = rememberCoroutineScope()
    val allSavedPnrs by userDb.dao().observeAllPnrs().collectAsState(initial = emptyList())
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var selectedPnr by remember {
        mutableStateOf(initialPnr?.filter(Char::isDigit)?.take(10)?.takeIf { it.length == 10 })
    }
    var resultSummary by remember { mutableStateOf<PnrResultSummary?>(null) }

    fun copyPnr(pnr: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("PNR", pnr))
    }

    fun selectPnr(pnr: String) {
        val digits = pnr.filter(Char::isDigit).take(10)
        if (digits.length != 10) return
        selectedPnr = digits
        resultSummary = null
        copyPnr(digits)
        webViewRef?.let { fillPnrField(it, digits) }
        Toast.makeText(context, "PNR copied and filled when the official form is ready. Solve CAPTCHA manually.", Toast.LENGTH_LONG).show()
    }

    val bridge = remember(userDb) {
        PnrResultJavascriptBridge { payload ->
            val parsed = runCatching {
                val json = JSONObject(payload)
                val status = json.optString("status").trim()
                val details = json.optString("details").trim()
                if (status.isBlank()) null else status to details
            }.getOrNull() ?: return@PnrResultJavascriptBridge

            val pnr = selectedPnr.orEmpty().filter(Char::isDigit).take(10)
            if (pnr.length != 10) return@PnrResultJavascriptBridge

            val checkedAt = System.currentTimeMillis()
            val statusForLocalRecord = buildString {
                append(parsed.first)
                if (parsed.second.isNotBlank()) append(" · ").append(parsed.second)
            }.take(500)

            scope.launch {
                withContext(Dispatchers.IO) {
                    // PNR and parsed status are persisted only in local user_data.db.
                    userDb.dao().updateStatus(pnr, statusForLocalRecord, checkedAt)
                }
                resultSummary = PnrResultSummary(
                    pnrNumber = pnr,
                    status = parsed.first,
                    details = parsed.second,
                    checkedAt = checkedAt
                )
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Official PNR Enquiry") },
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
            Text(
                text = "Saved PNRs stay in user_data.db on this device. The official CAPTCHA and Submit are always manual.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )

            if (allSavedPnrs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    allSavedPnrs.forEach { saved ->
                        AssistChip(
                            onClick = { selectPnr(saved.pnrNumber) },
                            label = { Text("${saved.pnrNumber} · ${saved.label ?: "Saved Trip"}") },
                            trailingIcon = {
                                IconButton(onClick = {
                                    copyPnr(saved.pnrNumber)
                                    Toast.makeText(context, "Copied saved PNR", Toast.LENGTH_SHORT).show()
                                }) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy PNR")
                                }
                            }
                        )
                    }
                }
            }

            resultSummary?.let { result ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("PNR ${result.pnrNumber}", style = MaterialTheme.typography.labelMedium)
                        Text(result.status, style = MaterialTheme.typography.titleMedium)
                        if (result.details.isNotBlank()) {
                            Text(result.details, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            "Checked ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(result.checkedAt))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Saved locally · not shared",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { ctx ->
                    createOfficialWebView(
                        context = ctx,
                        bridge = bridge,
                        onPageFinished = { view ->
                            selectedPnr?.let { pnr ->
                                copyPnr(pnr)
                                fillPnrField(view, pnr)
                            }
                            installResultObserver(view)
                        }
                    ).also { webViewRef = it }
                },
                update = { view ->
                    webViewRef = view
                }
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createOfficialWebView(
    context: Context,
    bridge: PnrResultJavascriptBridge,
    onPageFinished: (WebView) -> Unit
): WebView = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = false
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    addJavascriptInterface(bridge, "NativePnrResult")
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            val uri = request?.url ?: return true
            val host = uri.host.orEmpty().lowercase()
            val officialHost = host == "indianrail.gov.in" || host.endsWith(".indianrail.gov.in")
            return uri.scheme != "https" || !officialHost
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (view != null && url?.startsWith("https://www.indianrail.gov.in/") == true) {
                onPageFinished(view)
            }
        }
    }
    loadUrl(PnrWebViewActivity.OFFICIAL_PNR_URL)
}

private fun fillPnrField(webView: WebView, pnr: String) {
    val digits = pnr.filter(Char::isDigit).take(10)
    if (digits.length != 10) return
    val quoted = JSONObject.quote(digits)
    val javascript = """
        (function() {
          var value = $quoted;
          var input = document.getElementById('inputPnrNo') ||
            document.querySelector('input[name*="pnr" i], input[id*="pnr" i], input[placeholder*="PNR" i]');
          if (!input) return 'NOT_FOUND';
          input.focus();
          input.value = value;
          input.dispatchEvent(new Event('input', { bubbles: true }));
          input.dispatchEvent(new Event('change', { bubbles: true }));
          return 'FILLED';
        })();
    """.trimIndent()
    webView.evaluateJavascript(javascript) { result ->
        if (result?.contains("FILLED") != true) {
            Toast.makeText(webView.context, "PNR field not ready. Use the copied number if needed.", Toast.LENGTH_SHORT).show()
        }
    }
}

private fun installResultObserver(webView: WebView) {
    val javascript = """
        (function() {
          if (window.__nativePnrObserverInstalled) return;
          window.__nativePnrObserverInstalled = true;
          var lastSent = '';
          var statusToken = /\b(CNF|CONFIRMED|RAC|WL|GNWL|RLWL|PQWL|TQWL|CAN|CANCELLED|WAIT.?LIST|REGRET|NOT AVAILABLE)\b/i;
          function visible(element) {
            var style = window.getComputedStyle(element);
            return style && style.display !== 'none' && style.visibility !== 'hidden' &&
              (element.offsetWidth || element.offsetHeight || element.getClientRects().length);
          }
          function scan() {
            try {
              var tables = Array.from(document.querySelectorAll('table')).filter(visible);
              var best = null;
              tables.forEach(function(table) {
                var lines = Array.from(table.querySelectorAll('tr')).map(function(row) {
                  var cells = Array.from(row.querySelectorAll('th,td'))
                    .map(function(cell) { return (cell.innerText || cell.textContent || '').trim().replace(/\s+/g, ' '); })
                    .filter(Boolean);
                  return cells.length >= 2 ? cells[0] + ': ' + cells.slice(1).join(' ') : '';
                }).filter(Boolean);
                var labelled = lines.filter(function(line) {
                  return /current status|booking status|pnr status|reservation status/i.test(line);
                });
                var matching = labelled.filter(function(line) { return statusToken.test(line); });
                if (matching.length && (!best || lines.join(' ').length < best.details.length)) {
                  best = { status: matching.join(' · '), details: lines.slice(0, 18).join(' | ') };
                }
              });
              if (!best) {
                var text = (document.body && document.body.innerText || '').replace(/\r/g, '');
                var lines = text.split('\n').map(function(line) { return line.trim(); }).filter(Boolean);
                var statusLines = lines.filter(function(line) {
                  return /current status|booking status|pnr status/i.test(line) && statusToken.test(line);
                });
                if (statusLines.length) best = { status: statusLines.join(' · '), details: statusLines.join(' | ') };
              }
              if (best) {
                var signature = best.status + '|' + best.details;
                if (signature !== lastSent && window.NativePnrResult) {
                  lastSent = signature;
                  window.NativePnrResult.onOfficialResult(JSON.stringify(best));
                }
              }
            } catch (ignored) {
              // Keep the official page usable even if its DOM changes.
            }
          }
          scan();
          if (window.__nativePnrObserver) window.__nativePnrObserver.disconnect();
          window.__nativePnrObserver = new MutationObserver(scan);
          window.__nativePnrObserver.observe(document.documentElement, {
            childList: true, subtree: true, characterData: true, attributes: true
          });
        })();
    """.trimIndent()
    webView.evaluateJavascript(javascript, null)
}
