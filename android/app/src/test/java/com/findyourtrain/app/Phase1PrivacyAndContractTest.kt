package com.findyourtrain.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Repository-level privacy and integration contracts for Phase 1.
 *
 * These tests inspect checked-in Android sources and resources. They do not
 * instantiate the database, access user data, or perform network operations.
 */
class Phase1PrivacyAndContractTest {

    @Test
    fun manifestDoesNotDeclareSmsPermissions() {
        val manifestFile = locateProjectFile("android/app/src/main/AndroidManifest.xml")
        val document = secureDocumentBuilderFactory().newDocumentBuilder().parse(manifestFile)
        val forbiddenPermissions = setOf(
            "android.permission.READ_SMS",
            "android.permission.RECEIVE_SMS",
            "android.permission.SEND_SMS"
        )
        val elements = document.getElementsByTagName("*")
        val declaredPermissions = (0 until elements.length).mapNotNull { index ->
            elements.item(index).attributes
                ?.getNamedItem("android:name")
                ?.nodeValue
        }

        forbiddenPermissions.forEach { permission ->
            assertFalse(
                "AndroidManifest.xml must not declare " + permission + ".",
                declaredPermissions.contains(permission)
            )
        }
    }

    @Test
    fun appMainSourcesDoNotImportOrUseAndroidWebView() {
        val manifestFile = locateProjectFile("android/app/src/main/AndroidManifest.xml")
        val sourceRoot = File(manifestFile.parentFile, "java")
        assertTrue("Android main source directory must exist.", sourceRoot.isDirectory)

        val sourceFiles = sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") }
            .toList()
        assertTrue("Android main source files must be available for inspection.", sourceFiles.isNotEmpty())

        val webViewToken = Regex("""\bWebView\b""")
        sourceFiles.forEach { sourceFile ->
            val sourceWithoutComments = stripComments(sourceFile.readText(Charsets.UTF_8))
            assertFalse(
                sourceFile.relativeTo(sourceRoot).path + " must not import or use android.webkit.WebView.",
                sourceWithoutComments.contains("android.webkit.WebView") ||
                    Regex("""(?m)^\s*import\s+android\.webkit\.\*\s*;?\s*$""")
                        .containsMatchIn(sourceWithoutComments) ||
                    webViewToken.containsMatchIn(sourceWithoutComments)
            )
        }
    }

    @Test
    fun ntesReferencesStayOnTheBareLandingPageWithoutAppendedIdentifiers() {
        val manifestFile = locateProjectFile("android/app/src/main/AndroidManifest.xml")
        val sourceRoot = File(manifestFile.parentFile, "java")
        val sourceFiles = sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java") }
            .toList()
        val bareUrl = "https://enquiry.indianrail.gov.in/ntes/"
        val literalUrlPattern = Regex(
            """https://enquiry\.indianrail\.gov\.in/ntes/[^\s"'<>)]*"""
        )
        val urlReference = Regex("""OFFICIAL_NTES_URL""")
        val appendedReferencePattern = Regex(
            """(?:OFFICIAL_NTES_URL|"https://enquiry\.indianrail\.gov\.in/ntes/")\s*(?:\+|\.plus\s*\(|\.buildUpon\s*\()"""
        )
        val interpolatedReferencePattern = Regex(
            """"(?:\$\{OFFICIAL_NTES_URL\}|${')([^"']*)"""
        )

        val urlOccurrences = mutableListOf<String>()
        sourceFiles.forEach { sourceFile ->
            val source = sourceFile.readText(Charsets.UTF_8)
            literalUrlPattern.findAll(source).forEach { match ->
                urlOccurrences += match.value
                assertEquals(
                    sourceFile.relativeTo(sourceRoot).path + " must use only the bare NTES landing URL.",
                    bareUrl,
                    match.value
                )
            }
            assertFalse(
                sourceFile.relativeTo(sourceRoot).path + " must not concatenate data onto the NTES URL.",
                appendedReferencePattern.containsMatchIn(source)
            )
            interpolatedReferencePattern.findAll(source).forEach { match ->
                assertEquals(
                    sourceFile.relativeTo(sourceRoot).path + " must not append query parameters or identifiers to NTES.",
                    "",
                    match.groupValues[1]
                )
            }

            // A query builder attached to the fixed URL would violate the same contract,
            // even if the parameter is supplied on a later line.
            if (urlReference.containsMatchIn(source)) {
                assertFalse(
                    sourceFile.relativeTo(sourceRoot).path + " must not add NTES query parameters.",
                    Regex("""(?s)OFFICIAL_NTES_URL.{0,240}(?:appendQueryParameter|queryParameter)\s*\(""")
                        .containsMatchIn(source)
                )
            }
        }

        assertTrue("The fixed NTES landing URL must remain referenced in app main sources.", urlOccurrences.isNotEmpty())
    }

