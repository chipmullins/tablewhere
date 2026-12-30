import SwiftUI
import PickerCore

/// Group tab: start a pick, join with a code, or reopen a recent one.
struct GroupHomeView: View {
    @Environment(AppModel.self) private var model
    @State private var path: [String] = []
    @State private var showCreate = false
    /// "Make it a group plan" from a spin or a restaurant: the plan starts with this place.
    @State private var startingPlace: Place?
    @State private var showNamePrompt = false
    @State private var pendingAction: PendingAction?
    @State private var joinCode = ""
    @State private var isJoining = false
    @State private var errorMessage: String?
    @State private var recentIDs = SharedCache.recentSessionIDs()
    /// One-time "New in Groups" card for people who had the app before the tour.
    @AppStorage(TourPage.seenNewKey) private var seenNew = false
    @State private var showTour = false

    private enum PendingAction { case create, join }

    var body: some View {
        NavigationStack(path: $path) { content }
            // Open a group from a notification or link.
            .onChange(of: model.pendingGroupSessionID, initial: true) {
                guard let id = model.pendingGroupSessionID else { return }
                model.pendingGroupSessionID = nil
                if path.last != id { path = [id] }
            }
            // Discover's "Start a plan" card.
            .onChange(of: model.pendingNewPlan, initial: true) {
                guard model.pendingNewPlan else { return }
                model.pendingNewPlan = false
                guard FirebaseSetup.isConfigured else { return }
                path = []
                startPlain()
            }
            // Spin or a restaurant → "Make it a group plan".
            .onChange(of: model.pendingPlanPlace?.id, initial: true) {
                guard let place = model.pendingPlanPlace else { return }
                model.pendingPlanPlace = nil
                guard FirebaseSetup.isConfigured else { return }  // Group shows its notice
                path = []
                startingPlace = place
                withName(.create)
            }
    }

    private var content: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                ScreenTitle(title: "Decide together", eyebrow: "Group plan")
                    .padding(.top, 12)

                if FirebaseSetup.isConfigured && !seenNew {
                    newInThisVersion
                }

