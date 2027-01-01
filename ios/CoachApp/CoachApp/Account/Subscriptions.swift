import Foundation
import RevenueCat

/// COACH Pro on iPhone — App Store subscriptions through RevenueCat
/// (the website sells the same entitlement through RevenueCat Web Billing).
/// RevenueCat knows each customer by the COACH account id, so a purchase
/// here and one on the web are the same `pro` entitlement; the server
/// (functions/index.js) writes entitlements/{accountId} from it and the
/// AI requests check that — never this device's say-so.
/// Off until RevenueCat is set up: docs/subscriptions.md.
enum Subscriptions {
    /// RevenueCat public Apple API key ("appl_…") — a public key, safe in the app.
    static let appleAPIKey = ""
    static var enabled: Bool { !appleAPIKey.isEmpty }

    static let termsURL = URL(string: "https://expdeath.github.io/Workout/terms.html")!
    static let privacyURL = URL(string: "https://expdeath.github.io/Workout/privacy.html")!

    /// After sign-in: tie RevenueCat to this COACH account.
    static func start(accountId: String) async {
        guard enabled else { return }
        if Purchases.isConfigured {
            _ = try? await Purchases.shared.logIn(accountId)
        } else {
            Purchases.configure(withAPIKey: appleAPIKey, appUserID: accountId)
        }
    }

    /// Sign out / delete account: forget the customer on this device.
    static func stop() async {
        guard enabled, Purchases.isConfigured, !Purchases.shared.isAnonymous else { return }
        _ = try? await Purchases.shared.logOut()
    }

    /// One of the two plans: yearly or monthly.
    struct Offer: Identifiable {
        let yearly: Bool
        /// "£59.99" — the App Store's own text once Pro is on sale.
        let price: String
        let amount: Double
        let currency: String
        /// How the store writes prices.
        var locale = Locale.current
        /// 0 when this customer can't have a free trial.
        let trialDays: Int
        /// What to buy; nil until Pro is on sale.
        var package: Package?

        var id: Bool { yearly }
        /// "£59.99 a year"
        var pricePerPeriod: String { "\(price) a \(yearly ? "year" : "month")" }
        /// A yearly price by the month: "£5", "$3.50", "₹250".
        var perMonth: String {
            let month = amount / 12
            let unit: Double = amount == amount.rounded() && month >= 30 ? 1 : 100 // "46 kr" is close enough, "$4" isn't
            return ((month * unit).rounded() / unit).money(currency, locale: locale)
        }
    }

    /// The plans for this customer, yearly first: the App Store's, or until
    /// Pro is on sale the ones planned for their country.
    static func offers() async throws -> [Offer] {
        guard enabled else { return plannedOffers(await ProRegion.here()) }
        let current = try await Purchases.shared.offerings().current
        var offers: [Offer] = []
        for case let package? in [current?.annual, current?.monthly] {
            let trial = await Purchases.shared.checkTrialOrIntroDiscountEligibility(product: package.storeProduct)
            offers.append(offer(package, canTry: trial != .ineligible))
        }
        return offers
    }

    static func plannedOffers(_ r: ProRegion) -> [Offer] {
        [(true, r.yearly), (false, r.monthly)].map { yearly, amount in
            Offer(yearly: yearly, price: amount.money(r.currency), amount: amount, currency: r.currency, trialDays: 7)
        }
    }

    static func offer(_ package: Package, canTry: Bool) -> Offer {
        let product = package.storeProduct
        var trialDays = 0
        if canTry, let intro = product.introductoryDiscount, intro.paymentMode == .freeTrial {
            let p = intro.subscriptionPeriod
            trialDays = p.value * (p.unit == .day ? 1 : p.unit == .week ? 7 : p.unit == .month ? 30 : 365)
        }
        return Offer(
            yearly: package.packageType == .annual, price: product.localizedPriceString,
            amount: NSDecimalNumber(decimal: product.price).doubleValue, currency: product.currencyCode ?? "USD",
            locale: product.priceFormatter?.locale ?? .current, trialDays: trialDays, package: package
        )
    }

    /// What paying yearly saves over twelve months, in percent.
    static func saving(_ offers: [Offer]) -> Int {
        guard let year = offers.first(where: \.yearly), let month = offers.first(where: { !$0.yearly }) else { return 0 }
        return Int(((1 - year.amount / (month.amount * 12)) * 100).rounded())
    }

    /// true = bought (the server is then asked to refresh); false = cancelled.
    static func purchase(_ offer: Offer) async throws -> Bool {
        guard let package = offer.package else { return false }
        let result = try await Purchases.shared.purchase(package: package)
        if result.userCancelled { return false }
        await Cloud.shared.refreshPro()
        return true
    }

    /// Apple requires a Restore button: finds an existing App Store subscription.
    static func restore() async throws {
        _ = try await Purchases.shared.restorePurchases()
        await Cloud.shared.refreshPro()
    }

    @MainActor
    static func manage() async {
        try? await Purchases.shared.showManageSubscriptions()
    }
}
