package com.findyourtrain.app

import androidx.room.Database
import androidx.room.RoomDatabase
import com.findyourtrain.app.data.pings.TrainPingDatabase
import com.findyourtrain.app.data.towers.cache.VerifiedTowerCacheDatabase
import com.findyourtrain.app.data.user.UserDataDatabase
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomSchemaExportTest {
    @Test
    fun eachLocalDatabaseExportsItsCurrentVersionSchema() {
        val databases: List<Class<out RoomDatabase>> = listOf(
            VerifiedTowerCacheDatabase::class.java,
            TrainPingDatabase::class.java,
            UserDataDatabase::class.java
        )

        databases.forEach { databaseClass ->
            val database = databaseClass.getAnnotation(Database::class.java)
            assertNotNull("${databaseClass.simpleName} must declare @Database.", database)
            assertTrue(
                "${databaseClass.simpleName} must enable Room schema export.",
                database.exportSchema
            )

            val schemaFile = File(
                "schemas/${databaseClass.name}/${database.version}.json"
            )
            assertTrue(
                "${databaseClass.simpleName} schema is missing: ${schemaFile.path}",
                schemaFile.isFile && schemaFile.length() > 0L
            )
        }
    }
}
