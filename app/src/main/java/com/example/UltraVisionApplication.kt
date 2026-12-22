package com.example

import android.app.Application

class UltraVisionApplication : Application() {

    companion object {
        @Volatile
        var isFirebaseConfigured: Boolean = false
            private set

        @Volatile
        var firebaseConfigError: String? = null
            private set

        fun updateFirebaseStatus(configured: Boolean, error: String? = null) {
            isFirebaseConfigured = configured
            firebaseConfigError = if (configured) null else (error ?: "Firebase App Check unavailable.")
        }
    }
}
