import SwiftUI
import WrDesign
import WrModels

/// What the account settings show about the subscription.
enum SubscriptionState: Equatable {
    /// Not signed in, or no subscription pays (free, or premium given by hand): nothing shown.
    case hidden
    case loading
    /// The subscription could not be read: the person can try again.
    case loadFailed
    case shown(BillingSubscription)
}

/// Google Play's page of the subscriptions of the signed-in Google account, this one first.
private let googlePlaySubscriptions = URL(
    string: "https://play.google.com/store/account/subscriptions?sku=writeopia_premium&package=io.writeopia"
)!

/// The subscription in the account settings, like the Compose `SubscriptionSection`: when it
/// renews, or until when premium stays once cancelled. A Stripe subscription is cancelled here
/// (it stops renewing), a Google Play one is managed in Google Play.
struct SubscriptionSection: View {
    let state: SubscriptionState
    let retry: () -> Void
    let cancel: () -> Void

    @Environment(\.openURL) private var openURL
    @State private var confirmCancel = false

    var body: some View {
        switch state {
        case .hidden, .loading:
            EmptyView()
        case .loadFailed:
            Section("Subscription") {
                Text("Could not load the subscription.")
                    .foregroundStyle(.secondary)
                WrSheetRow("Try again", systemImage: "arrow.clockwise", action: retry)
            }
        case .shown(let subscription):
            shown(subscription)
        }
    }

    private func shown(_ subscription: BillingSubscription) -> some View {
        Section("Subscription") {
            status(subscription)
            if subscription.paidWithGooglePlay {
                WrSheetRow("Manage in Google Play", systemImage: "arrow.up.forward.app") {
                    openURL(googlePlaySubscriptions)
                }
            } else if subscription.canCancel {
                WrSheetRow("Cancel subscription", systemImage: "xmark.circle", tint: .red) {
                    confirmCancel = true
                }
                .accessibilityIdentifier("account.cancelSubscription")
            }
        }
        .confirmationDialog("Cancel your subscription?", isPresented: $confirmCancel, titleVisibility: .visible) {
            Button("Cancel subscription", role: .destructive, action: cancel)
            Button("Keep subscription", role: .cancel) {}
        } message: {
            cancelMessage(subscription.periodEndText)
        }
    }

    @ViewBuilder
    private func status(_ subscription: BillingSubscription) -> some View {
        if subscription.paidWithGooglePlay {
            Text("Paid through Google Play")
        } else if let day = subscription.periodEndText {
            if subscription.renews {
                Text("Renews on \(day)")
            } else {
                Text("Cancelled. Premium until \(day)")
            }
        }
    }

    private func cancelMessage(_ day: String?) -> Text {
        if let day {
            Text("It stops renewing. You keep premium until \(day), then the account goes back to free.")
        } else {
            Text("It stops renewing. You keep premium until the end of the period you paid for, then the account goes back to free.")
        }
    }
}
