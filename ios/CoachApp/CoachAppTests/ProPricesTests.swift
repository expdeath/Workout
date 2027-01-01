import RevenueCat
import XCTest
@testable import CoachApp

/// COACH Pro's two plans: the planned price for a country until Pro is on
/// sale, and the App Store's own once it is.
@MainActor
final class ProPricesTests: XCTestCase {
    func testAPriceForEveryCountry() {
        for (country, currency) in [("US", "USD"), ("GB", "GBP")] {
            let r = ProRegion.of(country)
            XCTAssertEqual([r.monthly, r.yearly], [9.99, 59.99], country)
            XCTAssertEqual(r.currency, currency)
        }
        XCTAssertEqual(["DE", "IN", "BR", "BD"].map { ProRegion.of($0).currency }, ["EUR", "INR", "BRL", "USD"])
        XCTAssertLessThan(ProRegion.of("BD").yearly, ProRegion.of("US").yearly, "cheaper where incomes are lower")
        for unknown in [nil, "", "XX"] { XCTAssertEqual(ProRegion.of(unknown).yearly, ProRegion.of("US").yearly) }
    }

    func testPlannedOffers() {
        let offers = Subscriptions.plannedOffers(.init(currency: "GBP", monthly: 9.99, yearly: 59.99, countries: []))
        XCTAssertEqual(offers.map(\.yearly), [true, false], "yearly first")
        XCTAssertEqual(offers.map(\.pricePerPeriod), ["£59.99 a year", "£9.99 a month"])
        XCTAssertEqual(offers[0].perMonth, "£5")
        XCTAssertEqual(Subscriptions.saving(offers), 50)
        XCTAssertEqual(Subscriptions.saving([offers[1]]), 0, "nothing to compare with")
        XCTAssertEqual(offers.map(\.trialDays), [7, 7])
    }

    func testMoney() {
        XCTAssertEqual(59.99.money("GBP", locale: Locale(identifier: "en_GB")), "£59.99")
        XCTAssertEqual(32.9.money("BRL", locale: Locale(identifier: "en_US")), "R$32.90")
        XCTAssertEqual(3000.0.money("INR", locale: Locale(identifier: "en_IN")), "₹3,000")
        func perMonth(_ year: Double, _ currency: String, _ locale: String) -> String {
            Subscriptions.Offer(yearly: true, price: "", amount: year, currency: currency, locale: Locale(identifier: locale), trialDays: 0).perMonth
        }
        XCTAssertEqual(perMonth(3000, "INR", "en_IN"), "₹250")
        XCTAssertEqual(perMonth(69.99, "EUR", "en_IE"), "€5.83")
        XCTAssertEqual(perMonth(42, "USD", "en_US"), "$3.50")
        XCTAssertEqual(perMonth(150, "AUD", "en_AU"), "$12.50")
        XCTAssertEqual(perMonth(549, "DKK", "en_US"), "DKK\u{a0}46")
    }

    func testOnSaleTheStoresOwnPriceShows() {
        let sweden = Locale(identifier: "sv_SE")
        func package(_ type: PackageType, _ price: Decimal, _ text: String) -> Package {
            let product = TestStoreProduct(
                localizedTitle: "COACH Pro", price: price, currencyCode: "SEK", localizedPriceString: text, productIdentifier: "coach_pro",
                productType: .autoRenewableSubscription, localizedDescription: "", subscriptionPeriod: .init(value: 1, unit: type == .annual ? .year : .month),
                introductoryDiscount: .init(identifier: "trial", price: 0, localizedPriceString: "0 kr", paymentMode: .freeTrial, subscriptionPeriod: .init(value: 1, unit: .week), numberOfPeriods: 1, type: .introductory),
                locale: sweden
            )
            return Package(identifier: type == .annual ? "$rc_annual" : "$rc_monthly", packageType: type, storeProduct: product.toStoreProduct(), offeringIdentifier: "default", webCheckoutUrl: nil)
        }
        let year = Subscriptions.offer(package(.annual, 799, "799,00 kr"), canTry: true), month = Subscriptions.offer(package(.monthly, 139, "139,00 kr"), canTry: false)
        XCTAssertEqual(year.pricePerPeriod, "799,00 kr a year")
        XCTAssertEqual(month.pricePerPeriod, "139,00 kr a month")
        XCTAssertEqual(year.trialDays, 7, "a week")
        XCTAssertEqual(month.trialDays, 0, "no second free trial")
        XCTAssertEqual(Subscriptions.saving([year, month]), 52)
        XCTAssertNotNil(year.package)
    }
}
