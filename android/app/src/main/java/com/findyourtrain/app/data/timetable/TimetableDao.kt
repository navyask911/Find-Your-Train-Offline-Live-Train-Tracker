package com.findyourtrain.app.data.timetable

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.RawQuery
import androidx.room.RoomRawQuery

@Dao
interface TimetableDao {

    // Full-text offline station search using SQLite FTS5 virtual table `stations_fts`
    // The FTS5 table is created by the offline data builder, not declared as a Room
    // entity. Room's compile-time SQL validator cannot inspect that virtual table, so
    // use the driver-native raw-query API while retaining Room's result mapping.
    @RawQuery
    suspend fun searchStationsFtsRaw(query: RoomRawQuery): List<StationEntity>

    suspend fun searchStationsFts(ftsQuery: String, limit: Int = 8): List<StationEntity> {
        val query = RoomRawQuery(
            sql = """
                SELECT s.* FROM stations s
                JOIN stations_fts fts ON s.id = fts.rowid
                WHERE stations_fts MATCH ?
                LIMIT ?
            """.trimIndent(),
            onBindStatement = { statement ->
                statement.bindText(1, ftsQuery)
                statement.bindLong(2, limit.toLong())
            }
        )
        return searchStationsFtsRaw(query)
    }

    @Query(
        """
        SELECT * FROM stations
        WHERE UPPER(code) LIKE UPPER(:query) || '%'
           OR LOWER(name) LIKE '%' || LOWER(:query) || '%'
        ORDER BY
            CASE
                WHEN UPPER(code) = UPPER(:query) THEN 0
                WHEN UPPER(code) LIKE UPPER(:query) || '%' THEN 1
                WHEN LOWER(name) LIKE LOWER(:query) || '%' THEN 2
                ELSE 3
            END,
            name COLLATE NOCASE
        LIMIT :limit
        """
    )
    suspend fun searchStationsFallback(query: String, limit: Int = 12): List<StationEntity>

    @Query("SELECT * FROM stations ORDER BY name ASC")
    suspend fun getAllStations(): List<StationEntity>

    @Query(
        """
        SELECT t.* FROM trains t
        WHERE NOT EXISTS (
            SELECT 1 FROM train_aliases hidden
            WHERE hidden.alias_train_no = t.train_no
        )
        ORDER BY t.train_no ASC
        """
    )
    suspend fun getAllTrains(): List<TrainEntity>

    @Query(
        """
        SELECT t.* FROM trains t
        WHERE NOT EXISTS (
                SELECT 1 FROM train_aliases hidden
                WHERE hidden.alias_train_no = t.train_no
            )
          AND (
                CAST(t.train_no AS TEXT) LIKE '%' || :query || '%'
                OR LOWER(t.name) LIKE '%' || LOWER(:query) || '%'
                OR EXISTS (
                    SELECT 1 FROM train_aliases a
                    WHERE a.canonical_train_no = t.train_no
                      AND CAST(a.alias_train_no AS TEXT) LIKE '%' || :query || '%'
                )
            )
        ORDER BY
            CASE
                WHEN CAST(t.train_no AS TEXT) = :query THEN 0
                WHEN EXISTS (
                    SELECT 1 FROM train_aliases a
                    WHERE a.canonical_train_no = t.train_no
                      AND CAST(a.alias_train_no AS TEXT) = :query
                ) THEN 1
                WHEN CAST(t.train_no AS TEXT) LIKE :query || '%' THEN 2
                ELSE 3
            END,
            t.train_no ASC
        LIMIT 30
        """
    )
    suspend fun searchTrains(query: String): List<TrainEntity>

    @Query(
        """
        SELECT
            t.train_no AS train_no,
            t.name AS name,
            t.type AS type,
            t.run_days AS run_days,
            s_from.code AS from_code,
            s_to.code AS to_code,
            sch_from.departure_min AS departure_min,
            sch_to.arrival_min AS arrival_min,
            (sch_to.distance_km - sch_from.distance_km) AS distance_km,
            (sch_to.stop_seq - sch_from.stop_seq - 1) AS intermediate_stops
        FROM trains t
        JOIN schedules sch_from ON sch_from.train_no = t.train_no
        JOIN stations s_from ON s_from.id = sch_from.station_id
        JOIN schedules sch_to ON sch_to.train_no = t.train_no
        JOIN stations s_to ON s_to.id = sch_to.station_id
        WHERE UPPER(s_from.code) = UPPER(:fromCode)
          AND UPPER(s_to.code) = UPPER(:toCode)
          AND sch_from.stop_seq < sch_to.stop_seq
          AND NOT EXISTS (
              SELECT 1 FROM train_aliases hidden
              WHERE hidden.alias_train_no = t.train_no
          )
        ORDER BY (sch_from.departure_min % 1440) ASC
        """
    )
    suspend fun findTrainsBetweenStations(fromCode: String, toCode: String): List<RouteMatchRow>

