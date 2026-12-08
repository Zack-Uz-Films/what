package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AnalysisSnapshotDao {
    @Query("SELECT * FROM analysis_snapshots ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<AnalysisSnapshotEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(snapshot: AnalysisSnapshotEntity)

    @Query("DELETE FROM analysis_snapshots WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM analysis_snapshots")
    suspend fun deleteAll()
}
