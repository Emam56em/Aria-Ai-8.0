package com.example

import android.app.Application
import com.example.firebase.FirebaseDiagnostics

class AriaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Explicitly verify/initialize the Default FirebaseApp at process startup.
        // App Check remains in MainActivity.onCreate() so launch Intent extras are preserved.
        FirebaseDiagnostics.initializeDefaultApp(this)
    }
}
