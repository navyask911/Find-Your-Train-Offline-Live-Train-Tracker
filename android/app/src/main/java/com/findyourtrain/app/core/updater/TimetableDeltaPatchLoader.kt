package com.findyourtrain.app.core.updater

import com.findyourtrain.app.BuildConfig
import com.findyourtrain.app.data.timetable.TimetablePatchOverlay
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import org.json.JSONObject
import javax.net.ssl.HttpsURLConnection

/**
 * Optional HTTPS delivery for a signed timetable_patches.json delta.
 *
 * No endpoint or key is configured here and this class is never invoked automatically.
 * The caller must explicitly supply HTTPS URLs and a pinned, trusted RSA public key.
 * The patch is authenticated before it is atomically installed in app-private storage.
 */
class TimetableDeltaPatchLoader(
    private val pinnedPublicKey: PublicKey?,
    private val configuredManifestUrl: URL? = null,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 30_000
) {
    fun downloadAndInstallConfigured(destination: File): InstallResult {
        val key = pinnedPublicKey
            ?: return InstallResult(false, "Signed timetable patching is disabled: RSA public key is blank or invalid.")
        val manifestUrl = configuredManifestUrl
            ?: return InstallResult(false, "Signed timetable patching is disabled: manifest URL is blank or invalid.")
        if (!isSecureHttps(manifestUrl)) {
            return InstallResult(false, "Only an HTTPS timetable patch manifest is accepted.")
        }
        return try {
            val manifest = JSONObject(String(download(manifestUrl, MAX_MANIFEST_BYTES), Charsets.UTF_8))
            if (manifest.optInt("schema_version", 0) != MANIFEST_SCHEMA_VERSION) {
                return InstallResult(false, "Unsupported timetable patch manifest schema.")
            }
            val patchUrl = URL(manifest.getString("patch_url"))
            val signatureUrl = URL(manifest.getString("signature_url"))
            val expectedSha256 = manifest.getString("sha256").lowercase()
            if (!expectedSha256.matches(Regex("[0-9a-f]{64}"))) {
                return InstallResult(false, "Manifest SHA-256 value is invalid.")
            }
            if (!isSecureHttps(patchUrl) || !isSecureHttps(signatureUrl)) {
                return InstallResult(false, "Manifest patch and signature URLs must use HTTPS.")
            }
            val payload = download(patchUrl, MAX_PATCH_BYTES)
            val actualSha256 = MessageDigest.getInstance("SHA-256")
                .digest(payload).joinToString("") { "%02x".format(it) }
            if (actualSha256 != expectedSha256) {
                return InstallResult(false, "Patch SHA-256 does not match the manifest.")
            }
            val signature = download(signatureUrl, MAX_SIGNATURE_BYTES)
            verifyAndInstall(payload, signature, destination)
        } catch (error: Exception) {
            InstallResult(false, error.message ?: "Configured patch download failed.")
        }
    }
    data class InstallResult(
        val installed: Boolean,
        val reason: String? = null
    )

    fun downloadAndInstall(
        patchUrl: URL,
        signatureUrl: URL,
        destination: File
    ): InstallResult {
        if (!isSecureHttps(patchUrl) || !isSecureHttps(signatureUrl)) {
            return InstallResult(false, "Only HTTPS patch URLs are accepted.")
        }

        return try {
            val payload = download(patchUrl, MAX_PATCH_BYTES)
            val signature = download(signatureUrl, MAX_SIGNATURE_BYTES)
            verifyAndInstall(payload, signature, destination)
        } catch (error: Exception) {
            InstallResult(false, error.message ?: "Patch download failed.")
        }
    }

    fun verifyAndInstall(
        payload: ByteArray,
        signatureBytes: ByteArray,
        destination: File
    ): InstallResult {
        if (payload.isEmpty() || payload.size > MAX_PATCH_BYTES) {
            return InstallResult(false, "Patch payload size is invalid.")
        }
        if (signatureBytes.isEmpty() || signatureBytes.size > MAX_SIGNATURE_BYTES) {
            return InstallResult(false, "Patch signature size is invalid.")
        }

        return try {
            val key = pinnedPublicKey
                ?: return InstallResult(false, "Signed timetable patching is disabled: RSA public key is blank or invalid.")
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(key)
            verifier.update(payload)
            if (!verifier.verify(signatureBytes)) {
                return InstallResult(false, "Patch signature verification failed.")
            }

            val parent = destination.absoluteFile.parentFile
                ?: return InstallResult(false, "Patch destination has no parent directory.")
            if (!parent.exists() && !parent.mkdirs()) {
                return InstallResult(false, "Could not create patch destination directory.")
            }

            val temp = File.createTempFile("timetable-patch-", ".json.part", parent)
            try {
                temp.writeBytes(payload)
                // Reuse the same strict JSON parser as the runtime overlay before promotion.
                if (TimetablePatchOverlay.load(temp).patchVersion == null) {
                    return InstallResult(false, "Signed patch JSON does not match the supported schema.")
                }

                try {
                    Files.move(
                        temp.toPath(),
                        destination.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(
                        temp.toPath(),
                        destination.toPath(),
                        StandardCopyOption.REPLACE_EXISTING
                    )
                }
                InstallResult(true)
            } finally {
                if (temp.exists()) temp.delete()
            }
        } catch (error: Exception) {
            InstallResult(false, error.message ?: "Patch verification or install failed.")
        }
    }

    private fun download(url: URL, maximumBytes: Int): ByteArray {
        val connection = url.openConnection() as? HttpsURLConnection
            ?: throw IllegalArgumentException("Patch endpoint is not HTTPS.")
        connection.connectTimeout = connectTimeoutMs
        connection.readTimeout = readTimeoutMs
        connection.instanceFollowRedirects = false
        connection.requestMethod = "GET"
        connection.setRequestProperty("Accept", "application/json, application/octet-stream")
        try {
            val code = connection.responseCode
            if (code != HttpsURLConnection.HTTP_OK) {
                throw IllegalStateException("Patch endpoint returned HTTP $code.")
            }
            val declaredLength = connection.contentLengthLong
            if (declaredLength > maximumBytes) {
                throw IllegalArgumentException("Patch response exceeds the size limit.")
            }
            val output = ByteArrayOutputStream(
                if (declaredLength in 1..maximumBytes.toLong()) declaredLength.toInt() else 8192
            )
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maximumBytes) {
                        throw IllegalArgumentException("Patch response exceeds the size limit.")
                    }
                    output.write(buffer, 0, read)
                }
            }
            return output.toByteArray()
        } finally {
            connection.disconnect()
        }
    }

    private fun isSecureHttps(url: URL): Boolean =
        url.protocol.equals("https", ignoreCase = true) &&
            url.host.isNotBlank() &&
            url.userInfo == null

    companion object {
        const val MAX_PATCH_BYTES = 8 * 1024 * 1024
        const val MAX_SIGNATURE_BYTES = 8 * 1024
        const val MAX_MANIFEST_BYTES = 64 * 1024
        const val MANIFEST_SCHEMA_VERSION = 1

        fun fromBuildConfig(): TimetableDeltaPatchLoader {
            val manifestUrl = BuildConfig.TIMETABLE_PATCH_MANIFEST_URL
                .trim()
                .takeIf { it.isNotEmpty() }
                ?.let { runCatching { URL(it) }.getOrNull() }
            val publicKey = BuildConfig.TIMETABLE_PATCH_RSA_PUBLIC_KEY
                .trim()
                .takeIf { it.isNotEmpty() }
                ?.let { encoded ->
                    runCatching {
                        val der = Base64.getDecoder().decode(encoded)
                        KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der))
                    }.getOrNull()
                }
            return TimetableDeltaPatchLoader(
                pinnedPublicKey = publicKey,
                configuredManifestUrl = manifestUrl
            )
        }

        fun configured(manifestUrl: String, rsaPublicKeyBase64: String): TimetableDeltaPatchLoader {
            val url = manifestUrl.trim().takeIf { it.isNotEmpty() }?.let {
                runCatching { URL(it) }.getOrNull()
            }
            val key = rsaPublicKeyBase64.trim().takeIf { it.isNotEmpty() }?.let {
                runCatching {
                    val der = Base64.getDecoder().decode(it)
                    KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der))
                }.getOrNull()
            }
            return TimetableDeltaPatchLoader(key, url)
        }
    }
}
