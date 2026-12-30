package com.findyourtrain.app.data.timetable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VerifiedTrainScheduleParserTest {
    private val validPayload = """
        {
          "schema_version": 1,
          "trains": [{
            "train_no": 16275,
            "previous_train_no": 20676,
            "name": "Vishwamanava Express",
            "type": "SF",
            "days_of_run": 21,
            "source_url": "https://example.org/open-data/train/16275",
            "source_license": "MIT",
            "alias_source_url": "https://example.org/notices/renumbering-20676",
            "effective_from": "2027-01-01",
            "stops": [
              {"stop_seq": 1, "station_code": "CPT", "station_name": "Channapatna",
               "arrival_min": 500, "departure_min": 501, "distance_km": 0,
               "latitude": 12.65, "longitude": 77.20},
              {"stop_seq": 2, "station_code": "SBC", "station_name": "KSR Bengaluru",
               "arrival_min": 550, "departure_min": 550, "distance_km": 55,
               "latitude": 12.98, "longitude": 77.57}
            ]
          }]
        }
    """.trimIndent().toByteArray(Charsets.UTF_8)

    @Test
    fun parsesSignedMockPayloadIntoRoomRowsForImmediateLocalSearch() {
        val schedule = VerifiedTrainScheduleParser.parseSignedPayload(validPayload).single()
        val train = schedule.toTrainEntity()
        val rows = schedule.toScheduleRows(mapOf("CPT" to 1, "SBC" to 2))

        assertEquals(16275, train.trainNo)
        assertEquals("Vishwamanava Express", train.name)
        assertEquals(21, train.runDays)
        assertEquals(20676, train.previousTrainNo)
        assertEquals(2, rows.size)
        assertEquals(1, rows[0].stopSeq)
        assertEquals(2, rows[1].stationId)
        assertEquals(55.0, rows[1].distanceKm, 0.001)
    }

    @Test
    fun rejectsOutOfOrderStopsAndUnlicensedSources() {
        val outOfOrder = String(validPayload).replace(
            "\"stop_seq\": 2", "\"stop_seq\": 1"
        ).toByteArray(Charsets.UTF_8)
        assertThrows(IllegalArgumentException::class.java) {
            VerifiedTrainScheduleParser.parseSignedPayload(outOfOrder)
        }

        val unlicensed = String(validPayload).replace(
            "\"source_license\": \"MIT\"", "\"source_license\": \"UNKNOWN\""
        ).toByteArray(Charsets.UTF_8)
        assertThrows(IllegalArgumentException::class.java) {
            VerifiedTrainScheduleParser.parseSignedPayload(unlicensed)
        }
    }
}
