package com.expdeath.coach.app

import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/** Debug builds: App Check's debug provider. Its token is printed to
 *  logcat ("DebugAppCheckProvider") — add it in Firebase console → App
 *  Check → Apps → Manage debug tokens, or debug builds are refused once
 *  enforcement is on. */
internal val appCheckProviderFactory: AppCheckProviderFactory get() = DebugAppCheckProviderFactory.getInstance()
