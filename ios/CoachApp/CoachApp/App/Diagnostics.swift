import FirebaseAppCheck
import FirebaseCore
import FirebaseCrashlytics

/// Crash reports and App Check — Cloud.configure() calls
/// `beforeFirebase()` right before FirebaseApp.configure().
enum Diagnostics {
    static func beforeFirebase() {
        #if DEBUG
        // prints a debug token to the Xcode console ("App Check debug
        // token") — add it in Firebase console → App Check → Apps →
        // Manage debug tokens, or debug builds are refused once enforced
        AppCheck.setAppCheckProviderFactory(AppCheckDebugProviderFactory())
        #else
        AppCheck.setAppCheckProviderFactory(AttestProviderFactory())
        #endif
    }

    /// Leaves a breadcrumb in the next crash report: which screen or sheet
    /// was opened — "where in the app it failed" (privacy page). Names of
    /// screens only, never anything from the account.
    static func note(_ what: String) {
        if crashReports { Crashlytics.crashlytics().log(what) }
    }

    /// Anonymous crash reports (no name, email or account id attached).
    /// On unless the person turns them off in Settings → Privacy;
    /// Crashlytics keeps the choice on this device across launches.
    static var crashReports: Bool {
        get { FirebaseApp.app() != nil && Crashlytics.crashlytics().isCrashlyticsCollectionEnabled() }
        set { if FirebaseApp.app() != nil { Crashlytics.crashlytics().setCrashlyticsCollectionEnabled(newValue) } }
    }
}

/// App Attest — the device vouches that requests come from this app as
/// installed from the App Store. Needs the paid developer program's App
/// Attest entitlement (project.yml); until then App Check stays unenforced.
private final class AttestProviderFactory: NSObject, AppCheckProviderFactory {
    func createProvider(with app: FirebaseApp) -> AppCheckProvider? {
        AppAttestProvider(app: app)
    }
}
