package com.findyourtrain.app.core.updater

import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableDeltaPatchLoaderTest {
    private val payload = """
        {
          "schema_version": 1,
          "patch_version": "2026.12.30.1",
          "source": "reviewed-open-data-delta",
          "patches": [
            {
              "train_no": 16215,
              "stop_seq": 2,
              "station_code": "CPT",
              "arrival_min": 480
            }
          ]
        }
    """.trimIndent().toByteArray(Charsets.UTF_8)

    @Test
    fun installsOnlyWhenRsaSignatureAndPatchSchemaAreValid() {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048)
        }.generateKeyPair()
        val signer = Signature.getInstance("SHA256withRSA").apply {
            initSign(keyPair.private)
            update(payload)
        }
        val signature = signer.sign()
        val target = File(Files.createTempDirectory("fytt-patch-valid").toFile(), "timetable_patches.json")
        val result = TimetableDeltaPatchLoader(keyPair.public)
            .verifyAndInstall(payload, signature, target)

        assertTrue(result.reason ?: "valid patch should install", result.installed)
        assertTrue(target.isFile)
        assertTrue(target.readBytes().contentEquals(payload))
    }

    @Test
    fun blankEndpointOrPublicKeyKeepsConfiguredPatchingDisabled() {
        val disabled = TimetableDeltaPatchLoader.configured("", "")
            .downloadAndInstallConfigured(File("unused-timetable-patches.json"))
        assertFalse(disabled.installed)
        assertTrue(disabled.reason.orEmpty().contains("disabled", ignoreCase = true))

        val noKey = TimetableDeltaPatchLoader.configured(
            "https://example.github.io/fytt/manifest.json", ""
        ).downloadAndInstallConfigured(File("unused-timetable-patches.json"))
        assertFalse(noKey.installed)
        assertTrue(noKey.reason.orEmpty().contains("disabled", ignoreCase = true))
    }

    @Test
    fun rejectsTamperedPayloadAndLeavesExistingPatchUntouched() {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048)
        }.generateKeyPair()
        val signer = Signature.getInstance("SHA256withRSA").apply {
            initSign(keyPair.private)
            update(payload)
        }
        val signature = signer.sign()
        val target = File(Files.createTempDirectory("fytt-patch-invalid").toFile(), "timetable_patches.json")
        target.writeText("existing-safe-patch")
        val tampered = payload.copyOf().also { it[it.lastIndex - 1] = ' '.code.toByte() }

        val result = TimetableDeltaPatchLoader(keyPair.public)
            .verifyAndInstall(tampered, signature, target)

        assertFalse(result.installed)
        assertTrue(target.readText().contains("existing-safe-patch"))
    }
}
