package com.findyourtrain.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.findyourtrain.app.data.timetable.LatestQuerySearchPipeline
import com.findyourtrain.app.data.timetable.StationEntity
import com.findyourtrain.app.data.timetable.StationRepository
import com.findyourtrain.app.data.timetable.TimetableDao
import com.findyourtrain.app.data.timetable.TrainEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOf

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class StationSearchViewModel(
    private val repository: StationRepository
) : ViewModel() {
    private val fromQuery = MutableStateFlow("")
    private val toQuery = MutableStateFlow("")
    private val _trainQuery = MutableStateFlow("")
    private val trainSearchRevision = MutableStateFlow(0)
    private val fromSearchPipeline = LatestQuerySearchPipeline(emptyList<StationEntity>()) {
        repository.searchStations(it)
    }
    private val toSearchPipeline = LatestQuerySearchPipeline(emptyList<com.findyourtrain.app.data.timetable.StationEntity>()) {
        repository.searchStations(it)
    }
    private val trainSearchPipeline = LatestQuerySearchPipeline(emptyList<TrainEntity>()) {
        repository.searchTrains(it)
    }
    val trainQuery = _trainQuery.asStateFlow()
    private val _activeTab = MutableStateFlow(0)
    val activeTab = _activeTab.asStateFlow()

    val fromSuggestions = fromSearchPipeline.results(fromQuery)
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val toSuggestions = toSearchPipeline.results(toQuery)
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val trainResults = combine(_trainQuery, _activeTab, trainSearchRevision) { query, tab, _ ->
        if (tab == 1) query else ""
    }
        .flatMapLatest { query -> trainSearchPipeline.results(flowOf(query)) }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun updateFromQuery(query: String) {
        if (query.isBlank()) fromSearchPipeline.clearCache()
        fromQuery.value = query
    }

    fun updateToQuery(query: String) {
        if (query.isBlank()) toSearchPipeline.clearCache()
        toQuery.value = query
    }

    fun updateTrainQuery(query: String) {
        if (query.isBlank()) trainSearchPipeline.clearCache()
        _trainQuery.value = query
    }

    fun refreshTrainSearch() {
        trainSearchPipeline.clearCache()
        trainSearchRevision.value += 1
    }

    fun updateActiveTab(tab: Int) {
        if (tab != 1) trainSearchPipeline.clearCache()
        _activeTab.value = tab
    }

    class Factory(private val dao: TimetableDao) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(StationSearchViewModel::class.java))
            return StationSearchViewModel(StationRepository(dao)) as T
        }
    }
}
