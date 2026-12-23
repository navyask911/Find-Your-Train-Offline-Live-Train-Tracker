package com.findyourtrain.app.core.tracking

import com.findyourtrain.app.data.towers.CellTowerEntity
import com.findyourtrain.app.data.user.LearnedTowerEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CellMatcherPrecedenceTest {
    private val key = CellMatcherKey(
        cellId = 12345L,
        lac = 77,
        mnc = 10,
        mcc = 404
    )
    private val bundled = CellTowerEntity(
        cid = 12345,
        lac = 77,
        mnc = 10,
        routeSegmentId = 12,
        offsetKm = 4.5
    )
    private val learned = LearnedTowerEntity(
        id = 8L,
        cellId = 12345L,
        lac = 77,
        mnc = 10,
        mcc = 404,
        latitude = 12.0,
        longitude = 77.005,
        accuracyMeters = 14.0,
        firstSeenMs = 1_700_000_000_000L,
        lastSeenMs = 1_700_000_010_000L,
        seenCount = 3
    )

    @Test
    fun bundledTowersDatabaseAlwaysWinsOverLearnedFallback() = runBlocking {
        var learnedLookupCalled = false
        val matcher = CellMatcher(
            bundledLookup = { _, _, _ -> bundled },
            learnedLookup = { _, _, _, _ ->
                learnedLookupCalled = true
                learned
            }
        )

        val result = matcher.match(key)

        assertTrue(result is CellMatcherResult.Bundled)
        assertEquals(CellMatchSource.BUNDLED, result?.source)
        assertFalse(learnedLookupCalled)
    }

    @Test
    fun learnedTowerIsUsedOnlyWhenBundledTowerIsMissing() = runBlocking {
        val matcher = CellMatcher(
            bundledLookup = { _, _, _ -> null },
            learnedLookup = { cellId, lac, mnc, mcc ->
                if (cellId == key.cellId && lac == key.lac &&
                    mnc == key.mnc && mcc == key.mcc
                ) learned else null
            }
        )

        val result = matcher.match(key)

        assertTrue(result is CellMatcherResult.LocalLearned)
        assertEquals(CellMatchSource.LOCAL_LEARNED, result?.source)
        assertEquals(learned, (result as CellMatcherResult.LocalLearned).tower)
    }

    @Test
    fun noMatchIsNullWhenNeitherLocalSourceContainsTower() = runBlocking {
        val matcher = CellMatcher(
            bundledLookup = { _, _, _ -> null },
            learnedLookup = { _, _, _, _ -> null }
        )

        assertNull(matcher.match(key))
    }
}
