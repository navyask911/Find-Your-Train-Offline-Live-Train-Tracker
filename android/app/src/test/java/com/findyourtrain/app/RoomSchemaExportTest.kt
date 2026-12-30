package com.findyourtrain.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomSchemaExportTest {
    @Test
    fun eachLocalDatabaseExportsItsCurrentVersionSchema() {
        val databases = listOf(
            DatabaseSource(
                sourcePath = "src/main/java/com/findyourtrain/app/data/towers/cache/VerifiedTowerCacheDatabase.kt",
                className = "com.findyourtrain.app.data.towers.cache.VerifiedTowerCacheDatabase",
                version = 1
            ),
            DatabaseSource(
                sourcePath = "src/main/java/com/findyourtrain/app/data/pings/TrainPingDatabase.kt",
                className = "com.findyourtrain.app.data.pings.TrainPingDatabase",
                version = 1
            ),
            DatabaseSource(
                sourcePath = "src/main/java/com/findyourtrain/app/data/user/UserDataDatabase.kt",
                className = "com.findyourtrain.app.data.user.UserDataDatabase",
                version = 6
            )
        )

        databases.forEach { database ->
            val sourceFile = File(database.sourcePath)
            assertTrue("Database source is missing: ${sourceFile.path}", sourceFile.isFile)

            val source = sourceFile.readText()
            val annotationStart = source.indexOf("@Database(")
            val classDeclaration = source.indexOf("abstract class", startIndex = annotationStart)
            assertTrue("${database.className} must declare @Database.", annotationStart >= 0)
            assertTrue("${database.className} must declare its Room database class.", classDeclaration > annotationStart)

            val annotation = source.substring(annotationStart, classDeclaration)
            assertTrue(
                "${database.className} must enable Room schema export.",
                annotation.contains("exportSchema = true")
            )

            val schemaFile = File("schemas/${database.className}/${database.version}.json")
            assertTrue(
                "${database.className} schema is missing: ${schemaFile.path}",
                schemaFile.isFile && schemaFile.length() > 0L
            )
        }
    }

    @Test
    fun userDataDatabaseAddsLearnedTowersWithNonDestructiveMigration() {
        val sourceFile = File("src/main/java/com/findyourtrain/app/data/user/UserDataDatabase.kt")
        assertTrue("user_data.db source is missing.", sourceFile.isFile)
        val source = sourceFile.readText()
        assertTrue("user_data.db must migrate version 2 to 3.", source.contains("Migration(2, 3)"))
        assertTrue("user_data.db must migrate version 3 to 4.", source.contains("Migration(3, 4)"))
        assertTrue("user_data.db must migrate version 4 to 5.", source.contains("Migration(4, 5)"))
        assertTrue("user_data.db must migrate version 5 to 6.", source.contains("Migration(5, 6)"))
        assertTrue(
            "All historical migrations must be registered.",
            source.contains(".addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)")
        )
        assertTrue("user_data.db must retain saved PNRs and live trains.", source.contains("LearnedTowerEntity::class"))
        assertTrue("user_data.db must include local-only train observations.", source.contains("TrainObservationEntity::class"))
        assertTrue("user_data.db must include the on-device missing train queue.", source.contains("MissingTrainQueueEntity::class"))
        assertTrue("user_data.db must not use a destructive migration fallback.",
            !source.contains("fallbackToDestructiveMigration")
        )
    }

    private data class DatabaseSource(
        val sourcePath: String,
        val className: String,
        val version: Int
    )
    @Test
    fun timetableDatabaseAddsAliasesWithoutDestructiveMigration() {
        val sourceFile = File("src/main/java/com/findyourtrain/app/data/timetable/TimetableDatabase.kt")
        assertTrue("timetable.db source is missing.", sourceFile.isFile)
        val source = sourceFile.readText()
        assertTrue("timetable.db must be schema version 2.", source.contains("version = 2"))
        assertTrue("timetable.db must migrate version 1 to 2.", source.contains("Migration(1, 2)"))
        assertTrue("timetable.db must register the alias migration.", source.contains(".addMigrations(MIGRATION_1_2)"))
        assertTrue("timetable.db must not discard existing schedules.", !source.contains("fallbackToDestructiveMigration"))
        val entities = File("src/main/java/com/findyourtrain/app/data/timetable/TimetableEntities.kt").readText()
        assertTrue("TrainEntity must store previous_train_no.", entities.contains("previous_train_no"))
        assertTrue("TrainAliasEntity must be present.", entities.contains("data class TrainAliasEntity"))
    }

}
