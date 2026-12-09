package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ExportedClipDao {
    @Query("SELECT * FROM exported_clips ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<ExportedClipEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ExportedClipEntity)

    @Query("DELETE FROM exported_clips WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM exported_clips")
    suspend fun deleteAll()
}
