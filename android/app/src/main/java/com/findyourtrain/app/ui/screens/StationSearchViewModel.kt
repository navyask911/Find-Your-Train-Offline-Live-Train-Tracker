package com.findyourtrain.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.findyourtrain.app.data.timetable.StationRepository
import com.findyourtrain.app.data.timetable.TimetableDao
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class StationSearchViewModel(
    private val repository: StationRepository
) : ViewModel() {
    private val fromQuery = MutableStateFlow("")
    private val toQuery = MutableStateFlow("")
    private val _trainQuery = MutableStateFlow("")
    val trainQuery = _trainQuery.asStateFlow()
    private val _activeTab = MutableStateFlow(0)
    val activeTab = _activeTab.asStateFlow()

    val fromSuggestions = fromQuery
        .debounce(150)
        .mapLatest { repository.searchStations(it) }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val toSuggestions = toQuery
        .debounce(150)
        .mapLatest { repository.searchStations(it) }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun updateFromQuery(query: String) { fromQuery.value = query }
    fun updateToQuery(query: String) { toQuery.value = query }
    fun updateTrainQuery(query: String) { _trainQuery.value = query }
    fun updateActiveTab(tab: Int) { _activeTab.value = tab }

    class Factory(private val dao: TimetableDao) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(StationSearchViewModel::class.java))
            return StationSearchViewModel(StationRepository(dao)) as T
        }
    }
}
