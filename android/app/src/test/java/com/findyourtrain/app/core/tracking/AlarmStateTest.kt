package com.findyourtrain.app.core.tracking

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmStateTest {
    @Test
    fun armingPublishesTrueAndPersistsForTheTrainSession() {
        val storage = InMemoryAlarmStateStorage()
        val key = AlarmSessionKey(trainNo = 12627, sessionId = "session-a")
        val holder = DestinationAlarmStateHolder(key, storage)

        holder.arm()

        assertTrue(holder.isArmed.value)
        assertTrue(storage.isPersisted(key))
    }

    @Test
    fun armedStateRestoresAfterColdStart() {
        val storage = InMemoryAlarmStateStorage()
        val key = AlarmSessionKey(trainNo = 12627, sessionId = "session-a")

        DestinationAlarmStateHolder(key, storage).arm()

        // A new holder models a new process reading the same persistent store.
        val restoredHolder = DestinationAlarmStateHolder(key, storage)
        assertTrue(restoredHolder.isArmed.value)
    }

    @Test
    fun disarmingAndCancellingClearFlowAndPersistedState() {
        val storage = InMemoryAlarmStateStorage()
        val key = AlarmSessionKey(trainNo = 12627, sessionId = "session-a")
        val holder = DestinationAlarmStateHolder(key, storage)

        holder.arm()
        holder.disarm()

        assertFalse(holder.isArmed.value)
        assertFalse(storage.isPersisted(key))

        holder.arm()
        holder.cancel()

        assertFalse(holder.isArmed.value)
        assertFalse(storage.isPersisted(key))
        assertFalse(DestinationAlarmStateHolder(key, storage).isArmed.value)
    }

    @Test
    fun alarmStateIsIsolatedByTrainAndTrackingSession() {
        val storage = InMemoryAlarmStateStorage()
        val firstSession = AlarmSessionKey(trainNo = 12627, sessionId = "session-a")
        val secondSessionSameTrain = AlarmSessionKey(trainNo = 12627, sessionId = "session-b")
        val sameSessionIdDifferentTrain = AlarmSessionKey(trainNo = 12628, sessionId = "session-a")

        DestinationAlarmStateHolder(firstSession, storage).arm()

        assertTrue(DestinationAlarmStateHolder(firstSession, storage).isArmed.value)
        assertFalse(DestinationAlarmStateHolder(secondSessionSameTrain, storage).isArmed.value)
        assertFalse(DestinationAlarmStateHolder(sameSessionIdDifferentTrain, storage).isArmed.value)
    }

    private class InMemoryAlarmStateStorage : AlarmStateStorage {
        private val armedSessions = mutableSetOf<AlarmSessionKey>()

        override fun readArmed(sessionKey: AlarmSessionKey): Boolean =
            sessionKey in armedSessions

        override fun persistArmed(sessionKey: AlarmSessionKey) {
            armedSessions += sessionKey
        }

        override fun clearArmed(sessionKey: AlarmSessionKey) {
            armedSessions -= sessionKey
        }

        fun isPersisted(sessionKey: AlarmSessionKey): Boolean =
            sessionKey in armedSessions
    }
}
