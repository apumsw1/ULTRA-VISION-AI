package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "evidence_items")
data class EvidenceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val categoryName: String,
    val filePath: String,
    val thumbnailPath: String,
    val mimeType: String,
    val summary: String,
    val reportDetails: String,
    val notes: String = "",
    val cloudSyncStatus: String = "Local Stored (Cloud Storage Optional)",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "vision_reports")
data class ReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryName: String,
    val title: String,
    val summary: String,
    val detailsBody: String,
    val sourceReferences: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Dao
interface EvidenceDao {
    @Query("SELECT * FROM evidence_items ORDER BY createdAtMillis DESC")
    fun getAllEvidence(): Flow<List<EvidenceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvidence(item: EvidenceEntity): Long

    @Query("UPDATE evidence_items SET title = :newTitle WHERE id = :id")
    suspend fun renameEvidence(id: Long, newTitle: String)

    @Query("UPDATE evidence_items SET notes = :notes WHERE id = :id")
    suspend fun updateEvidenceNotes(id: Long, notes: String)

    @Query("DELETE FROM evidence_items WHERE id = :id")
    suspend fun deleteEvidenceById(id: Long)
}

@Dao
interface ReportDao {
    @Query("SELECT * FROM vision_reports ORDER BY createdAtMillis DESC")
    fun getAllReports(): Flow<List<ReportEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReport(report: ReportEntity): Long

    @Query("DELETE FROM vision_reports WHERE id = :id")
    suspend fun deleteReportById(id: Long)
}
