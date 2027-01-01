import SwiftUI

/// Settings → COACH Pro (port of src/screens/Pro.jsx). Shows the
/// subscription when active; otherwise the offer with everything App
/// Review needs on a paywall (guideline 3.1.2): both plans with price and
/// period, the free trial, that it auto-renews, Restore Purchases, Terms
/// and Privacy.
struct ProSectionView: View {
    @Environment(AppState.self) private var appState
    @State private var offers = Subscriptions.enabled ? [] : Subscriptions.plannedOffers(.of(Locale.current.region?.identifier))
    @State private var yearly = true
    @State private var loading = true
    @State private var busy = false
    @State private var msg = ""

    /// The picked plan.
    private var offer: Subscriptions.Offer? { offers.first { $0.yearly == yearly } ?? offers.first }

    static let features = [
        "The AI coach, with nothing to set up",
        "Session plans, check-ins, coach chat, reviews and “Build with coach”",
        "Up to 60 coach requests a day",
        "Everything else in COACH stays free",
    ]

    var body: some View {
        _ = appState.stateTick // Pro status changes arrive from the server
        return VStack(alignment: .leading, spacing: 12) {
            if Cloud.shared.proActive { active } else { pitch }
        }
        .task {
            loading = true
            offers = (try? await Subscriptions.offers()) ?? []
            loading = false
        }
    }

    private var active: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                StatusPill(text: Cloud.shared.proTrial ? "Pro · free trial" : "Pro", color: Theme.green)
                if !Cloud.shared.proStore.isEmpty {
                    Text(Cloud.shared.proStore == "app_store" ? "via App Store" : "via the website").capsLabel(Theme.muted, size: 11)
                }
            }
            Text("The AI coach runs on COACH's server."
                 + (Cloud.shared.proExpires.map { " \(Cloud.shared.proWillRenew ? "Renews" : "Ends") \($0.formatted(date: .long, time: .omitted))." } ?? ""))
                .font(Theme.body(14.5))
            Text("Up to 60 coach requests a day.").font(Theme.meta(12.5)).foregroundStyle(Theme.muted)
            if Cloud.shared.proStore == "app_store" {
                Button("Manage or cancel") { Task { await Subscriptions.manage() } }.buttonStyle(OutlineButtonStyle())
            } else {
                Text("Bought on the website — manage it there (Settings → COACH Pro).").font(Theme.meta(12.5)).foregroundStyle(Theme.muted)
            }
        }
    }

    private var pitch: some View {
        VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: 8) {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 10) { heading }
                    VStack(alignment: .leading, spacing: 6) { heading }
                }
                // side by side; under each other when the text is too wide for that
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 10) { ForEach(offers, content: plan) }.fixedSize(horizontal: false, vertical: true)
                    VStack(spacing: 10) { ForEach(offers, content: plan) }
                }
                .padding(.vertical, 4)
                ForEach(Self.features, id: \.self) { f in
                    Label { Text(f).foregroundStyle(Theme.textBody) } icon: {
                        Image(systemName: "checkmark.circle.fill").foregroundStyle(Theme.green)
                    }
                    .font(Theme.body(14))
                }
            }
            .padding(14)
            .background(LinearGradient(colors: [Theme.amberBg, .clear], startPoint: .topLeading, endPoint: .bottomTrailing))
            .overlay(RoundedRectangle(cornerRadius: Theme.radius).stroke(Theme.amber.opacity(0.35)))
            .clipShape(RoundedRectangle(cornerRadius: Theme.radius))

            if !Subscriptions.enabled {
                Text("Coming soon.").font(Theme.body(14)).foregroundStyle(Theme.amberText)
            } else if let offer {
                Button(busy ? "Opening the App Store…" : offer.trialDays > 0 ? "Start \(offer.trialDays)-day free trial" : "Subscribe for \(offer.pricePerPeriod)") {
                    Task {
                        busy = true
                        msg = ""
                        do {
                            if try await Subscriptions.purchase(offer) {
                                LocalStore.shared.logEvent(type: "pro_purchased", data: ["via": .string("app_store")])
                                msg = "Welcome to COACH Pro!"
                            }
                        } catch {
                            msg = "The purchase didn't go through — you weren't charged."
                        }
                        busy = false
                    }
                }
                .buttonStyle(BigButtonStyle()).disabled(busy)
                Text("\(offer.trialDays > 0 ? "Free for \(offer.trialDays) days, then " : "")\(offer.pricePerPeriod). Renews automatically until you cancel in Settings → Apple ID → Subscriptions, at least 24 hours before the period ends\(offer.trialDays > 0 ? " — cancel during the trial and you won't be charged" : "").")
                    .font(Theme.meta(12)).foregroundStyle(Theme.muted)
            } else if loading {
                ProgressView().tint(Theme.amber)
            } else {
                Text("COACH Pro isn't available right now — try again later.").font(Theme.body(14)).foregroundStyle(Theme.muted)
            }
            if !msg.isEmpty { Text(msg).font(Theme.body(14)).foregroundStyle(Theme.amberText) }
            HStack(spacing: 16) {
                if Subscriptions.enabled {
                    Button("Restore purchases") {
                        Task {
                            busy = true
                            do { try await Subscriptions.restore(); msg = Cloud.shared.proActive ? "Restored — you're on Pro." : "No COACH Pro subscription found for this Apple ID." }
                            catch { msg = "Couldn't reach the App Store — try again." }
                            busy = false
                        }
                    }
                }
                Link("Terms", destination: Subscriptions.termsURL)
                Link("Privacy", destination: Subscriptions.privacyURL)
            }
            .font(Theme.body(13.5)).foregroundStyle(Theme.amberText)
        }
    }

    @ViewBuilder private var heading: some View {
        Text("COACH Pro").font(Theme.head(26, weight: .bold)).textCase(.uppercase)
        if let days = offer?.trialDays, days > 0 { StatusPill(text: "\(days)-day free trial", color: Theme.green, dot: false) }
    }

    private func plan(_ o: Subscriptions.Offer) -> some View {
        let on = o.yearly == offer?.yearly
        return Button { yearly = o.yearly } label: {
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 8) {
                    Text(o.yearly ? "Yearly" : "Monthly").capsLabel()
                    Spacer(minLength: 0)
                    Image(systemName: on ? "largecircle.fill.circle" : "circle")
                        .font(.system(size: 18)).foregroundStyle(on ? Theme.amber : Theme.dim).accessibilityHidden(true)
                }
                Text(o.price).font(Theme.head(28, weight: .bold)).foregroundStyle(on ? Theme.amberText : Theme.text).minimumScaleFactor(0.5)
                Text(o.yearly ? "\(o.perMonth) a month" : "a month").font(Theme.meta(13.5)).foregroundStyle(Theme.muted).minimumScaleFactor(0.7)
                if o.yearly, Subscriptions.saving(offers) > 0 {
                    StatusPill(text: "Save \(Subscriptions.saving(offers))%", color: Theme.amberText, dot: false).padding(.top, 2)
                }
            }
            .lineLimit(1)
            .padding(12)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(on ? Theme.amberBg : .clear, in: RoundedRectangle(cornerRadius: Theme.radiusSm))
            .overlay(RoundedRectangle(cornerRadius: Theme.radiusSm).strokeBorder(on ? Theme.amber : Theme.border, lineWidth: 1.5))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}
