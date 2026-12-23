package com.findyourtrain.app.core.pnr

import java.time.DateTimeException
import java.time.LocalDate

data class ParsedPnr(
    val pnrNumber: String,
    val trainNumber: Int?,
    val journeyDate: LocalDate?
)

sealed class IrctcSmsParseResult {
    data class Success(val parsedPnr: ParsedPnr) : IrctcSmsParseResult()
    data class Failure(val reason: ErrorReason) : IrctcSmsParseResult()
}

enum class ErrorReason {
    EMPTY_TEXT,
    MISSING_PNR,
    INVALID_PNR
}

/** Offline parser for user-pasted IRCTC booking SMS text. */
object IrctcSmsParser {
    private val pnrLabelPattern = Regex("""\bPNR\b""", RegexOption.IGNORE_CASE)
    private val pnrValuePattern = Regex(
        """\bPNR(?:[ \t]+(?:NO\.?|NUMBER))?[ \t]*[:#=\-]?[ \t]*(\d+)""",
        RegexOption.IGNORE_CASE
    )
    private val trainPattern = Regex(
        """\b(?:TRN|TRAIN(?:[ \t]+(?:NO\.?|NUMBER))?)[ \t]*[:#=\-]?[ \t]*(\d{5})(?!\d)""",
        RegexOption.IGNORE_CASE
    )
    private val journeyDatePattern = Regex(
        """\b(?:DOJ|DT|DATE\s+OF\s+JOURNEY|JOURNEY\s+DATE)\b\s*[:#=\-]?\s*(\d{1,2})[./-](\d{1,2})[./-](\d{2}|\d{4})\b""",
        RegexOption.IGNORE_CASE
    )

    fun parse(text: String): IrctcSmsParseResult {
        if (text.isBlank()) return IrctcSmsParseResult.Failure(ErrorReason.EMPTY_TEXT)

        val pnrMatch = pnrValuePattern.find(text)
            ?: return IrctcSmsParseResult.Failure(
                if (pnrLabelPattern.containsMatchIn(text)) ErrorReason.INVALID_PNR
                else ErrorReason.MISSING_PNR
            )

        val pnrNumber = pnrMatch.groupValues[1]
        if (pnrNumber.length != 10) {
            return IrctcSmsParseResult.Failure(ErrorReason.INVALID_PNR)
        }

        val trainNumber = trainPattern.find(text)
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()

        return IrctcSmsParseResult.Success(
            ParsedPnr(
                pnrNumber = pnrNumber,
                trainNumber = trainNumber,
                journeyDate = parseJourneyDate(text)
            )
        )
    }

    private fun parseJourneyDate(text: String): LocalDate? {
        val match = journeyDatePattern.find(text) ?: return null
        val day = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val yearText = match.groupValues[3]
        val parsedYear = yearText.toIntOrNull() ?: return null
        val year = if (yearText.length == 2) {
            if (parsedYear >= 70) 1900 + parsedYear else 2000 + parsedYear
        } else {
            parsedYear
        }

        return try {
            LocalDate.of(year, month, day)
        } catch (_: DateTimeException) {
            null
        }
    }
}
