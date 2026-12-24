package com.findyourtrain.app.data.timetable

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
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

    @Query("SELECT * FROM trains ORDER BY train_no ASC")
    suspend fun getAllTrains(): List<TrainEntity>

    @Query(
        """
        SELECT * FROM trains
        WHERE CAST(train_no AS TEXT) LIKE '%' || :query || '%'
           OR LOWER(name) LIKE '%' || LOWER(:query) || '%'
        ORDER BY train_no ASC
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
        WHERE sch.train_no = :trainNo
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
        ORDER BY sch.departure_min ASC, sch.train_no ASC, sch.stop_seq ASC
        """
    )
    suspend fun getStationDepartures(stationCode: String): List<StationDepartureCandidate>

    @Query("SELECT * FROM trains WHERE train_no = :trainNo LIMIT 1")
    suspend fun getTrainByNumber(trainNo: Int): TrainEntity?

    @Query("SELECT * FROM coach_layouts WHERE train_no = :trainNo LIMIT 1")
    suspend fun getCoachLayout(trainNo: Int): CoachLayoutEntity?

    @Query("SELECT * FROM platform_data WHERE train_no = :trainNo AND station_code = :stationCode LIMIT 1")
    suspend fun getPlatformData(trainNo: Int, stationCode: String): PlatformDataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlatformData(platform: PlatformDataEntity)

    @Query("SELECT COUNT(*) FROM stations")
    suspend fun countStations(): Int

    @Query("SELECT COUNT(*) FROM trains")
    suspend fun countTrains(): Int

    @Query("SELECT COUNT(*) FROM schedules")
    suspend fun countSchedules(): Int
}
