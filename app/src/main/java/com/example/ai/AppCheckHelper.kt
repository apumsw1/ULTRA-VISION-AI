package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"
private const val DEBUG_SECRET_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_SECRET_PREF_KEY = "com.google.firebase.appcheck.debug.debug_secret"

fun configureAppCheck(context: Context, intent: Intent? = null): Boolean {
    return try {
        val firebaseApp = FirebaseApp.getApps(context).firstOrNull()
            ?: FirebaseApp.initializeApp(context)
            ?: throw IllegalStateException(
                "Firebase initialization failed. Check google-services.json."
            )

        if (BuildConfig.DEBUG) {
            val tokenFromIntent = intent?.getStringExtra(DEBUG_SECRET_EXTRA)?.trim().orEmpty()
            val tokenFromBuildConfig = runCatching {
                val field = BuildConfig::class.java.getField(DEBUG_SECRET_EXTRA)
                (field.get(null) as? String)?.trim().orEmpty()
            }.getOrDefault("")

            val debugToken = tokenFromIntent.ifBlank { tokenFromBuildConfig }
            if (debugToken.isNotBlank()) {
                val persistenceKey = firebaseApp.persistenceKey
                val prefsName = "com.google.firebase.appcheck.debug.store.$persistenceKey"
                val committed = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                    .edit()
                    .putString(DEBUG_SECRET_PREF_KEY, debugToken)
                    .commit()
                Log.i(TAG, "Debug App Check secret stored synchronously (committed=$committed).")
            }

            FirebaseAppCheck.getInstance(firebaseApp)
                .installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
            Log.i(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val keyId = context.resources.getIdentifier(
                "recaptcha_site_key",
                "string",
                context.packageName
            )
            check(keyId != 0) { "recaptcha_site_key is missing." }
            val siteKey = context.getString(keyId).trim()
            check(siteKey.isNotEmpty()) { "reCAPTCHA Enterprise key is empty." }

            FirebaseAppCheck.getInstance(firebaseApp)
                .installAppCheckProviderFactory(RecaptchaAppCheckProviderFactory.getInstance(siteKey))
            Log.i(TAG, "RecaptchaAppCheckProviderFactory installed.")
        }

        true
    } catch (e: Exception) {
        Log.e(TAG, "App Check initialization failed", e)
        false
    }
}
