package com.findyourtrain.app.core.tracking

import com.findyourtrain.app.data.towers.CellTowerEntity
import com.findyourtrain.app.data.user.LearnedTowerEntity

data class CellMatcherKey(
    val cellId: Long,
    val lac: Int,
    val mnc: Int,
    val mcc: Int
)

enum class CellMatchSource {
    BUNDLED,
    LOCAL_LEARNED
}

sealed class CellMatcherResult(val source: CellMatchSource) {
    data class Bundled(val tower: CellTowerEntity) : CellMatcherResult(CellMatchSource.BUNDLED)
    data class LocalLearned(val tower: LearnedTowerEntity) : CellMatcherResult(CellMatchSource.LOCAL_LEARNED)
}

/**
 * Deterministic local lookup: immutable bundled towers.db always wins;
 * user_data.db learned_towers is consulted only when no bundled row exists.
 */
class CellMatcher(
    private val bundledLookup: suspend (cellId: Int, lac: Int, mnc: Int) -> CellTowerEntity?,
    private val learnedLookup: suspend (cellId: Long, lac: Int, mnc: Int, mcc: Int) -> LearnedTowerEntity?
) {
    suspend fun match(key: CellMatcherKey): CellMatcherResult? {
        val bundled = if (key.cellId in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) {
            bundledLookup(key.cellId.toInt(), key.lac, key.mnc)
        } else {
            null
        }
        if (bundled != null) return CellMatcherResult.Bundled(bundled)

        val learned = learnedLookup(key.cellId, key.lac, key.mnc, key.mcc)
        return learned?.let(CellMatcherResult::LocalLearned)
    }
}
