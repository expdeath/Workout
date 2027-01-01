package com.expdeath.coach.account

import android.telephony.TelephonyManager
import com.expdeath.coach.app.CoachApplication
import com.expdeath.coach.models.JSONValue
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/** What COACH Pro will cost in a group of countries. The list is
 *  src/pricing/pro-prices.json, one file for the website and both apps,
 *  written by scripts/pro-prices.mjs. It only shows until Pro is on sale:
 *  from then on Google Play's own prices do ([Subscriptions.offers]). */
data class ProRegion(val currency: String, val monthly: Double, val yearly: Double, val countries: List<String> = emptyList()) {
    companion object {
        /** DebugSeed: show another country's price. */
        var debugCountry: String? = null

        private val all by lazy { parse(CoachApplication.context.assets.open("pro-prices.json").bufferedReader().use { it.readText() }) }

        /** The first region is for every country that isn't listed. */
        fun parse(json: String): List<ProRegion> = JSONValue.parse(json)!!.array!!.map { r ->
            val o = r.obj!!
            ProRegion(o["currency"]!!.string!!, o["monthly"]!!.number!!, o["yearly"]!!.number!!, o["countries"]!!.array!!.map { it.string!! })
        }

        /** By two-letter country code. */
        fun of(country: String, regions: List<ProRegion> = all): ProRegion = regions.firstOrNull { country in it.countries } ?: regions[0]

        /** The SIM's country, else the network's, else the phone's region. */
        fun here(): ProRegion {
            val phone = CoachApplication.context.getSystemService(TelephonyManager::class.java)
            val country = listOf(debugCountry, phone?.simCountryIso, phone?.networkCountryIso, Locale.getDefault().country).firstOrNull { !it.isNullOrEmpty() }
            return of(country.orEmpty().uppercase(Locale.ROOT))
        }
    }
}

/** "£59.99", "₹3,000" — whole amounts without decimals. */
fun money(amount: Double, currency: String, locale: Locale = Locale.getDefault()): String {
    val digits = if (amount == Math.rint(amount)) 0 else 2
    return NumberFormat.getCurrencyInstance(locale).apply {
        this.currency = Currency.getInstance(currency)
        minimumFractionDigits = digits
        maximumFractionDigits = digits
    }.format(amount).replace(Regex("(?<=\\p{L})(?=\\d)"), "\u00A0") // Android writes "IDR409,000"
}
