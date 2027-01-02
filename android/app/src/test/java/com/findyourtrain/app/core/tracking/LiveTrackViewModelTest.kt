package com.findyourtrain.app.core.tracking

import com.findyourtrain.app.data.user.SavedLiveTrainEntity
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTrackViewModelTest {
    @Test
    fun initialStateIsNullEvenWhenSavedTrainsExist() {
        val storage = InMemorySelectionStorage().apply {
            savedTrains += train(12627)
            savedTrains += train(12628)
        }
        val viewModel = LiveTrackViewModel(storage, RecordingSessionController())
        assertNull(viewModel.activeTrain.value)
        assertNull(viewModel.originDepartureDate.value)
    }

    @Test
    fun explicitSelectTrainUpdatesStateAndPersistsSelection() {
        val storage = InMemorySelectionStorage()
        val selected = train(12627)
        val viewModel = LiveTrackViewModel(storage, RecordingSessionController())
        val startDate = LocalDate.of(2027, 1, 1)
        viewModel.selectTrain(selected, startDate)
        assertEquals(selected, viewModel.activeTrain.value)
        assertEquals(selected, storage.selection)
        assertEquals(startDate, storage.originDate)
        assertEquals(startDate, viewModel.originDepartureDate.value)
    }

    @Test
    fun selectedOriginDepartureDateSurvivesViewModelRecreationAndChanges() {
        val storage = InMemorySelectionStorage()
        val first = LiveTrackViewModel(storage, RecordingSessionController())
        val selected = train(12627)
        val startDate = LocalDate.of(2027, 1, 1)
        first.selectTrain(selected, startDate)

        val restored = LiveTrackViewModel(storage, RecordingSessionController())
        assertEquals(startDate, restored.originDepartureDate.value)
        val nextDate = LocalDate.of(2026, 12, 31)
        restored.updateOriginDepartureDate(nextDate)

        val afterChange = LiveTrackViewModel(storage, RecordingSessionController())
        assertEquals(nextDate, afterChange.originDepartureDate.value)
        assertEquals(nextDate, storage.originDate)
    }

    @Test
    fun selectingSameTrainWithoutNewDateKeepsExactPreviouslySelectedRun() {
        val storage = InMemorySelectionStorage()
        val viewModel = LiveTrackViewModel(storage, RecordingSessionController())
        val selected = train(12627)
        val startDate = LocalDate.of(2026, 12, 31)
        viewModel.selectTrain(selected, startDate)
        viewModel.selectTrain(selected.copy(lastOpenedAt = 1_700_000_200_000L))
        assertEquals(startDate, viewModel.originDepartureDate.value)
    }

    @Test
    fun killClearSetsNullCancelsAlarmSessionAndPersistsClearedState() {
        val storage = InMemorySelectionStorage()
        val controller = RecordingSessionController()
        val viewModel = LiveTrackViewModel(storage, controller)
        viewModel.selectTrain(train(12627), LocalDate.of(2027, 1, 1))
        viewModel.clear()
        assertNull(viewModel.activeTrain.value)
        assertNull(viewModel.originDepartureDate.value)
        assertNull(storage.selection)
        assertNull(storage.originDate)
        assertEquals(1, controller.stopAndCancelCalls)
    }

    @Test
    fun manuallyStoppedStateSurvivesViewModelRecreationUntilExplicitStartOrReselect() {
        val storage = InMemorySelectionStorage()
        val first = LiveTrackViewModel(storage, RecordingSessionController())
        first.selectTrain(train(12627))
        first.markTrackingStopped(12627)

        val restored = LiveTrackViewModel(storage, RecordingSessionController())
        assertTrue(restored.isTrackingManuallyStopped(12627))

        restored.allowTrackingStart(12627)
        assertTrue(!restored.isTrackingManuallyStopped(12627))
        restored.markTrackingStopped(12627)
        restored.selectTrain(train(12627))
        assertTrue(!restored.isTrackingManuallyStopped(12627))
    }

    @Test
    fun coldStartRestoresOnlyAnExplicitSelectionAndPreservesClear() {
        val storage = InMemorySelectionStorage()
        val selected = train(12627)
        LiveTrackViewModel(storage, RecordingSessionController()).selectTrain(selected)
        val restored = LiveTrackViewModel(storage, RecordingSessionController())
        assertEquals(selected, restored.activeTrain.value)
        restored.clear()
        val afterClear = LiveTrackViewModel(storage, RecordingSessionController())
        assertNull(afterClear.activeTrain.value)
        assertNull(afterClear.originDepartureDate.value)
        assertTrue(storage.selection == null)
    }

    private fun train(trainNo: Int) = SavedLiveTrainEntity(
        trainNo = trainNo,
        addedAt = 1_700_000_000_000L,
        lastOpenedAt = 1_700_000_100_000L,
        isCompleted = false
    )

    private class InMemorySelectionStorage : LiveTrackSelectionStorage {
        var selection: SavedLiveTrainEntity? = null
        var originDate: LocalDate? = null
        var manuallyStoppedTrainNo: Int? = null
        val savedTrains = mutableListOf<SavedLiveTrainEntity>()
        override fun readSelection(): SavedLiveTrainEntity? = selection
        override fun persistSelection(train: SavedLiveTrainEntity) { selection = train }
        override fun clearSelection() { selection = null; originDate = null; manuallyStoppedTrainNo = null }
        override fun readOriginDepartureDate(): LocalDate? = originDate
        override fun persistOriginDepartureDate(date: LocalDate) { originDate = date }
        override fun markTrackingStopped(trainNo: Int) { manuallyStoppedTrainNo = trainNo }
        override fun isTrackingStopped(trainNo: Int): Boolean = manuallyStoppedTrainNo == trainNo
        override fun clearTrackingStopped(trainNo: Int) {
            if (manuallyStoppedTrainNo == trainNo) manuallyStoppedTrainNo = null
        }
    }

    private class RecordingSessionController : LiveTrackSessionController {
        var stopAndCancelCalls = 0
        override fun stopActiveTrackingAndCancelWork() { stopAndCancelCalls += 1 }
    }
}
