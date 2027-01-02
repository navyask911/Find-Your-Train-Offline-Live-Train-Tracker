package com.findyourtrain.app.core.tracking

import com.findyourtrain.app.data.user.SavedLiveTrainEntity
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
    }

    @Test
    fun explicitSelectTrainUpdatesStateAndPersistsSelection() {
        val storage = InMemorySelectionStorage()
        val selected = train(12627)
        val viewModel = LiveTrackViewModel(storage, RecordingSessionController())
        viewModel.selectTrain(selected)
        assertEquals(selected, viewModel.activeTrain.value)
        assertEquals(selected, storage.selection)
    }

    @Test
    fun killClearSetsNullCancelsAlarmSessionAndWorkAndPersistsClearedState() {
        val storage = InMemorySelectionStorage()
        val controller = RecordingSessionController()
        val viewModel = LiveTrackViewModel(storage, controller)
        viewModel.selectTrain(train(12627))
        viewModel.clear()
        assertNull(viewModel.activeTrain.value)
        assertNull(storage.selection)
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
        var manuallyStoppedTrainNo: Int? = null
        val savedTrains = mutableListOf<SavedLiveTrainEntity>()
        override fun readSelection(): SavedLiveTrainEntity? = selection
        override fun persistSelection(train: SavedLiveTrainEntity) { selection = train }
        override fun clearSelection() { selection = null; manuallyStoppedTrainNo = null }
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
