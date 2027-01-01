package com.expdeath.coach

import com.expdeath.coach.account.ProRegion
import com.expdeath.coach.account.Subscriptions
import com.expdeath.coach.account.money
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.PackageType
import com.revenuecat.purchases.PresentedOfferingContext
import com.revenuecat.purchases.models.Period
import com.revenuecat.purchases.models.Price
import com.revenuecat.purchases.models.PricingPhase
import com.revenuecat.purchases.models.RecurrenceMode
import com.revenuecat.purchases.models.TestStoreProduct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/** Port of ProPricesTests.swift — COACH Pro's two plans: the planned price
 *  for a country until Pro is on sale, and Google Play's own once it is. */
class ProPricesTest {
    private val regions = ProRegion.parse(File("../../src/pricing/pro-prices.json").readText())
    private fun of(country: String) = ProRegion.of(country, regions)

    @Test fun `a price for every country`() {
        for ((country, currency) in listOf("US" to "USD", "GB" to "GBP")) {
            val r = of(country)
            assertEquals(country, listOf(9.99, 59.99), listOf(r.monthly, r.yearly))
            assertEquals(currency, r.currency)
        }
        assertEquals(listOf("EUR", "INR", "BRL", "USD"), listOf("DE", "IN", "BR", "BD").map { of(it).currency })
        assertTrue("cheaper where incomes are lower", of("BD").yearly < of("US").yearly)
        for (unknown in listOf("", "XX")) assertEquals(of("US"), of(unknown))
    }

    @Test fun `planned offers`() {
        val offers = Subscriptions.plannedOffers(ProRegion("GBP", 9.99, 59.99))
        assertEquals("yearly first", listOf(true, false), offers.map { it.yearly })
        assertEquals(listOf("£59.99 a year", "£9.99 a month"), offers.map { it.pricePerPeriod })
        assertEquals("£5", offers[0].perMonth())
        assertEquals(50, Subscriptions.saving(offers))
        assertEquals("nothing to compare with", 0, Subscriptions.saving(offers.drop(1)))
        assertEquals(listOf(7, 7), offers.map { it.trialDays })
    }

    @Test fun `money`() {
        assertEquals("£59.99", money(59.99, "GBP", Locale.UK))
        assertEquals("R$32.90", money(32.9, "BRL", Locale.US))
        assertEquals("IDR\u00A0570,000", money(570000.0, "IDR", Locale.US))
        val india = Locale.forLanguageTag("en-IN")
        assertEquals("₹3,000", money(3000.0, "INR", india))
        fun perMonth(year: Double, currency: String, locale: Locale) = Subscriptions.Offer(true, "", year, currency, 0).perMonth(locale)
        assertEquals("₹250", perMonth(3000.0, "INR", india))
        assertEquals("€5.83", perMonth(69.99, "EUR", Locale.forLanguageTag("en-IE")))
        assertEquals("$3.50", perMonth(42.0, "USD", Locale.US))
        assertEquals("$12.50", perMonth(150.0, "AUD", Locale.forLanguageTag("en-AU")))
        assertEquals("DKK\u00A046", perMonth(549.0, "DKK", Locale.US))
    }

    @Test fun `on sale the store's own price shows`() {
        fun offer(type: PackageType, text: String, micros: Long, trial: PricingPhase?) = Subscriptions.offer(Package(
            type.name, type,
            TestStoreProduct("coach_pro", "COACH Pro", "COACH Pro", "", Price(text, micros, "SEK"), Period(1, if (type == PackageType.ANNUAL) Period.Unit.YEAR else Period.Unit.MONTH, ""), trial),
            PresentedOfferingContext("default"),
        ))
        val year = offer(PackageType.ANNUAL, "799,00 kr", 799_000_000, PricingPhase(Period(1, Period.Unit.WEEK, "P1W"), RecurrenceMode.NON_RECURRING, 1, Price("0 kr", 0, "SEK")))
        val month = offer(PackageType.MONTHLY, "139,00 kr", 139_000_000, null)
        assertEquals("799,00 kr a year", year.pricePerPeriod)
        assertEquals("139,00 kr a month", month.pricePerPeriod)
        assertEquals("a week", 7, year.trialDays)
        assertEquals("no second free trial", 0, month.trialDays)
        assertEquals(52, Subscriptions.saving(listOf(year, month)))
        assertNotNull(year.pkg)
    }
}