                if !FirebaseSetup.isConfigured {
                    setupNotice
                } else {
                    // Same two cards whether or not you've made a plan yet
                    // (they read better than the old empty state).
                    if recentIDs.isEmpty { HintCard(.groupStart) }
                    startCard
                    joinCard
                    if let errorMessage {
                        Text(errorMessage).font(Theme.body(14)).foregroundStyle(Theme.danger)
                    }
                    recent
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 24)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(Theme.night)
        .toolbar(.hidden, for: .navigationBar)
        .toolbar(.hidden, for: .tabBar)  // the floating pill replaces it
        // Each screen keeps itself clear of the pill (a NavigationStack doesn't
        // pass a safe-area inset on to the screens pushed onto it).
        .floatingTabBarClearance()
        .navigationDestination(for: String.self) { GroupLobbyView(sessionID: $0) }
        .sheet(isPresented: $showCreate, onDismiss: { startingPlace = nil }) {
            CreateGroupView(startingPlace: startingPlace) { session in
                showCreate = false
                startingPlace = nil
                recentIDs = SharedCache.recentSessionIDs()
                path.append(session.id)
                Task { await PushTokens.requestGroupAlerts() }
            }
        }
        // Continue only after the name sheet has fully closed; opening the
        // create sheet while it's still animating away gets ignored.
        .sheet(isPresented: $showNamePrompt, onDismiss: runPending) {
            NamePromptView { _ in showNamePrompt = false }
            .presentationDetents([.height(300)])
            .presentationBackground(Theme.night)
        }
        .onAppear { recentIDs = SharedCache.recentSessionIDs() }
        .fullScreenCover(isPresented: $showTour) {
            OnboardingView(pages: TourPage.groups) { showTour = false }
                .environment(model)
        }
    }

    /// "New in Groups": opens the tour's group pages. Shown once.
    private var newInThisVersion: some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: "sparkles")
                .font(Theme.body(18, .semibold))
                .foregroundStyle(Theme.accentText)
                .frame(width: 40, height: 40)
                .background(Theme.accentSoft, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                Text("NEW IN GROUPS").font(Theme.body(11, .heavy)).tracking(0.8).foregroundStyle(Theme.accentText)
                Text("More ways to plan together").font(Theme.body(16, .semibold)).foregroundStyle(Theme.text)
                Text("Order together from one place, plan a potluck, and see when everyone will arrive.")
                    .font(Theme.body(13))
                    .foregroundStyle(Theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                Button("Take a look") { showTour = true; seenNew = true }
                    .font(Theme.body(14, .bold))
                    .foregroundStyle(Theme.accentText)
                    .frame(minHeight: 36)
            }
            Spacer(minLength: 0)
            Button { withAnimation(.snappy) { seenNew = true } } label: {
                Image(systemName: "xmark")
                    .font(Theme.body(13, .bold))
                    .foregroundStyle(Theme.muted)
                    .frame(width: 32, height: 32)
            }
            .accessibilityLabel("Dismiss")
        }
        .padding(14)
        .card()
    }

    // MARK: Sections

    private var setupNotice: some View {
        VStack(alignment: .leading, spacing: 10) {
            // Only in a developer build missing its Firebase config (a Release
            // build without it fails to compile), so users never see setup steps.
            Label("Group plans aren’t available right now", systemImage: "person.3")
                .font(Theme.body(16, .semibold))
                .foregroundStyle(Theme.text)
            Text("You can still discover, spin, and save places. Check back soon.")
                .font(Theme.body(14))
                .foregroundStyle(Theme.muted)
        }
        .padding(16)
        .card()
    }

    /// The one primary action here: a dark hero card that starts a plan.
    private var startCard: some View {
        Button {
            startPlain()
        } label: {
            VStack(alignment: .leading, spacing: 16) {
                HStack {
                    Text("NEW PLAN")
                        .font(Theme.body(11, .bold))
                        .tracking(1.8)
                        .foregroundStyle(Theme.saffron)
                    Spacer()
                    Image(systemName: "person.2.fill")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundStyle(Theme.onInkMuted)
                }
                VStack(alignment: .leading, spacing: 4) {
                    Text("Start a group plan")
                        .font(Theme.display(28))
                        .tracking(-0.5)
                        .foregroundStyle(Theme.onInk)
                    Text("Vote or spin, then send everyone the plan")
                        .font(Theme.body(14, .medium))
                        .foregroundStyle(Theme.onInkMuted)
                }
                HStack(spacing: 8) {
                    Text("Start")
                    Image(systemName: "arrow.right")
                }
                .font(Theme.display(16))
                .foregroundStyle(Theme.onSaffron)
                .padding(.horizontal, 18)
                .frame(minHeight: 44)
                .background(Theme.saffron, in: Capsule())
            }
            .padding(22)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.ink, in: RoundedRectangle(cornerRadius: Theme.Radius.hero, style: .continuous))
            .accessibilityElement(children: .combine)
        }
        .buttonStyle(.pressable)
    }

    private var joinCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Got a code?")
                .font(Theme.display(18))
                .foregroundStyle(Theme.text)
            HStack(spacing: 10) {
                TextField("K7Q·4MZ", text: $joinCode)
                    .textInputAutocapitalization(.characters)
                    .autocorrectionDisabled()
                    .font(Theme.code(20))
                    .padding(.horizontal, 16)
                    .frame(height: 52)
                    .background(Theme.surfaceHigh, in: RoundedRectangle(cornerRadius: Theme.Radius.button, style: .continuous))
                    .foregroundStyle(Theme.text)
                    .accessibilityLabel("Join code")
                Button {
                    withName(.join)
                } label: {
                    if isJoining { ProgressView().tint(Theme.night) } else { Text("Join") }
                }
                .font(Theme.body(15, .bold))
                .foregroundStyle(Theme.night)
                .frame(width: 80, height: 52)
                .background(Theme.text, in: RoundedRectangle(cornerRadius: Theme.Radius.button, style: .continuous))
                .buttonStyle(.pressable)
                .disabled(JoinCode.normalize(joinCode).count != 6 || isJoining)
            }
        }
        .padding(18)
        .card(radius: Theme.Radius.card)
    }

    @ViewBuilder
    private var recent: some View {
        if !recentIDs.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionLabel(text: "Recent")
                ForEach(recentIDs, id: \.self) { id in
                    RecentSessionRow(sessionID: id, open: { path.append(id) }) {
                        SharedCache.forgetSession(id)
                        withAnimation(.snappy) { recentIDs = SharedCache.recentSessionIDs() }
                    }
                }
            }
        }
    }

    // MARK: Actions

    /// A plain "Start a group plan" (not from a spin).
    private func startPlain() {
        startingPlace = nil
        withName(.create)
    }

    private func withName(_ action: PendingAction) {
        Hint.groupStart.dismiss()
        Hint.discoverPlan.dismiss()   // Discover's "Can't agree on where to eat?" card
        pendingAction = action
        if Identity.displayName == nil { showNamePrompt = true } else { runPending() }
    }

    private func runPending() {
        guard let action = pendingAction, let name = Identity.displayName else { return }
        pendingAction = nil
        switch action {
        case .create:
            showCreate = true
        case .join:
            isJoining = true
            errorMessage = nil
            Task {
                defer { isJoining = false }
                do {
                    let session = try await GroupService.shared.findSession(joinCode: joinCode)
                    try await GroupService.shared.join(sessionID: session.id, displayName: name)
                    await PushTokens.requestGroupAlerts()
                    joinCode = ""
                    recentIDs = SharedCache.recentSessionIDs()
                    path.append(session.id)
                } catch {
                    errorMessage = error.localizedDescription
                }
            }
        }
    }
}

