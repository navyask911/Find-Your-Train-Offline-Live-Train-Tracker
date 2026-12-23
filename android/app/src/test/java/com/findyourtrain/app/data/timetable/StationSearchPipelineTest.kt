package com.findyourtrain.app.data.timetable

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StationSearchPipelineTest {

    @Test
    fun eraseThenRetypeSameQueryClearsCacheAndFetchesAgain() = runBlocking {
        val calls = mutableListOf<String>()
        val queries = MutableSharedFlow<String>(extraBufferCapacity = 4)
        val pipeline = LatestQuerySearchPipeline(
            emptyResult = emptyList<String>(),
            debounceMillis = 0
        ) { query ->
            calls += query
            listOf("$query-${calls.size}")
        }
        val collected = mutableListOf<List<String>>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            pipeline.results(queries).collect { collected += it }
        }

        queries.emit("12627")
        waitUntil { calls.size == 1 }
        queries.emit("")
        waitUntil { collected.lastOrNull()?.isEmpty() == true }
        queries.emit("12627")
        waitUntil { calls.size == 2 }
        collector.cancelAndJoin()

        assertEquals(listOf("12627", "12627"), calls)
        assertEquals(listOf("12627-1"), collected.first())
        assertEquals(listOf("12627-2"), collected.last())
    }

    @Test
    fun flatMapLatestCancelsStaleInFlightQueryImmediately() = runBlocking {
        val started = mutableListOf<String>()
        val cancelled = mutableListOf<String>()
        val completed = mutableListOf<String>()
        val queries = MutableSharedFlow<String>(extraBufferCapacity = 2)
        val pipeline = LatestQuerySearchPipeline(
            emptyResult = "",
            debounceMillis = 0
        ) { query ->
            started += query
            try {
                if (query == "stale") delay(500) else delay(10)
                completed += query
                query
            } catch (cancel: CancellationException) {
                cancelled += query
                throw cancel
            }
        }
        val results = mutableListOf<String>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            pipeline.results(queries).collect { results += it }
        }

        queries.emit("stale")
        waitUntil { started.contains("stale") }
        queries.emit("fresh")
        waitUntil { completed.contains("fresh") }
        delay(30)
        collector.cancelAndJoin()

        assertTrue(cancelled.contains("stale"))
        assertFalse(completed.contains("stale"))
        assertTrue(results.contains("fresh"))
        assertFalse(results.contains("stale"))
    }

    @Test
    fun fts5SanitizerNeutralizesOperatorsAndPunctuation() {
        val sanitized = StationSearchTerms.fts5PrefixQuery("""TK*"^():- OR (MYS-NEAR) AND NOT""")

        assertEquals("tk* AND mys*".replace(" AND ", " AND "), sanitized)
        assertFalse(sanitized.contains('"'))
        assertFalse(sanitized.contains('^'))
        assertFalse(sanitized.contains(':'))
        assertFalse(sanitized.contains('('))
        assertFalse(sanitized.contains(')'))
        assertFalse(sanitized.contains('-'))
        assertFalse(sanitized.contains("OR"))
        assertFalse(sanitized.contains("NOT"))
    }

    @Test
    fun numericTrainAndShortStationCodeRetainLikePrefixFallbackInputs() {
        assertEquals("12627", StationSearchTerms.trainLikeQuery(" 12627 "))
        assertEquals("TK", StationSearchTerms.sanitizeLikeQuery("TK"))
        assertEquals(listOf("TK", "TUMKUR", "TUMAKURU"), StationSearchTerms.queryVariants("TK"))
        assertEquals("tk*", StationSearchTerms.fts5PrefixQuery("TK"))
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        repeat(100) {
            if (condition()) return
            delay(5)
        }
        throw AssertionError("Timed out waiting for search pipeline condition.")
    }
}
