package com.example.data.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.local.ImageStorageHelper
import com.example.data.local.ScanDao
import com.example.data.local.ScanRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.visionPrefsDataStore by preferencesDataStore(name = "ultra_vision_prefs")

data class VisionPreferences(
    val showReticleGrid: Boolean = true,
    val autoSaveVault: Boolean = true
)

class ScanRepository(
    private val context: Context,
    private val scanDao: ScanDao
) {
    private object PrefKeys {
        val SHOW_RETICLE_GRID = booleanPreferencesKey("show_reticle_grid")
        val AUTO_SAVE_VAULT = booleanPreferencesKey("auto_save_vault")
    }

    val allScans: Flow<List<ScanRecord>> = scanDao.getAllScans()

    val preferences: Flow<VisionPreferences> = context.visionPrefsDataStore.data.map { prefs ->
        VisionPreferences(
            showReticleGrid = prefs[PrefKeys.SHOW_RETICLE_GRID] ?: true,
            autoSaveVault = prefs[PrefKeys.AUTO_SAVE_VAULT] ?: true
        )
    }

    fun observeScan(id: Long): Flow<ScanRecord?> = scanDao.getScanById(id)

    suspend fun saveScan(record: ScanRecord): Long = scanDao.insertScan(record)

    suspend fun toggleStarred(id: Long, currentlyStarred: Boolean) {
        scanDao.updateStarred(id, !currentlyStarred)
    }

    suspend fun deleteScan(record: ScanRecord) {
        ImageStorageHelper.deleteImageFile(record.imagePath)
        scanDao.deleteScanById(record.id)
    }

    suspend fun setShowReticleGrid(enabled: Boolean) {
        context.visionPrefsDataStore.edit { it[PrefKeys.SHOW_RETICLE_GRID] = enabled }
    }

    suspend fun setAutoSaveVault(enabled: Boolean) {
        context.visionPrefsDataStore.edit { it[PrefKeys.AUTO_SAVE_VAULT] = enabled }
    }
}
