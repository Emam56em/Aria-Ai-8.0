package com.example

import android.app.Application
import com.example.firebase.FirebaseDiagnostics
import com.google.firebase.FirebaseApp

class AriaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Ensure FirebaseApp is initialized before any activity starts.
        // App Check remains in MainActivity.onCreate() so launch Intent extras are preserved.
        if (FirebaseApp.getApps(this).isEmpty()) {
            FirebaseApp.initializeApp(this)
        }
        FirebaseDiagnostics.initializeDefaultApp(this)
    }
}
