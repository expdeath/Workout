package com.expdeath.coach.account

import android.app.Activity
import android.content.Intent
import android.net.Uri
import com.expdeath.coach.app.CoachApplication
import com.expdeath.coach.sync.Cloud
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.PackageType
import com.revenuecat.purchases.PurchaseParams
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.PurchasesTransactionException
import com.revenuecat.purchases.awaitLogIn
import com.revenuecat.purchases.awaitLogOut
import com.revenuecat.purchases.awaitOfferings
import com.revenuecat.purchases.awaitPurchase
import com.revenuecat.purchases.awaitRestore
import com.revenuecat.purchases.models.Period
import java.util.Locale

/** COACH Pro on Android — Google Play subscriptions through RevenueCat
 *  (the website sells the same entitlement through RevenueCat Web Billing,
 *  the iPhone app through the App Store). RevenueCat knows each customer by
 *  the COACH account id, so a purchase anywhere is the same `pro`
 *  entitlement; the server (functions/index.js) writes
 *  entitlements/{accountId} from it and the AI requests check that — never
 *  this device's say-so. Off until RevenueCat is set up: docs/subscriptions.md. */
object Subscriptions {
    /** RevenueCat public Google API key ("goog_…") — a public key, safe in the app. */
    const val googleAPIKey = ""
    val enabled: Boolean get() = googleAPIKey.isNotEmpty()

    const val termsURL = "https://expdeath.github.io/Workout/terms.html"
    const val privacyURL = "https://expdeath.github.io/Workout/privacy.html"

    /** After sign-in: tie RevenueCat to this COACH account. */
    suspend fun start(accountId: String) {
        if (!enabled) return
        if (Purchases.isConfigured) {
            try { Purchases.sharedInstance.awaitLogIn(accountId) } catch (_: Exception) {}
        } else {
            Purchases.configure(PurchasesConfiguration.Builder(CoachApplication.context, googleAPIKey).appUserID(accountId).build())
        }
    }

    /** Sign out / delete account: forget the customer on this device. */
    suspend fun stop() {
        if (!enabled || !Purchases.isConfigured || Purchases.sharedInstance.isAnonymous) return
        try { Purchases.sharedInstance.awaitLogOut() } catch (_: Exception) {}
    }

    /** One of the two plans: yearly or monthly. */
    data class Offer(
        val yearly: Boolean,
        /** "£59.99" — Google Play's own text once Pro is on sale. */
        val price: String,
        val amount: Double,
        val currency: String,
        /** 0 when this customer can't have a free trial. */
        val trialDays: Int,
        /** What to buy; null until Pro is on sale. */
        val pkg: Package? = null,
    ) {
        /** "£59.99 a year" */
        val pricePerPeriod get() = "$price a ${if (yearly) "year" else "month"}"

        /** A yearly price by the month: "£5", "$3.50", "₹250". */
        fun perMonth(locale: Locale = Locale.getDefault()): String {
            val month = amount / 12
            val unit = if (amount == Math.rint(amount) && month >= 30) 1 else 100 // "46 kr" is close enough, "$4" isn't
            return money(Math.round(month * unit).toDouble() / unit, currency, locale)
        }
    }

    /** Google Play's plans for this customer, yearly first. */
    suspend fun offers(): List<Offer> {
        val current = Purchases.sharedInstance.awaitOfferings().current
        return listOfNotNull(current?.annual, current?.monthly).map(::offer)
    }

    /** What shows until Pro is on sale. */
    fun plannedOffers(r: ProRegion): List<Offer> = listOf(true to r.yearly, false to r.monthly).map { (yearly, amount) ->
        Offer(yearly, money(amount, r.currency), amount, r.currency, trialDays = 7)
    }

    fun offer(pkg: Package): Offer {
        val price = pkg.product.price
        // Play only returns the trial to customers who can still have one
        val trialDays = pkg.product.defaultOption?.freePhase?.billingPeriod?.let { p ->
            p.value * when (p.unit) { Period.Unit.WEEK -> 7; Period.Unit.MONTH -> 30; Period.Unit.YEAR -> 365; else -> 1 }
        } ?: 0
        return Offer(pkg.packageType == PackageType.ANNUAL, price.formatted, price.amountMicros / 1e6, price.currencyCode, trialDays, pkg)
    }

    /** What paying yearly saves over twelve months, in percent. */
    fun saving(offers: List<Offer>): Int {
        val year = offers.firstOrNull { it.yearly } ?: return 0
        val month = offers.firstOrNull { !it.yearly } ?: return 0
        return Math.round((1 - year.amount / (month.amount * 12)) * 100).toInt()
    }

    /** true = bought (the server is then asked to refresh); false = cancelled. */
    suspend fun purchase(activity: Activity, offer: Offer): Boolean {
        try {
            Purchases.sharedInstance.awaitPurchase(PurchaseParams.Builder(activity, offer.pkg ?: return false).build())
        } catch (e: PurchasesTransactionException) {
            if (e.userCancelled) return false
            throw e
        }
        Cloud.refreshPro()
        return true
    }

    /** Finds an existing Play subscription. */
    suspend fun restore() {
        Purchases.sharedInstance.awaitRestore()
        Cloud.refreshPro()
    }

    /** Google Play's subscription center. */
    fun manage(activity: Activity) {
        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(
            "https://play.google.com/store/account/subscriptions?package=${activity.packageName}"
        )))
    }
}
