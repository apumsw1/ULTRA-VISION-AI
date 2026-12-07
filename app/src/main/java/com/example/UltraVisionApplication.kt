package com.example

import android.app.Application
import android.util.Log
import com.example.ai.configureAppCheck

private const val TAG = "UltraVisionApp"

class UltraVisionApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        ensureFirebaseInitialized()
    }

    fun ensureFirebaseInitialized(): Boolean {
        return try {
            val success = configureAppCheck(this)

            isFirebaseConfigured = success

            if (success) {
                firebaseConfigError = null
                Log.i(TAG, "Firebase and App Check initialized successfully.")
            } else {
                firebaseConfigError =
                    "Firebase App Check initialization failed. Check Logcat."
                Log.e(TAG, firebaseConfigError!!)
            }

            success
        } catch (e: Exception) {
            isFirebaseConfigured = false
            firebaseConfigError =
                e.localizedMessage ?: "Firebase initialization failed."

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
