package com.example

import android.app.Application
import com.example.firebase.FirebaseDiagnostics
import com.example.firebase.configureAppCheck
import com.google.firebase.FirebaseApp

class AriaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Initialize Firebase, then install App Check before any Firebase product SDK is used.
        if (FirebaseApp.getApps(this).none { it.name == FirebaseApp.DEFAULT_APP_NAME }) {
            FirebaseApp.initializeApp(this)
        }
        configureAppCheck(this)
        FirebaseDiagnostics.initializeDefaultApp(this)
    }
}
