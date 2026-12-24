package com.findyourtrain.app.core.navigation

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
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
    fun localizedFallbackStringsAreValidXmlInEveryResourceFolder() {
        val folders = listOf(
            "values-ar", "values-bn-rBD", "values-de-rDE", "values-en-rUS",
            "values-es-rES", "values-fr-rFR", "values-hi-rIN", "values-id",
            "values-it-rIT", "values-ja-rJP", "values-kn-rIN", "values-ko-rKR",
            "values-ml-rIN", "values-nl-rNL", "values-pt-rBR", "values-ru-rRU",
            "values-ta-rIN", "values-te-rIN", "values-th", "values-tr-rTR",
            "values-vi", "values-zh-rCN", "values-in", "values"
        )
        val requiredNames = listOf(
            "search_ntes_not_found_title",
            "search_ntes_not_found_message",
            "search_ntes_button",
            "search_ntes_query_copied",
            "search_ntes_clip_label",
            "search_ntes_browser_unavailable"
        )

        folders.forEach { folder ->
            val resourceFile = locateProjectFile(
                "android/app/src/main/res/$folder/strings.xml"
            )
            val source = resourceFile.readText()
            assertFalse("$"+"{folder} must use native UTF-8 text, not literal Unicode escapes.", source.contains(92.toChar().toString() + "u"))

            val document = DocumentBuilderFactory.newInstance()
                .newDocumentBuilder()
                .parse(resourceFile)
            assertEquals("$folder must have a resources root.", "resources", document.documentElement.tagName)

            val stringNodes = document.getElementsByTagName("string")
            val names = (0 until stringNodes.length).mapNotNull { index ->
                stringNodes.item(index).attributes?.getNamedItem("name")?.nodeValue
            }.toSet()
            requiredNames.forEach { name ->
                assertTrue("$folder is missing $name.", names.contains(name))
            }
        }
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
                "Search and fallback sources must not introduce WebView.",
                source.contains("WebView")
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

    private fun readProjectFile(relativePath: String): String =
        locateProjectFile(relativePath).readText()

    private fun locateProjectFile(relativePath: String): File {
        var directory: File? = File(System.getProperty("user.dir")).canonicalFile
        repeat(10) {
            val current = directory ?: return@repeat
            val candidates = listOf(
                File(current, relativePath),
                File(current, relativePath.removePrefix("android/app/")),
                File(current, "android/app/$relativePath")
            )
            candidates.firstOrNull { it.isFile }?.let { return it }
            directory = current.parentFile
        }
        throw AssertionError("Could not locate project file: $relativePath")
    }
}
