import Foundation
import StoreKit

/// What COACH Pro will cost in a group of countries. The list is
/// src/pricing/pro-prices.json, one file for the website and both apps,
/// written by scripts/pro-prices.mjs. It only shows until Pro is on sale:
/// from then on the App Store's own prices do (`Subscriptions.offers`).
struct ProRegion: Decodable {
    let currency: String
    let monthly: Double
    let yearly: Double
    let countries: [String]

    /// The first one is for every country that isn't listed.
    static let all = try! JSONDecoder().decode([ProRegion].self, from: Data(contentsOf: Bundle.main.url(forResource: "pro-prices", withExtension: "json")!))

    /// By two-letter country code.
    static func of(_ country: String?) -> ProRegion {
        all.first { $0.countries.contains(country ?? "") } ?? all[0]
    }

    /// The App Store account's country sets the price, whatever region the
    /// phone is set to.
    static func here() async -> ProRegion {
        #if DEBUG
        if let c = ProcessInfo.processInfo.environment["COACH_DEBUG_COUNTRY"] { return of(c) }
        #endif
        guard let store = await Storefront.current?.countryCode else { return of(Locale.current.region?.identifier) }
        return of(Locale(identifier: "en_\(store)").region?.identifier) // "GBR" → "GB"
    }
}

extension Double {
    /// "£59.99", "₹3,000" — whole amounts without decimals.
    func money(_ currency: String, locale: Locale = .current) -> String {
        formatted(.currency(code: currency).precision(.fractionLength(self == rounded() ? 0 : 2)).locale(locale))
    }
}
