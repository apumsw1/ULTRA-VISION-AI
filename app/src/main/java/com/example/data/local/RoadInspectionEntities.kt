package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "road_trips")
data class RoadTripEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: String,
    val title: String,
    val startedAtMillis: Long,
    val endedAtMillis: Long? = null,
    val distanceKm: Double = 0.0,
    val routePointsJson: String = "[]",
    val majorDamageCount: Int = 0,
    val minorDamageCount: Int = 0,
    val totalEstimatedCost: Double = 0.0,
    val currencySymbol: String = "₹",
    val pdfReportPath: String = "",
    val status: String = "ACTIVE",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "road_damage_records",
    indices = [
        Index(value = ["latitude", "longitude"]),
        Index(value = ["tripId"]),
        Index(value = ["syncStatus"])
    ]
)
data class RoadDamageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val detectionId: String,
    val tripId: String,
    val damageType: String,
    val damageGroup: String,
    val damageLabel: String,
    val severity: String,
    val isMajorDamage: Boolean,
    val confidence: Float,
    val latitude: Double,
    val longitude: Double,
    val gpsAccuracyMeters: Float,
    val locationTimestampMillis: Long,
    val detectedAtMillis: Long,
    val roadName: String = "",
    val cityRegion: String = "",
    val country: String = "",
    val countryCode: String = "",
    val description: String = "",
    val estimatedDimensionsNote: String = "",
    val safetyRiskNote: String = "",
    val originalImagePath: String,
    val annotatedImagePath: String = "",
    val videoClipPath: String = "",
    val estimatedAreaSqM: Float = 0f,
    val estimatedDepthM: Float = 0f,
    val estimatedVolumeCuM: Float = 0f,
    val asphaltKg: Float = 0f,
    val bitumenKg: Float = 0f,
    val aggregateCuM: Float = 0f,
    val materialCost: Double = 0.0,
    val labourCost: Double = 0.0,
    val machineryCost: Double = 0.0,
    val transportCost: Double = 0.0,
    val estimatedCost: Double = 0.0,
    val currencyCode: String = "INR",
    val currencySymbol: String = "₹",
    val costBenchmarkSource: String = "",
    val verificationStatus: String = "AI_DETECTED",
    val syncStatus: String = "PENDING_SYNC",
    val syncedAtMillis: Long? = null,
    val authorityName: String = "",
    val authorityLevel: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "government_complaints")
data class ComplaintEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val complaintRef: String,
    val tripId: String,
    val departmentName: String,
    val portalUrl: String,
    val officialEmail: String = "",
    val apiEndpoint: String = "",
    val isOwnershipVerified: Boolean = false,
    val subject: String,
    val bodyText: String,
    val gpsSummary: String,
    val estimatedRepairCost: Double = 0.0,
    val currencySymbol: String = "₹",
    val attachmentPathsJson: String = "[]",
    val pdfReportPath: String = "",
    val status: String = "PREPARED",
    val statusHistoryJson: String = "[]",
    val officialResponse: String = "",
    val retryCount: Int = 0,
    val lastError: String = "",
    val submittedAtMillis: Long? = null,
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "vehicle_damage_records")
data class VehicleDamageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val registrationNumber: String,
    val damageDateMillis: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val tyreDamage: String = "",
    val rimDamage: String = "",
    val suspensionDamage: String = "",
    val otherDamageNotes: String = "",
    val photoPathsJson: String = "[]",
    val invoicePath: String = "",
    val estimatedClaimAmount: Double = 0.0,
    val currencySymbol: String = "₹",
    val claimStatus: String = "RECORDED",
    val approvedAmount: Double = 0.0,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "wallet_transactions")
data class WalletTransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val txRef: String,
    val category: String,
    val description: String,
    val amount: Double,
    val currencySymbol: String = "₹",
    val isVerifiedReceived: Boolean = false,
    val paymentReference: String = "",
    val timestampMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "road_audit_logs")
data class RoadAuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val action: String,
    val outcome: String,
    val details: String,
    val timestampMillis: Long = System.currentTimeMillis()
)

@Dao
interface RoadInspectionDao {
    @Query("SELECT * FROM road_trips ORDER BY startedAtMillis DESC")
    fun getAllTrips(): Flow<List<RoadTripEntity>>

    @Query("SELECT * FROM road_trips WHERE tripId = :tripId LIMIT 1")
    suspend fun getTripById(tripId: String): RoadTripEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrip(trip: RoadTripEntity): Long

    @Query("SELECT * FROM road_damage_records ORDER BY detectedAtMillis DESC")
    fun getAllDamages(): Flow<List<RoadDamageEntity>>

    @Query("SELECT * FROM road_damage_records WHERE tripId = :tripId ORDER BY detectedAtMillis DESC")
    suspend fun getDamagesForTripSnapshot(tripId: String): List<RoadDamageEntity>

    @Query("SELECT * FROM road_damage_records WHERE syncStatus != 'SYNCED' ORDER BY detectedAtMillis ASC")
    suspend fun getUnsyncedDamagesSnapshot(): List<RoadDamageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDamage(damage: RoadDamageEntity): Long

    @Query("UPDATE road_damage_records SET verificationStatus = :status, damageType = :damageType, damageLabel = :damageLabel, isMajorDamage = :isMajor WHERE id = :id")
    suspend fun updateDamageClassification(
        id: Long,
        status: String,
        damageType: String,
        damageLabel: String,
        isMajor: Boolean
    )

    @Query("UPDATE road_damage_records SET syncStatus = :syncStatus, syncedAtMillis = :syncedAtMillis WHERE id = :id")
    suspend fun updateDamageSyncStatus(id: Long, syncStatus: String, syncedAtMillis: Long?)

    @Query("DELETE FROM road_damage_records WHERE id = :id")
    suspend fun deleteDamageById(id: Long)

    @Query("SELECT * FROM government_complaints ORDER BY createdAtMillis DESC")
    fun getAllComplaints(): Flow<List<ComplaintEntity>>

    @Query("SELECT * FROM government_complaints WHERE id = :id LIMIT 1")
    suspend fun getComplaintById(id: Long): ComplaintEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertComplaint(complaint: ComplaintEntity): Long

    @Query("SELECT * FROM vehicle_damage_records ORDER BY damageDateMillis DESC")
    fun getAllVehicleDamages(): Flow<List<VehicleDamageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVehicleDamage(item: VehicleDamageEntity): Long

    @Query("SELECT * FROM wallet_transactions ORDER BY timestampMillis DESC")
    fun getAllWalletTransactions(): Flow<List<WalletTransactionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWalletTransaction(tx: WalletTransactionEntity): Long

    @Query("SELECT * FROM road_audit_logs ORDER BY timestampMillis DESC LIMIT 100")
    fun getAuditLogs(): Flow<List<RoadAuditLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuditLog(log: RoadAuditLogEntity): Long
}