/// A recent session, loaded live so the title and status stay current.
private struct RecentSessionRow: View {
    let sessionID: String
    let open: () -> Void
    let remove: () -> Void
    @State private var live: LiveSession

    init(sessionID: String, open: @escaping () -> Void, remove: @escaping () -> Void) {
        self.sessionID = sessionID
        self.open = open
        self.remove = remove
        _live = State(initialValue: LiveSession(sessionID: sessionID))
    }

    var body: some View {
        Button {
            if live.session != nil { open() } else if live.isGone { remove() }
        } label: {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 3) {
                    Text(live.session?.title ?? (live.isGone ? "This group has ended" : "Loading…"))
                        .font(Theme.body(16, .semibold))
                        .foregroundStyle(Theme.text)
                    Text(subtitle)
                        .font(Theme.body(13))
                        .foregroundStyle(Theme.muted)
                }
                Spacer()
                Image(systemName: live.isGone ? "xmark.circle" : "chevron.right")
                    .foregroundStyle(Theme.muted.opacity(0.6))
                    .accessibilityLabel(live.isGone ? "Remove" : "")
            }
            .padding(16)
            .card(radius: Theme.Radius.button + 2)
        }
        .buttonStyle(.pressable)
        .task { await live.start() }
        .onDisappear { live.stop() }
        // Old plans clear themselves out of Recent (ended ones too).
        .onChange(of: isFinished, initial: true) { if isFinished { remove() } }
        .contextMenu {
            Button("Remove from Recent", systemImage: "trash", role: .destructive, action: remove)
        }
    }

    /// Ended, or long past: 12 hours after the meet time, or 3 days after it
    /// was started if it never got a time.
    private var isFinished: Bool {
        if live.isGone { return true }
        guard let session = live.session else { return false }
        if let meet = session.meetTime { return Date.now > meet.addingTimeInterval(12 * 3600) }
        // A potluck is planned ahead: it stays until after its date.
        if session.isPotluck { return false }
        return Date.now > session.createdAt.addingTimeInterval(3 * 24 * 3600)
    }

    private var subtitle: String {
        if live.isGone { return "Tap to remove it from Recent" }
        guard let session = live.session else { return live.errorMessage ?? " " }
        if session.isPotluck, let meet = session.meetTime {
            return "Potluck · \(MeetTimes.label(for: meet))"
        }
        if session.isOrder {
            let place = session.orderPlace?.name ?? "Group order"
            switch session.orderStage {
            case .collecting: return "\(place) · \(plural(session.order?.orderedCount ?? 0, "order")) in"
            case .placed: return "\(place) · ordered"
            case .arrived: return "\(place) · food’s here"
            }
        }
        if let winner = session.winner { return "Picked \(winner.name)" }
        return "\(plural(session.options.count, "option")) · \(live.members.count) in"
    }
}
