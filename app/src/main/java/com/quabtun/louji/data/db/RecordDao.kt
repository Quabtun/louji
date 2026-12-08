package com.quabtun.louji.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.quabtun.louji.model.DecisionStats
import com.quabtun.louji.model.LocationStat
import com.quabtun.louji.model.RecordStats
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TrustListCounts
import kotlinx.coroutines.flow.Flow

private const val FILTER_WHERE = """
    SELECT * FROM records
    WHERE (
        :query = ''
        OR location LIKE '%' || :query || '%'
        OR orderNo LIKE '%' || :query || '%'
        OR phoneTail LIKE '%' || :query || '%'
        OR floor LIKE '%' || :query || '%'
        OR roomNo LIKE '%' || :query || '%'
        OR remark LIKE '%' || :query || '%'
        OR climbNote LIKE '%' || :query || '%'
        OR personalityNote LIKE '%' || :query || '%'
        OR personalityTags LIKE '%' || :query || '%'
        OR accessCode LIKE '%' || :query || '%'
        OR phoneExt LIKE '%' || :query || '%'
    )
    AND (
        :filter = 'ALL'
        OR (:filter = 'STAIRS' AND noStairs != 'YES')
        OR (:filter = 'NO_STAIRS' AND noStairs = 'YES')
        OR (:filter = 'WILL_COME_DOWN' AND willComeDown = 'YES')
        OR (:filter = 'WARNING' AND isWarning = 1)
    )
    AND (:trustList = '' OR trustList = :trustList)
    AND archived = :archived
    AND deletedAt = 0
"""

/** A minimal coordinate projection for same-location inheritance. */
data class CoordinateRow(
    val latitude: Double,
    val longitude: Double,
)

@Dao
interface RecordDao {
    @Transaction
    @Query("SELECT * FROM records ORDER BY updatedAt DESC, id DESC")
    fun observeAll(): Flow<List<RecordWithAttachments>>

    @Transaction
    @Query(FILTER_WHERE + " ORDER BY updatedAt DESC, id DESC")
    fun observeFiltered(
        query: String,
        filter: String,
        archived: Int,
        trustList: String = "",
    ): Flow<List<RecordWithAttachments>>

    @Transaction
    @Query(
        FILTER_WHERE +
            " AND (:startTime = 0 OR createdAt >= :startTime)" +
            " AND (:endTime = 0 OR createdAt < :endTime)" +
            " ORDER BY updatedAt DESC, id DESC",
    )
    fun observeFilteredByDate(
        query: String,
        filter: String,
        archived: Int,
        startTime: Long,
        endTime: Long,
        trustList: String = "",
    ): Flow<List<RecordWithAttachments>>

    @Transaction
    @Query(
        FILTER_WHERE +
            " AND (:startTime = 0 OR createdAt >= :startTime)" +
            " AND (:endTime = 0 OR createdAt < :endTime)" +
            " ORDER BY updatedAt DESC, id DESC",
    )
    fun loadFilteredPagedSource(
        query: String,
        filter: String,
        archived: Int,
        startTime: Long,
        endTime: Long,
        trustList: String = "",
    ): androidx.paging.PagingSource<Int, RecordWithAttachments>

    @Transaction
    @Query("UPDATE records SET location = :target, updatedAt = :updatedAt WHERE location = :source")
    suspend fun renameLocation(source: String, target: String, updatedAt: Long): Int

