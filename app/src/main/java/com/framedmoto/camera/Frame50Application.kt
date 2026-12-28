package com.framedmoto.camera

import android.app.Application
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

/**
 * Installs Firebase App Check whenever google-services.json is configured.
 * Debug builds use DebugAppCheckProviderFactory (prints token in Logcat for Firebase Console);
 * release builds use PlayIntegrityAppCheckProviderFactory.
 * Safely no-ops when Firebase is not yet configured so offline features always work.
 */
class Frame50Application : Application() {

    override fun onCreate() {
        super.onCreate()
        runCatching {
            val app = FirebaseApp.initializeApp(this) ?: FirebaseApp.getApps(this).firstOrNull()
            if (app != null) {
                val appCheck = FirebaseAppCheck.getInstance(app)
                val factory = if (BuildConfig.DEBUG) {
                    DebugAppCheckProviderFactory.getInstance()
                } else {
                    PlayIntegrityAppCheckProviderFactory.getInstance()
                }
                appCheck.installAppCheckProviderFactory(factory)
            }
        }.onFailure { err ->
            Log.w("Frame50App", "Firebase App Check skipped: ${err.message}")
        }
    }
}
