package com.findyourtrain.app.core.navigation

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficialNtesFallbackContractTest {

    @Test
    fun officialNtesFallbackUrlIsTheBareLandingPage() {
        assertEquals(
            "https://enquiry.indianrail.gov.in/ntes/",
            ExternalBrowserLauncher.OFFICIAL_NTES_URL
        )
    }

    @Test
    fun searchFallbackSourcesDoNotIntroduceWebView() {
        val searchSource = readProjectFile(
            "android/app/src/main/java/com/findyourtrain/app/ui/screens/SearchScreen.kt"
        )
        val browserSource = readProjectFile(
            "android/app/src/main/java/com/findyourtrain/app/core/navigation/ExternalBrowserLauncher.kt"
        )

        listOf(searchSource, browserSource).forEach { source ->
            assertFalse(
                "Search and fallback sources must not import Android WebView.",
                source.contains("android.webkit.WebView")
            )
            assertFalse(
                "Search and fallback sources must not instantiate WebView.",
                Regex("""\\bWebView\\s*\\(""").containsMatchIn(source)
            )
            assertFalse(
                "Search and fallback sources must not introduce iframe markup.",
                source.contains("<iframe", ignoreCase = true)
            )
        }
        assertTrue(
            "The external fallback must use Intent.ACTION_VIEW.",
            browserSource.contains("Intent.ACTION_VIEW")
        )
    }

    private fun readProjectFile(relativePath: String): String {
        var directory: File? = File(System.getProperty("user.dir")).canonicalFile
        repeat(10) {
            val current = directory ?: return@repeat
            val candidates = listOf(
                File(current, relativePath),
                File(current, relativePath.removePrefix("android/app/")),
                File(current, "android/app/$relativePath")
            )
            candidates.firstOrNull { it.isFile }?.let { return it.readText() }
            directory = current.parentFile
        }
        throw AssertionError("Could not locate project source file: $relativePath")
    }
}
