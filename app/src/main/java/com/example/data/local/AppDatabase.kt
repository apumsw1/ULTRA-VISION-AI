package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ScanRecord::class,
        EvidenceEntity::class,
        ReportEntity::class,
        EnrolledFaceEntity::class,
        RoadTripEntity::class,
        RoadDamageEntity::class,
        ComplaintEntity::class,
        VehicleDamageEntity::class,
        WalletTransactionEntity::class,
        RoadAuditLogEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun scanDao(): ScanDao
    abstract fun evidenceDao(): EvidenceDao
    abstract fun reportDao(): ReportDao
    abstract fun enrolledFaceDao(): EnrolledFaceDao
    abstract fun roadInspectionDao(): RoadInspectionDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS evidence_items (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        categoryName TEXT NOT NULL,
                        filePath TEXT NOT NULL,
                        thumbnailPath TEXT NOT NULL,
                        mimeType TEXT NOT NULL,
                        summary TEXT NOT NULL,
                        reportDetails TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        cloudSyncStatus TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS vision_reports (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        categoryName TEXT NOT NULL,
                        title TEXT NOT NULL,
                        summary TEXT NOT NULL,
                        detailsBody TEXT NOT NULL,
                        sourceReferences TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE evidence_items ADD COLUMN originalFilePath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE evidence_items ADD COLUMN detectedObjectsSummary TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE evidence_items ADD COLUMN objectCountsJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE evidence_items ADD COLUMN confidenceSummary TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE evidence_items ADD COLUMN providerName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE evidence_items ADD COLUMN modelName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE evidence_items ADD COLUMN processingMode TEXT NOT NULL DEFAULT ''")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS enrolled_faces (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        displayName TEXT NOT NULL,
                        landmarkSignatureJson TEXT NOT NULL,
                        thumbnailPath TEXT NOT NULL DEFAULT '',
                        createdAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS road_trips (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        tripId TEXT NOT NULL,
                        title TEXT NOT NULL,
                        startedAtMillis INTEGER NOT NULL,
                        endedAtMillis INTEGER,
                        distanceKm REAL NOT NULL,
                        routePointsJson TEXT NOT NULL,
                        majorDamageCount INTEGER NOT NULL,
                        minorDamageCount INTEGER NOT NULL,
                        totalEstimatedCost REAL NOT NULL,
                        currencySymbol TEXT NOT NULL,
                        pdfReportPath TEXT NOT NULL,
                        status TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS road_damage_records (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        detectionId TEXT NOT NULL,
                        tripId TEXT NOT NULL,
                        damageType TEXT NOT NULL,
                        damageGroup TEXT NOT NULL,
                        damageLabel TEXT NOT NULL,
                        severity TEXT NOT NULL,
                        isMajorDamage INTEGER NOT NULL,
                        confidence REAL NOT NULL,
                        latitude REAL NOT NULL,
                        longitude REAL NOT NULL,
                        gpsAccuracyMeters REAL NOT NULL,
                        locationTimestampMillis INTEGER NOT NULL,
                        detectedAtMillis INTEGER NOT NULL,
                        roadName TEXT NOT NULL,
                        cityRegion TEXT NOT NULL,
                        country TEXT NOT NULL,
                        countryCode TEXT NOT NULL,
                        description TEXT NOT NULL,
                        estimatedDimensionsNote TEXT NOT NULL,
                        safetyRiskNote TEXT NOT NULL,
                        originalImagePath TEXT NOT NULL,
                        annotatedImagePath TEXT NOT NULL,
                        videoClipPath TEXT NOT NULL,
                        estimatedAreaSqM REAL NOT NULL,
                        estimatedDepthM REAL NOT NULL,
                        estimatedVolumeCuM REAL NOT NULL,
                        asphaltKg REAL NOT NULL,
                        bitumenKg REAL NOT NULL,
                        aggregateCuM REAL NOT NULL,
                        materialCost REAL NOT NULL,
                        labourCost REAL NOT NULL,
                        machineryCost REAL NOT NULL,
                        transportCost REAL NOT NULL,
                        estimatedCost REAL NOT NULL,
                        currencyCode TEXT NOT NULL,
                        currencySymbol TEXT NOT NULL,
                        costBenchmarkSource TEXT NOT NULL,
                        verificationStatus TEXT NOT NULL,
                        syncStatus TEXT NOT NULL,
                        syncedAtMillis INTEGER,
                        authorityName TEXT NOT NULL,
                        authorityLevel TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_road_damage_records_latitude_longitude ON road_damage_records(latitude, longitude)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_road_damage_records_tripId ON road_damage_records(tripId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_road_damage_records_syncStatus ON road_damage_records(syncStatus)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS government_complaints (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        complaintRef TEXT NOT NULL,
                        tripId TEXT NOT NULL,
                        departmentName TEXT NOT NULL,
                        portalUrl TEXT NOT NULL,
                        officialEmail TEXT NOT NULL,
                        apiEndpoint TEXT NOT NULL,
                        isOwnershipVerified INTEGER NOT NULL,
                        subject TEXT NOT NULL,
                        bodyText TEXT NOT NULL,
                        gpsSummary TEXT NOT NULL,
                        estimatedRepairCost REAL NOT NULL,
                        currencySymbol TEXT NOT NULL,
                        attachmentPathsJson TEXT NOT NULL,
                        pdfReportPath TEXT NOT NULL,
                        status TEXT NOT NULL,
                        statusHistoryJson TEXT NOT NULL,
                        officialResponse TEXT NOT NULL,
                        retryCount INTEGER NOT NULL,
                        lastError TEXT NOT NULL,
                        submittedAtMillis INTEGER,
                        updatedAtMillis INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS vehicle_damage_records (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        registrationNumber TEXT NOT NULL,
                        damageDateMillis INTEGER NOT NULL,
                        latitude REAL,
                        longitude REAL,
                        tyreDamage TEXT NOT NULL,
                        rimDamage TEXT NOT NULL,
                        suspensionDamage TEXT NOT NULL,
                        otherDamageNotes TEXT NOT NULL,
                        photoPathsJson TEXT NOT NULL,
                        invoicePath TEXT NOT NULL,
                        estimatedClaimAmount REAL NOT NULL,
                        currencySymbol TEXT NOT NULL,
                        claimStatus TEXT NOT NULL,
                        approvedAmount REAL NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS wallet_transactions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        txRef TEXT NOT NULL,
                        category TEXT NOT NULL,
                        description TEXT NOT NULL,
                        amount REAL NOT NULL,
                        currencySymbol TEXT NOT NULL,
                        isVerifiedReceived INTEGER NOT NULL,
                        paymentReference TEXT NOT NULL,
                        timestampMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS road_audit_logs (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        action TEXT NOT NULL,
                        outcome TEXT NOT NULL,
                        details TEXT NOT NULL,
                        timestampMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "ultra_vision_db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
