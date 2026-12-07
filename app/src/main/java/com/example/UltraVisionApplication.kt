package com.example

import android.app.Application
import android.util.Log
import com.google.firebase.FirebaseApp

private const val TAG = "UltraVisionApp"

class UltraVisionApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        ensureFirebaseInitialized()
    }

    fun ensureFirebaseInitialized(): Boolean {
        return try {
            val apps = FirebaseApp.getApps(this)
            if (apps.isEmpty()) {
                val app = FirebaseApp.initializeApp(this)
                isFirebaseConfigured = app != null
                if (app == null) {
                    firebaseConfigError = "Firebase configuration (google-services.json) is missing or invalid for ${packageName}."
                    Log.e(TAG, firebaseConfigError!!)
                } else {
                    firebaseConfigError = null
                    Log.d(TAG, "FirebaseApp initialized once in UltraVisionApplication.")
                }
            } else {
                isFirebaseConfigured = true
                firebaseConfigError = null
            }
            isFirebaseConfigured
        } catch (e: Exception) {
            isFirebaseConfigured = false
            firebaseConfigError = e.localizedMessage ?: "Failed to initialize FirebaseApp."
            Log.e(TAG, "Firebase initialization error", e)
            false
        }
    }

    companion object {
        @Volatile
        var isFirebaseConfigured: Boolean = false
            private set

        @Volatile
        var firebaseConfigError: String? = null
            private set
    }
}
