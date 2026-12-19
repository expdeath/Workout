import SwiftUI

/// Shown when someone without COACH Pro or a key of their own reaches
/// for the AI coach (generating a session, the chat, "Build with coach"):
/// the Pro offer, and underneath it the free alternative — your own key.
struct ProSheet: View {
    var body: some View {
        CoachSheet(title: "AI Coach", detents: [.large]) {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    Text("Planning sessions, the coach chat and reviews run on the AI coach. Saved workouts and everything you log stay free.")
                        .font(Theme.body(14.5)).foregroundStyle(Theme.muted)
                    ProSectionView()
                    if Cloud.shared.canSetGeminiKey && !Cloud.shared.proActive {
                        DisclosureGroup {
                            OwnKeyForm().padding(.top, 8)
                        } label: {
                            Text("Or use your own Gemini key — free").font(Theme.body(14.5, weight: .medium))
                        }
                        .tint(Theme.amberText)
                    }
                }
                .padding(.horizontal, 20).padding(.top, 8).padding(.bottom, 24)
            }
        }
    }
}

/// The bring-your-own-key form (free; Settings → AI Coach → Advanced, and
/// the bottom of ProSheet). Self-serve accounts set their own key; the
/// admin sets the one invited accounts share.
struct OwnKeyForm: View {
    @State private var key = Cloud.shared.geminiKey
    @State private var show = false
    @State private var saved = false

    private var selfServe: Bool { Account.current()?.selfServe == true }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            QLabel(text: selfServe ? "Your Gemini API key" : "Gemini API key (shared)")
            HStack {
                Group {
                    if show { TextField("", text: $key, prompt: Text("AIzaSy…").foregroundStyle(Theme.dim)) }
                    else { SecureField("", text: $key, prompt: Text("AIzaSy…").foregroundStyle(Theme.dim)) }
                }
                .textInputAutocapitalization(.never).autocorrectionDisabled().coachInput()
                Button(show ? "Hide" : "Show") { show.toggle() }.font(Theme.meta(13)).foregroundStyle(Theme.muted)
            }
            Text("\(selfServe ? "Only your account uses it." : "Shared by everyone you invited.") Free at aistudio.google.com/apikey.")
                .font(Theme.body(13)).foregroundStyle(Theme.muted)
            Button(saved ? "✓ Saved" : "Save key") {
                let k = key.trimmingCharacters(in: .whitespaces)
                if selfServe { Cloud.shared.setOwnGeminiKey(k) } else { Cloud.shared.setSharedGeminiKey(k) }
                LocalStore.shared.logEvent(type: "api_key_saved")
                saved = true
                Task { try? await Task.sleep(for: .seconds(2)); saved = false }
            }
            .buttonStyle(OutlineButtonStyle())
            .disabled(key.trimmingCharacters(in: .whitespaces) == Cloud.shared.geminiKey)
        }
    }
}