    @Test
    fun allLocaleResourceXmlFilesAreWellFormedAndUseNativeUtf8Text() {
        val manifestFile = locateProjectFile("android/app/src/main/AndroidManifest.xml")
        val resourceRoot = File(manifestFile.parentFile, "res")
        val expectedDirectories = setOf(
            "values",
            "values-ar",
            "values-bn-rBD",
            "values-de-rDE",
            "values-en-rUS",
            "values-es-rES",
            "values-fr-rFR",
            "values-hi-rIN",
            "values-id",
            "values-in",
            "values-it-rIT",
            "values-ja-rJP",
            "values-kn-rIN",
            "values-ko-rKR",
            "values-ml-rIN",
            "values-nl-rNL",
            "values-pt-rBR",
            "values-ru-rRU",
            "values-ta-rIN",
            "values-te-rIN",
            "values-th",
            "values-tr-rTR",
            "values-vi",
            "values-zh-rCN"
        )
        val actualDirectories = resourceRoot.listFiles()
            .orEmpty()
            .filter { it.isDirectory && (it.name == "values" || it.name.startsWith("values-")) }
            .map { it.name }
            .toSet()

        assertEquals("The app must retain the complete set of 24 locale resource directories.", expectedDirectories, actualDirectories)

        var stringsFileCount = 0
        expectedDirectories.forEach { directoryName ->
            val directory = File(resourceRoot, directoryName)
            val xmlFiles = directory.listFiles()
                .orEmpty()
                .filter { it.isFile && it.extension.equals("xml", ignoreCase = true) }

            assertTrue(directoryName + " must contain locale XML resources.", xmlFiles.isNotEmpty())
            assertTrue(directoryName + " must contain strings.xml.", File(directory, "strings.xml").isFile)

            xmlFiles.forEach { xmlFile ->
                val source = xmlFile.readText(Charsets.UTF_8)
                assertFalse(
                    xmlFile.relativeTo(resourceRoot).path + " must use native UTF-8 characters, not literal Unicode escapes.",
                    source.contains("\\" + "u")
                )

                try {
                    val document = secureDocumentBuilderFactory().newDocumentBuilder().parse(xmlFile)
                    assertEquals(
                        xmlFile.relativeTo(resourceRoot).path + " must have a resources root element.",
                        "resources",
                        document.documentElement.tagName
                    )
                } catch (exception: Exception) {
                    throw AssertionError(
                        xmlFile.relativeTo(resourceRoot).path + " must be well-formed XML.",
                        exception
                    )
                }
            }

            stringsFileCount += 1
        }

        assertEquals("All 24 resource directories must have a strings.xml file.", 24, stringsFileCount)
    }

    @Test
    fun userDataDatabaseDoesNotUseDestructiveMigrationFallback() {
        val databaseFile = locateProjectFile(
            "android/app/src/main/java/com/findyourtrain/app/data/user/UserDataDatabase.kt"
        )
        val source = databaseFile.readText(Charsets.UTF_8)

        assertFalse(
            "UserDataDatabase must preserve user-owned data and never use destructive migration fallback.",
            source.contains("fallbackToDestructiveMigration")
        )
    }

