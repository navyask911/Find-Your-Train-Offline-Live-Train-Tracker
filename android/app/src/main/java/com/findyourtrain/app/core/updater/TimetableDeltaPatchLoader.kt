package com.findyourtrain.app.core.updater

import com.findyourtrain.app.data.timetable.TimetablePatchOverlay
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.PublicKey
import java.security.Signature
import javax.net.ssl.HttpsURLConnection

/**
 * Optional HTTPS delivery for a signed timetable_patches.json delta.
 *
 * No endpoint or key is configured here and this class is never invoked automatically.
 * The caller must explicitly supply HTTPS URLs and a pinned, trusted RSA public key.
 * The patch is authenticated before it is atomically installed in app-private storage.
 */
class TimetableDeltaPatchLoader(
    private val pinnedPublicKey: PublicKey,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 30_000
) {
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
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(pinnedPublicKey)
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
    }
}
