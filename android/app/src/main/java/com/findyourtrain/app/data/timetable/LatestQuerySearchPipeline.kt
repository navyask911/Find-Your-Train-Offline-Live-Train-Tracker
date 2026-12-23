package com.findyourtrain.app.data.timetable

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.catch

/**
 * Debounced, cancellation-aware search pipeline.
 *
 * flatMapLatest is deliberately outside the delay: every keystroke cancels the
 * previous in-flight search immediately, while the new search itself waits for
 * a short quiet period before calling the repository.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
internal class LatestQuerySearchPipeline<T>(
    private val emptyResult: T,
    private val debounceMillis: Long = 150L,
    private val search: suspend (String) -> T
) {
    private var lastSuccessfulQuery: String? = null
    private var cachedResult: T? = null
    private var hasCachedResult = false

    fun results(queries: Flow<String>): Flow<T> =
        queries.flatMapLatest { rawQuery ->
            val query = rawQuery.trim()
            if (query.isEmpty()) {
                clearCache()
                flowOf(emptyResult)
            } else {
                flow {
                    delay(debounceMillis)
                    if (hasCachedResult && lastSuccessfulQuery == query) {
                        @Suppress("UNCHECKED_CAST")
                        emit(cachedResult as T)
                    } else {
                        // Cache only after a successful completion. A cancelled or
                        // failed stale query must never suppress a later re-fetch.
                        val result = search(query)
                        lastSuccessfulQuery = query
                        cachedResult = result
                        hasCachedResult = true
                        emit(result)
                    }
                }.catch {
                    // A failing query clears only its own result; the shared query
                    // stream remains alive and accepts subsequent keystrokes.
                    emit(emptyResult)
                }
            }
        }

    fun clearCache() {
        lastSuccessfulQuery = null
        cachedResult = null
        hasCachedResult = false
    }
}
