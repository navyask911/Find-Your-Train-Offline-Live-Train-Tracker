package com.findyourtrain.app.core.pnr

import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class IrctcSmsParserTest {
    @Test
    fun parsesColonDelimitedPnrTrainAndTwoDigitYearDate() {
        val parsed = success("Your IRCTC ticket is booked. PNR:1234567890 TRN:12627 DT:25-12-26")
        assertEquals("1234567890", parsed.pnrNumber)
        assertEquals(12627, parsed.trainNumber)
        assertEquals(LocalDate.of(2026, 12, 25), parsed.journeyDate)
    }

    @Test
    fun parsesWhitespacePnrTrainNoAndFourDigitSlashDate() {
        val parsed = success("PNR 0987654321\nTrain No. 12951\nDOJ 25/12/2026")
        assertEquals("0987654321", parsed.pnrNumber)
        assertEquals(12951, parsed.trainNumber)
        assertEquals(LocalDate.of(2026, 12, 25), parsed.journeyDate)
    }

    @Test
    fun parsesPnrNoTrainNumberAndDotSeparatedDate() {
        val parsed = success("PNR No: 1234509876\nTRAIN NUMBER: 12560\nDATE OF JOURNEY 7.1.2027")
        assertEquals("1234509876", parsed.pnrNumber)
        assertEquals(12560, parsed.trainNumber)
        assertEquals(LocalDate.of(2027, 1, 7), parsed.journeyDate)
    }

    @Test
    fun missingOptionalTrainAndDateAreReturnedAsNull() {
        val parsed = success("PNR:1234567890")
        assertNull(parsed.trainNumber)
        assertNull(parsed.journeyDate)
    }

    @Test
    fun emptyTextReturnsEmptyTextFailure() {
        val result = IrctcSmsParser.parse("  \n  ")
        assertEquals(ErrorReason.EMPTY_TEXT, (result as IrctcSmsParseResult.Failure).reason)
    }

    @Test
    fun missingPnrReturnsMissingPnrFailure() {
        val result = IrctcSmsParser.parse("Train:12627 DOJ:25/12/2026")
        assertEquals(ErrorReason.MISSING_PNR, (result as IrctcSmsParseResult.Failure).reason)
    }

    @Test
    fun malformedPnrLengthsReturnInvalidPnrFailure() {
        listOf("PNR:123456789", "PNR 12345678901", "PNR:").forEach { sms ->
            val result = IrctcSmsParser.parse(sms)
            assertEquals(
                "Unexpected result for: $sms",
                ErrorReason.INVALID_PNR,
                (result as IrctcSmsParseResult.Failure).reason
            )
        }
    }

    @Test
    fun invalidCalendarDateDoesNotCreateAJourneyDate() {
        val parsed = success("PNR:1234567890 TRN:12627 DOJ:32-13-2026")
        assertNull(parsed.journeyDate)
    }

    @Test
    fun androidManifestDoesNotDeclareReadSmsPermission() {
        val candidates = mutableListOf<File>()
        var directory: File? = File(System.getProperty("user.dir")).absoluteFile
        while (directory != null) {
            candidates += File(directory, "android/app/src/main/AndroidManifest.xml")
            candidates += File(directory, "app/src/main/AndroidManifest.xml")
            candidates += File(directory, "src/main/AndroidManifest.xml")
            directory = directory.parentFile
        }
        val manifest = candidates.firstOrNull { it.isFile }
        assertNotNull("AndroidManifest.xml must be available to JVM tests", manifest)
        assertFalse(
            "READ_SMS must never be requested by this app",
            manifest!!.readText().contains("android.permission.READ_SMS")
        )
    }

    private fun success(text: String): ParsedPnr {
        val result = IrctcSmsParser.parse(text)
        assertNotNull(result)
        return (result as IrctcSmsParseResult.Success).parsedPnr
    }
}
