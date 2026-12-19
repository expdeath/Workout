package com.expdeath.coach.app

import com.google.firebase.Firebase
import com.google.firebase.appcheck.appCheck
import com.google.firebase.crashlytics.crashlytics

/** Crash reports and App Check — set up right after Firebase (Cloud.configure). */
object Diagnostics {
    fun start() {
        try { Firebase.appCheck.installAppCheckProviderFactory(appCheckProviderFactory) } catch (_: Exception) {}
    }

    /** Anonymous crash reports (no name, email or account id attached).
     *  On unless the person turns them off in Settings → Privacy; Crashlytics
     *  keeps the choice on this device across launches. */
    var crashReports: Boolean
        get() = try { Firebase.crashlytics.isCrashlyticsCollectionEnabled } catch (_: Exception) { false }
        set(on) { try { Firebase.crashlytics.isCrashlyticsCollectionEnabled = on } catch (_: Exception) {} }
}
