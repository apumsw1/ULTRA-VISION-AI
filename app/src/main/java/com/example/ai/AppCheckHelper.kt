package com.example.ai

import android.content.Context
import android.util.Log
import android.widget.Toast
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

fun configureAppCheck(context: Context): Boolean {
    return try {
        val firebaseApp = FirebaseApp.getApps(context).firstOrNull()
            ?: FirebaseApp.initializeApp(context)
            ?: throw IllegalStateException(
                "Firebase initialization failed. Check google-services.json."
            )

        val appCheck = FirebaseAppCheck.getInstance(firebaseApp)

        if (BuildConfig.DEBUG) {
            appCheck.installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )

            Log.i(
                TAG,
                "Debug App Check provider installed. " +
                    "Check device Logcat for the Firebase debug secret."
            )

            Toast.makeText(
                context,
                "Debug App Check enabled. Check Logcat for debug token.",
                Toast.LENGTH_LONG
            ).show()

        } else {
            val keyId = context.resources.getIdentifier(
                "recaptcha_site_key",
                "string",
                context.packageName
            )

            check(keyId != 0) {
                "recaptcha_site_key is missing."
            }

            val siteKey = context.getString(keyId).trim()

            check(siteKey.isNotEmpty()) {
                "reCAPTCHA Enterprise key is empty."
            }

            appCheck.installAppCheckProviderFactory(
                RecaptchaAppCheckProviderFactory.getInstance(siteKey)
            )

            Log.i(TAG, "reCAPTCHA Enterprise provider installed.")
        }

        true

    } catch (e: Exception) {
        Log.e(TAG, "App Check initialization failed", e)
        false
    }
}