    @Query(
        """
        SELECT COUNT(*) FROM records
        WHERE archived = 0 AND deletedAt = 0 AND noStairs = 'UNKNOWN'
        """,
    )
    fun observePendingCount(): Flow<Int>

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN trustList = 'WHITELIST' THEN 1 ELSE 0 END), 0) AS whitelist,
            COALESCE(SUM(CASE WHEN trustList = 'BLACKLIST' THEN 1 ELSE 0 END), 0) AS blacklist
        FROM records
        WHERE archived = 0 AND deletedAt = 0
        """,
    )
    fun observeTrustListCounts(): Flow<TrustListCounts>

    @Transaction
    @Query("SELECT * FROM records WHERE deletedAt > 0 ORDER BY deletedAt DESC")
    fun observeTrashed(): Flow<List<RecordWithAttachments>>

    @Query("SELECT COUNT(*) FROM records WHERE deletedAt > 0")
    fun observeTrashedCount(): Flow<Int>

    @Transaction
    @Query("SELECT * FROM records WHERE deletedAt > 0 ORDER BY deletedAt DESC")
    suspend fun getTrashedOnce(): List<RecordWithAttachments>

    @Transaction
    @Query("SELECT * FROM records WHERE id = :id")
    fun observeRecord(id: Long): Flow<RecordWithAttachments?>

    /** Active records that carry a coordinate — stage 2's map screen consumes this directly. */
    @Transaction
    @Query(
        """
        SELECT * FROM records
        WHERE deletedAt = 0 AND archived = 0
          AND latitude IS NOT NULL AND longitude IS NOT NULL
        ORDER BY updatedAt DESC
        """,
    )
    fun observeRecordsWithCoordinates(): Flow<List<RecordWithAttachments>>

    /** Every active record regardless of coordinate, so the map can split located vs unlocated. */
    @Transaction
    @Query("SELECT * FROM records WHERE deletedAt = 0 AND archived = 0 ORDER BY updatedAt DESC, id DESC")
    fun observeActiveRecords(): Flow<List<RecordWithAttachments>>

    /** Newest valid coordinate for a same-location record, used to auto-fill missing coordinates. */
    @Query(
        """
        SELECT latitude, longitude FROM records
        WHERE deletedAt = 0 AND location = :location
          AND latitude IS NOT NULL AND longitude IS NOT NULL
        ORDER BY updatedAt DESC
        LIMIT 1
        """,
    )
    suspend fun findLatestCoordinatesForLocation(location: String): CoordinateRow?

    @Query("UPDATE records SET latitude = :latitude, longitude = :longitude, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateCoordinates(id: Long, latitude: Double, longitude: Double, updatedAt: Long)

    /** 拖动地图修改位置：可选同步更新位置文字。 */
    @Query(
        """
        UPDATE records SET location = :location, latitude = :latitude, longitude = :longitude,
        updatedAt = :updatedAt WHERE id = :id
        """,
    )
    suspend fun updateLocationAndCoordinates(
        id: Long,
        location: String,
        latitude: Double,
        longitude: Double,
        updatedAt: Long,
    )

    @Transaction
    @Query("SELECT * FROM records WHERE id = :id")
    suspend fun getRecord(id: Long): RecordWithAttachments?

    @Transaction
    @Query("SELECT * FROM records ORDER BY createdAt ASC")
    suspend fun getAllOnce(): List<RecordWithAttachments>

    @Transaction
    @Query("SELECT * FROM records WHERE archived = 0 AND deletedAt = 0 ORDER BY createdAt ASC")
    suspend fun getActiveOnce(): List<RecordWithAttachments>

    /** Dedup candidates: every non-deleted row, newest first, across both trust lists. */
    @Query("SELECT * FROM records WHERE deletedAt = 0 ORDER BY updatedAt DESC")
    suspend fun getNonDeletedOnce(): List<RecordEntity>

    @Query(
        """
        SELECT COUNT(*) AS total,
            COALESCE(SUM(CASE WHEN noStairs = 'YES' THEN 1 ELSE 0 END), 0) AS noStairs,
            COALESCE(SUM(CASE WHEN willComeDown = 'YES' THEN 1 ELSE 0 END), 0) AS willComeDown
        FROM records
        WHERE createdAt >= :since AND archived = 0 AND deletedAt = 0
        """,
    )
    fun observeStats(since: Long): Flow<RecordStats>

    @Query(
        """
        SELECT COUNT(*) AS total,
            COALESCE(SUM(CASE WHEN noStairs = 'YES' THEN 1 ELSE 0 END), 0) AS noStairs,
            COALESCE(SUM(CASE WHEN noStairs = 'NO' THEN 1 ELSE 0 END), 0) AS stairs,
            COALESCE(SUM(CASE WHEN noStairs = 'UNKNOWN' THEN 1 ELSE 0 END), 0) AS unknown,
            COALESCE(SUM(CASE WHEN willComeDown = 'YES' THEN 1 ELSE 0 END), 0) AS willComeDown,
            COALESCE(SUM(CASE WHEN willComeDown = 'NO' THEN 1 ELSE 0 END), 0) AS wontComeDown
        FROM records
        WHERE archived = 0 AND deletedAt = 0
          AND createdAt >= :since AND createdAt < :until
        """,
    )
    fun observeDecisionStats(since: Long, until: Long): Flow<DecisionStats>

    @Query(
        """
        SELECT location,
            COUNT(*) AS total,
            COALESCE(SUM(CASE WHEN noStairs = 'YES' THEN 1 ELSE 0 END), 0) AS noStairs,
            COALESCE(SUM(CASE WHEN willComeDown = 'YES' THEN 1 ELSE 0 END), 0) AS willComeDown
        FROM records
        WHERE archived = 0 AND deletedAt = 0 AND location != ''
          AND createdAt >= :since AND createdAt < :until
        GROUP BY location
        ORDER BY total DESC, location ASC
        LIMIT 20
        """,
    )
    fun observeLocationStats(since: Long, until: Long): Flow<List<LocationStat>>

    @Query(
        """
        SELECT location FROM records
        WHERE location != '' AND deletedAt = 0
        GROUP BY location
        ORDER BY MAX(updatedAt) DESC
        LIMIT 12
        """,
    )
    fun observeRecentLocations(): Flow<List<String>>

    @Query(
        """
        SELECT COUNT(*) AS recordCount,
            COALESCE(SUM(CASE WHEN noStairs = 'YES' THEN 1 ELSE 0 END), 0) AS noStairs,
            COALESCE(SUM(CASE WHEN willComeDown = 'YES' THEN 1 ELSE 0 END), 0) AS willComeDown,
            0 AS floorsClimbed
        FROM records
        WHERE archived = 0 AND deletedAt = 0 AND createdAt >= :since AND createdAt < :until
        """,
    )
    fun observeTotalsForRange(since: Long, until: Long): Flow<com.quabtun.louji.model.ClimbTotals>

    @Query(
        """
        SELECT floor, createdAt FROM records
        WHERE archived = 0 AND deletedAt = 0 AND noStairs = 'NO'
          AND createdAt >= :since AND createdAt < :until
        """,
    )
    fun observeClimbedFloorsForRange(since: Long, until: Long): Flow<List<FloorRow>>

    @Query(
        """
        SELECT ((createdAt + :offsetMs) / :dayMs) * :dayMs - :offsetMs AS dayStart,
            COUNT(*) AS total,
            COALESCE(SUM(CASE WHEN noStairs = 'YES' THEN 1 ELSE 0 END), 0) AS noStairs,
            COALESCE(SUM(CASE WHEN noStairs = 'NO' THEN 1 ELSE 0 END), 0) AS stairs
        FROM records
        WHERE archived = 0 AND deletedAt = 0 AND createdAt >= :since
        GROUP BY dayStart
        ORDER BY dayStart ASC
        """,
    )
    fun observeDayBuckets(
        since: Long,
        dayMs: Long,
        offsetMs: Long,
    ): Flow<List<com.quabtun.louji.model.DayBucket>>

    @Query(
        """
        SELECT COUNT(*) AS total,
            COALESCE(SUM(CASE WHEN noStairs = 'YES' THEN 1 ELSE 0 END), 0) AS noStairs,
            COALESCE(SUM(CASE WHEN willComeDown = 'YES' THEN 1 ELSE 0 END), 0) AS willComeDown,
            COALESCE(SUM(CASE WHEN isWarning = 1 THEN 1 ELSE 0 END), 0) AS warnings
        FROM records
        WHERE deletedAt = 0 AND phoneTail = :tail AND phoneTail != ''
        """,
    )
    suspend fun customerAggregateByTail(tail: String): CustomerAgg

    @Query(
        """
        SELECT * FROM records
        WHERE deletedAt = 0 AND phoneTail = :tail AND phoneTail != ''
        ORDER BY createdAt DESC LIMIT 1
        """,
    )
    suspend fun lastRecordByTail(tail: String): RecordEntity?

    @Query(
        """
        SELECT COUNT(*) AS total,
            COALESCE(SUM(CASE WHEN noStairs = 'YES' THEN 1 ELSE 0 END), 0) AS noStairs,
            COALESCE(SUM(CASE WHEN willComeDown = 'YES' THEN 1 ELSE 0 END), 0) AS willComeDown,
            COALESCE(SUM(CASE WHEN isWarning = 1 THEN 1 ELSE 0 END), 0) AS warnings
        FROM records
        WHERE deletedAt = 0 AND location = :location AND roomNo = :roomNo AND roomNo != ''
        """,
    )
    suspend fun customerAggregateByPlace(location: String, roomNo: String): CustomerAgg

    @Query(
        """
        SELECT * FROM records
        WHERE deletedAt = 0 AND location = :location AND roomNo = :roomNo AND roomNo != ''
        ORDER BY createdAt DESC LIMIT 1
        """,
    )
    suspend fun lastRecordByPlace(location: String, roomNo: String): RecordEntity?

    @Query(
        """
        SELECT * FROM records
        WHERE deletedAt = 0 AND location = :location
        ORDER BY createdAt DESC
        """,
    )
    suspend fun recordsAtLocation(location: String): List<RecordEntity>

    @Transaction
    @Query(
        """
        SELECT * FROM records
        WHERE deletedAt = 0 AND archived = 0 AND location = :location
        ORDER BY createdAt DESC
        """,
    )
    fun observeAtLocation(location: String): Flow<List<RecordWithAttachments>>

    @Query(
        """
        SELECT COUNT(*) FROM records
        WHERE location = :location AND orderNo = :orderNo AND createdAt = :createdAt
        """,
    )
    suspend fun countBySignature(location: String, orderNo: String, createdAt: Long): Int

    @Insert
    suspend fun insert(record: RecordEntity): Long

    @Update
    suspend fun update(record: RecordEntity)

    @Query("UPDATE records SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)

    @Query("UPDATE records SET trustList = :trustList, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setTrustList(id: Long, trustList: TrustList, updatedAt: Long)

    @Query("UPDATE records SET archived = :archived WHERE id IN (:ids)")
    suspend fun setArchivedForIds(ids: List<Long>, archived: Boolean)

    @Query("UPDATE records SET deletedAt = :deletedAt WHERE id = :id")
    suspend fun setDeletedAt(id: Long, deletedAt: Long)

    @Query("UPDATE records SET deletedAt = :deletedAt WHERE id IN (:ids)")
    suspend fun setDeletedAtForIds(ids: List<Long>, deletedAt: Long)

    @Transaction
    @Query("SELECT * FROM records WHERE deletedAt > 0 AND deletedAt <= :cutoff")
    suspend fun getTrashedBefore(cutoff: Long): List<RecordWithAttachments>

    @Query("DELETE FROM records WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM records")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM records")
    suspend fun count(): Int
}
