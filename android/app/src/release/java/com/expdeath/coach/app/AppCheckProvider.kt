package com.expdeath.coach.app

import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

/** Store builds: Play Integrity vouches that requests come from COACH as
 *  installed from Google Play. */
internal val appCheckProviderFactory: AppCheckProviderFactory get() = PlayIntegrityAppCheckProviderFactory.getInstance()