    @Query(
        """
        SELECT
            sch.stop_seq AS stop_seq,
            st.code AS station_code,
            st.name AS station_name,
            sch.arrival_min AS arrival_min,
            sch.departure_min AS departure_min,
            sch.distance_km AS distance_km,
            sch.platform_hint AS platform_hint,
            st.lat AS station_lat,
            st.lon AS station_lon,
            pd.platform_no AS platform_no,
            pd.source AS platform_source,
            pd.confidence_count AS confidence_count,
            pd.last_verified_at AS last_verified_at
        FROM schedules sch
        JOIN stations st ON st.id = sch.station_id
        LEFT JOIN platform_data pd
            ON pd.train_no = sch.train_no AND pd.station_code = st.code
        WHERE sch.train_no = COALESCE(
            (SELECT canonical_train_no FROM train_aliases WHERE alias_train_no = :trainNo),
            :trainNo
        )
        ORDER BY sch.stop_seq ASC
        """
    )
    suspend fun getScheduleWithPlatforms(trainNo: Int): List<StopWithStationRow>

    @Query(
        """
        SELECT
            sch.train_no AS train_no,
            t.name AS train_name,
            t.type AS train_type,
            sch.stop_seq AS stop_seq,
            st.code AS station_code,
            st.name AS station_name,
            sch.arrival_min AS arrival_min,
            sch.departure_min AS departure_min,
            sch.platform_hint AS platform_hint,
            pd.platform_no AS platform_no
        FROM schedules sch
        JOIN trains t ON t.train_no = sch.train_no
        JOIN stations st ON st.id = sch.station_id
        LEFT JOIN platform_data pd
            ON pd.train_no = sch.train_no AND pd.station_code = st.code
        WHERE UPPER(st.code) = UPPER(:stationCode)
          AND NOT EXISTS (
              SELECT 1 FROM train_aliases hidden
              WHERE hidden.alias_train_no = t.train_no
          )
        ORDER BY sch.departure_min ASC, sch.train_no ASC, sch.stop_seq ASC
        """
    )
    suspend fun getStationDepartures(stationCode: String): List<StationDepartureCandidate>

    @Query(
        """
        SELECT * FROM trains
        WHERE train_no = COALESCE(
            (SELECT canonical_train_no FROM train_aliases WHERE alias_train_no = :trainNo),
            :trainNo
        )
        LIMIT 1
        """
    )
    suspend fun getTrainByNumber(trainNo: Int): TrainEntity?

    @Query(
        """
        SELECT * FROM coach_layouts
        WHERE train_no = COALESCE(
            (SELECT canonical_train_no FROM train_aliases WHERE alias_train_no = :trainNo),
            :trainNo
        )
        LIMIT 1
        """
    )
    suspend fun getCoachLayout(trainNo: Int): CoachLayoutEntity?

    @Query(
        """
        SELECT * FROM platform_data
        WHERE train_no = COALESCE(
            (SELECT canonical_train_no FROM train_aliases WHERE alias_train_no = :trainNo),
            :trainNo
        )
          AND station_code = :stationCode
        LIMIT 1
        """
    )
    suspend fun getPlatformData(trainNo: Int, stationCode: String): PlatformDataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlatformData(platform: PlatformDataEntity)

    @Query("SELECT COUNT(*) FROM stations")
    suspend fun countStations(): Int

    @Query("SELECT COUNT(*) FROM trains")
    suspend fun countTrains(): Int

    @Query("SELECT COUNT(*) FROM schedules")
    suspend fun countSchedules(): Int

    @Query("SELECT * FROM stations WHERE UPPER(code) = UPPER(:stationCode) LIMIT 1")
    suspend fun getStationByCode(stationCode: String): StationEntity?

    @Query("SELECT COALESCE(MAX(id), 0) + 1 FROM stations")
    suspend fun nextStationId(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVerifiedTrain(train: TrainEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVerifiedStation(station: StationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVerifiedTrainAlias(alias: TrainAliasEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVerifiedScheduleRows(stops: List<ScheduleStopEntity>)

    @Query("DELETE FROM schedules WHERE train_no = :trainNo")
    suspend fun deleteScheduleForVerifiedTrain(trainNo: Int)

    /**
     * Called only with a payload whose RSA signature and schema have already passed validation.
     * The whole train/alias/station/stop replacement is atomic, and the normal local FTS triggers
     * are preserved because stations are written through Room rather than raw external SQL.
     */
    @Transaction
    suspend fun persistVerifiedTrainSchedule(schedule: VerifiedTrainSchedule) {
        upsertVerifiedTrain(schedule.toTrainEntity())
        val stationIds = linkedMapOf<String, Int>()
        schedule.stops.forEach { stop ->
            if (!stationIds.containsKey(stop.stationCode)) {
                val existing = getStationByCode(stop.stationCode)
                val station = StationEntity(
                    id = existing?.id ?: nextStationId(),
                    code = stop.stationCode,
                    name = if (existing?.name.isNullOrBlank()) stop.stationName else existing!!.name,
                    lat = if (existing != null && existing.lat != 0.0) existing.lat else stop.latitude,
                    lon = if (existing != null && existing.lon != 0.0) existing.lon else stop.longitude
                )
                upsertVerifiedStation(station)
                stationIds[stop.stationCode] = station.id
            }
        }
        deleteScheduleForVerifiedTrain(schedule.trainNo)
        insertVerifiedScheduleRows(schedule.toScheduleRows(stationIds))
        schedule.previousTrainNo?.let { previous ->
            upsertVerifiedTrainAlias(
                TrainAliasEntity(
                    aliasTrainNo = previous,
                    canonicalTrainNo = schedule.trainNo,
                    effectiveFrom = schedule.effectiveFrom,
                    effectiveTo = null,
                    sourceUrl = requireNotNull(schedule.aliasSourceUrl)
                )
            )
        }
    }
}
