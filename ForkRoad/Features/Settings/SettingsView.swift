import SwiftUI
import SwiftData
import UserNotifications
import PickerCore

/// Your name, search defaults, appearance, notifications, data, and credits.
struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.modelContext) private var context
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    @AppStorage("appearance") private var appearance: AppearanceChoice = .system
    @AppStorage("didOnboard") private var didOnboard = true
    @State private var name = Identity.displayName ?? ""
    @State private var visitReminders = VisitFollowUp.remindersOn
    @State private var notificationStatus: UNAuthorizationStatus = .notDetermined
    @State private var confirmClear = false
    @State private var clearedHistory = false
    @State private var replayWelcome = false
    @State private var shareStats = UsageStats.isOn
    @State private var tipsReset = false
    @AppStorage("spinReveal") private var spinReveal = true
    @State private var leadHours = LiveActivitySettings.leadHours
    @State private var removal = LiveActivitySettings.removal

    private let radiusOptions: [Double] = [0.5, 1, 2, 3, 5, 10]

    var body: some View {
        @Bindable var model = model

        NavigationStack {
            Form {
                Section {
                    TextField("Your first name", text: $name)
                        .textContentType(.givenName)
                        .onSubmit(saveName)
                } header: {
                    Text("Your name")
                } footer: {
                    Text("Shown to friends when you vote on group plans.")
                }

                Section("Searching") {
                    Picker("Search radius", selection: $model.radiusMiles) {
                        ForEach(radiusOptions, id: \.self) { miles in
                            Text(miles < 1 ? "½ mi" : "\(Int(miles)) mi").tag(miles)
                        }
                        if !radiusOptions.contains(model.radiusMiles) {
                            Text(model.radiusLabel).tag(model.radiusMiles)
                        }
                    }
                    Toggle("No fast food", isOn: $model.excludeFastFood)
                    Toggle("Local spots only", isOn: $model.localOnly)
                    Toggle("No coffee & sweets", isOn: $model.excludeCoffeeAndSweets)
                    Toggle("Show bars", isOn: $model.includeBars)
                    Picker("Diet", selection: $model.diet) {
                        ForEach(DietFilter.allCases) { Text($0.label).tag($0) }
                    }
                }

                Section {
                    Toggle("Full-screen spin", isOn: $spinReveal)
                        .tint(Theme.saffron)
                } header: {
                    Text("Spin")
                } footer: {
                    Text("Spins play the same big reveal as group spins. Turn off for the quicker reel.")
                }

                Section {
                    Picker("Lock Screen countdown starts", selection: $leadHours) {
                        ForEach(LiveActivitySettings.leadRange, id: \.self) { hours in
                            Text(hours == 1 ? "1 hour before" : "\(hours) hours before").tag(hours)
                        }
                    }
                    Picker("Remove from Lock Screen", selection: $removal) {
                        ForEach(LockScreenRemoval.allCases) { Text($0.title).tag($0) }
                    }
                } header: {
                    Text("Group plans")
                } footer: {
                    Text(removal == .arrive
                         ? "Counts down to when you should leave. “When I arrive” works when you share “On my way”; otherwise it goes 30 minutes after the meet time."
                         : "Counts down to when you should leave, on your Lock Screen and in the Dynamic Island.")
                }
                .onChange(of: leadHours) { saveLockScreen() }
                .onChange(of: removal) { saveLockScreen() }

                Section("Appearance") {
                    Picker("Appearance", selection: $appearance) {
                        ForEach(AppearanceChoice.allCases) { Text($0.title).tag($0) }
                    }
                    .pickerStyle(.segmented)
                }

                Section {
                    Toggle("Ask “How was it?”", isOn: $visitReminders)
                        .onChange(of: visitReminders) { VisitFollowUp.remindersOn = visitReminders }
                    HStack {
                        Text("Alerts")
                        Spacer()
                        Text(notificationLabel).foregroundStyle(Theme.muted)
                    }
                    if notificationStatus == .notDetermined || notificationStatus == .provisional {
                        Button(notificationStatus == .provisional ? "Turn on sounds and banners" : "Turn on alerts") {
                            Task {
                                await PushTokens.requestGroupAlerts()
                                await refreshNotificationStatus()
                            }
                        }
                    } else if notificationStatus == .denied {
                        Button("Open iPhone Settings") {
                            if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                        }
                    }
                } header: {
                    Text("Notifications")
                } footer: {
                    Text("Alerts remind you when it’s time to leave for a group plan and keep you posted as friends vote and add places. After you get directions somewhere, Tablewhere also asks how it went: Loved it adds it to Favorites, Never again blacklists it.")
                }

                Section {
                    Toggle("Share anonymous usage counts", isOn: $shareStats)
                        .tint(Theme.saffron)
                        .onChange(of: shareStats) { UsageStats.isOn = shareStats }
                } footer: {
                    Text("Daily totals only, like how many spins happened today. Nothing about you, your places, or your location is included.")
                }

                Section("Your data") {
                    Button(clearedHistory ? "Spin history cleared" : "Clear spin history", role: .destructive) {
                        confirmClear = true
                    }
                    .disabled(clearedHistory)
                    Button("Take the tour") {
                        // Shown once this sheet has fully closed, so the two don't collide.
                        replayWelcome = true
                        dismiss()
                    }
                    Button(tipsReset ? "Tips are back" : "Show tips again") {
                        HintStore.shared.reset()
                        tipsReset = true
                    }
                    .disabled(tipsReset)
                }

                Section {
                    LabeledContent("Version", value: appVersion)
                    LabeledContent("Restaurant data", value: "Apple Maps")
                    NavigationLink("Credits") { AcknowledgementsView() }
                    Link(destination: URL(string: "https://\(AppConfig.webHost)/privacy")!) {
                        HStack {
                            Text("Privacy Policy").foregroundStyle(Theme.text)
                            Spacer()
                            Image(systemName: "arrow.up.right").foregroundStyle(Theme.muted)
                        }
                    }
                } header: {
                    Text("About")
                } footer: {
                    Text("Created by Chip Mullins\nMade with ♥ in Lexington, KY.")
                        .multilineTextAlignment(.center)
                        .frame(maxWidth: .infinity)
                        .padding(.top, 12)
                }
            }
            .scrollContentBackground(.hidden)
            .scrollDismissesKeyboard(.interactively)
            .background(Theme.night)
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.large)
            .tint(Theme.accentText)
            .listSectionSpacing(.compact)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { saveName(); dismiss() }.bold()
                }
            }
            .confirmationDialog("Clear spin history?", isPresented: $confirmClear, titleVisibility: .visible) {
                Button("Clear", role: .destructive, action: clearHistory)
            } message: {
                Text("Spins will be able to repeat places you picked this week.")
            }
            .task { await refreshNotificationStatus() }
        }
        // Swiping the sheet away keeps a name you typed (not just Done).
        .onDisappear {
            saveName()
            if replayWelcome { didOnboard = false }
        }
        .presentationBackground(Theme.night)
    }

    private var notificationLabel: String {
        switch notificationStatus {
        case .authorized, .ephemeral: return "On"
        case .provisional: return "Quiet"
        case .denied: return "Off"
        default: return "Off"
        }
    }

    private var appVersion: String {
        let info = Bundle.main.infoDictionary
        let version = info?["CFBundleShortVersionString"] as? String ?? "?"
        let build = info?["CFBundleVersion"] as? String ?? "?"
        return "\(version) (\(build))"
    }

    /// Saved here, then copied to your plans (the server starts and ends the countdown).
    private func saveLockScreen() {
        LiveActivitySettings.leadHours = leadHours
        LiveActivitySettings.removal = removal
        Task { await GroupService.shared.saveDeviceEverywhere() }
    }

    private func saveName() {
        let trimmed = name.trimmingCharacters(in: .whitespaces)
        guard !trimmed.isEmpty, trimmed != Identity.displayName else { return }
        Identity.displayName = trimmed
        // Potlucks you're in show your new name on what you're bringing.
        Task { await GroupService.shared.renameInPotlucks(to: trimmed) }
    }

    private func clearHistory() {
        // One by one (not a batch delete) so iCloud sync and open lists see it.
        let records = (try? context.fetch(FetchDescriptor<SpinRecord>())) ?? []
        records.forEach(context.delete)
        try? context.save()
        clearedHistory = true
    }

    private func refreshNotificationStatus() async {
        notificationStatus = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
    }
}