    private fun secureDocumentBuilderFactory(): DocumentBuilderFactory =
        DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isXIncludeAware = false
            isExpandEntityReferences = false
        }

    private fun stripComments(source: String): String =
        source.replace(Regex("""(?s)/\*.*?\*/"""), " ")
            .replace(Regex("""(?m)^\s*//.*$"""), " ")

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
        throw AssertionError("Could not locate project file: " + relativePath)
    }
}
}OFFICIAL_NTES_URL)([^"']*)"""
        )

        val urlOccurrences = mutableListOf<String>()
        sourceFiles.forEach { sourceFile ->
            val source = sourceFile.readText(Charsets.UTF_8)
            literalUrlPattern.findAll(source).forEach { match ->
                urlOccurrences += match.value
                assertEquals(
                    sourceFile.relativeTo(sourceRoot).path + " must use only the bare NTES landing URL.",
                    bareUrl,
                    match.value
                )
            }
            assertFalse(
                sourceFile.relativeTo(sourceRoot).path + " must not concatenate data onto the NTES URL.",
                appendedReferencePattern.containsMatchIn(source)
            )
            interpolatedReferencePattern.findAll(source).forEach { match ->
                assertEquals(
                    sourceFile.relativeTo(sourceRoot).path + " must not append query parameters or identifiers to NTES.",
                    "",
                    match.groupValues[1]
                )
            }

            // A query builder attached to the fixed URL would violate the same contract,
            // even if the parameter is supplied on a later line.
            if (urlReference.containsMatchIn(source)) {
                assertFalse(
                    sourceFile.relativeTo(sourceRoot).path + " must not add NTES query parameters.",
                    Regex("""(?s)OFFICIAL_NTES_URL.{0,240}(?:appendQueryParameter|queryParameter)\s*\(""")
                        .containsMatchIn(source)
                )
            }
        }

        assertTrue("The fixed NTES landing URL must remain referenced in app main sources.", urlOccurrences.isNotEmpty())
    }

    @Test
    fun allLocaleResourceXmlFilesAreWellFormedAndUseNativeUtf8Text() {
        val manifestFile = locateProjectFile("android/app/src/main/AndroidManifest.xml")
        val resourceRoot = File(manifestFile.parentFile, "res")
        val expectedDirectories = setOf(
            "values",
            "values-ar",
            "values-bn-rBD",
            "values-de-rDE",
            "values-en-rUS",
            "values-es-rES",
            "values-fr-rFR",
            "values-hi-rIN",
            "values-id",
            "values-in",
            "values-it-rIT",
            "values-ja-rJP",
            "values-kn-rIN",
            "values-ko-rKR",
            "values-ml-rIN",
            "values-nl-rNL",
            "values-pt-rBR",
            "values-ru-rRU",
            "values-ta-rIN",
            "values-te-rIN",
            "values-th",
            "values-tr-rTR",
            "values-vi",
            "values-zh-rCN"
        )
        val actualDirectories = resourceRoot.listFiles()
            .orEmpty()
            .filter { it.isDirectory && (it.name == "values" || it.name.startsWith("values-")) }
            .map { it.name }
            .toSet()

        assertEquals("The app must retain the complete set of 24 locale resource directories.", expectedDirectories, actualDirectories)

        var stringsFileCount = 0
        expectedDirectories.forEach { directoryName ->
            val directory = File(resourceRoot, directoryName)
            val xmlFiles = directory.listFiles()
                .orEmpty()
                .filter { it.isFile && it.extension.equals("xml", ignoreCase = true) }

            assertTrue(directoryName + " must contain locale XML resources.", xmlFiles.isNotEmpty())
            assertTrue(directoryName + " must contain strings.xml.", File(directory, "strings.xml").isFile)

            xmlFiles.forEach { xmlFile ->
                val source = xmlFile.readText(Charsets.UTF_8)
                assertFalse(
                    xmlFile.relativeTo(resourceRoot).path + " must use native UTF-8 characters, not literal Unicode escapes.",
                    source.contains("\\" + "u")
                )

                try {
                    val document = secureDocumentBuilderFactory().newDocumentBuilder().parse(xmlFile)
                    assertEquals(
                        xmlFile.relativeTo(resourceRoot).path + " must have a resources root element.",
                        "resources",
                        document.documentElement.tagName
                    )
                } catch (exception: Exception) {
                    throw AssertionError(
                        xmlFile.relativeTo(resourceRoot).path + " must be well-formed XML.",
                        exception
                    )
                }
            }

            stringsFileCount += 1
        }

        assertEquals("All 24 resource directories must have a strings.xml file.", 24, stringsFileCount)
    }

    @Test
    fun userDataDatabaseDoesNotUseDestructiveMigrationFallback() {
        val databaseFile = locateProjectFile(
            "android/app/src/main/java/com/findyourtrain/app/data/user/UserDataDatabase.kt"
        )
        val source = databaseFile.readText(Charsets.UTF_8)

        assertFalse(
            "UserDataDatabase must preserve user-owned data and never use destructive migration fallback.",
            source.contains("fallbackToDestructiveMigration")
        )
    }

    private fun secureDocumentBuilderFactory(): DocumentBuilderFactory =
        DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isXIncludeAware = false
            isExpandEntityReferences = false
        }

    private fun stripComments(source: String): String =
        source.replace(Regex("""(?s)/\*.*?\*/"""), " ")
            .replace(Regex("""(?m)^\s*//.*$"""), " ")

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
        throw AssertionError("Could not locate project file: " + relativePath)
    }
}
