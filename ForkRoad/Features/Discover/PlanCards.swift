import SwiftUI
import PickerCore

/// Watches your recent group plans so Discover can show the one that matters
/// right now (`PlanSpotlight`). Listens only while Discover is on screen.
@MainActor @Observable
final class PlanWatcher {
    private(set) var lives: [String: LiveSession] = [:]
    private(set) var recentIDs: [String] = []

    /// Starts listening to any new recent plans and drops removed ones.
    func sync() {
        guard FirebaseSetup.isConfigured else { return }
        // The newest 10 are plenty: anything coming up was started recently.
        recentIDs = Array(SharedCache.recentSessionIDs().prefix(10))
        for id in lives.keys where !recentIDs.contains(id) {
            lives[id]?.stop()
            lives[id] = nil
        }
        for id in recentIDs where lives[id] == nil {
            let live = LiveSession(sessionID: id)
            lives[id] = live
            Task { await live.start() }
        }
    }

    func stop() {
        lives.values.forEach { $0.stop() }
        lives = [:]
    }

    /// The plan to show, its live state, and how many others are coming up.
    var spotlight: (live: LiveSession, session: GroupSession, others: Int)? {
        let sessions = lives.values.compactMap(\.session)
        guard let pick = PlanSpotlight.pick(sessions), let live = lives[pick.session.id] else { return nil }
        return (live, pick.session, pick.others)
    }
}

/// #1: the plan that's coming up or waiting on you, at the top of Discover.
struct PlanSpotlightCard: View {
    @Environment(AppModel.self) private var model
    let live: LiveSession
    let session: GroupSession
    let others: Int

    private var action: PlanSpotlight.Action {
        PlanSpotlight.action(for: session, userID: GroupService.shared.currentUserID ?? "", hasVoted: live.myVote != nil)
    }

    private var eyebrow: String {
        let kind = session.isPotluck ? "Potluck" : session.isOrder ? "Group order" : "Your plan"
        guard let meet = session.meetTime else { return session.acceptsChanges ? "\(kind) · deciding now" : kind }
        return "\(kind) · \(MeetTimes.label(for: meet))"
    }

    private var detail: String {
        if let winner = session.winner { return winner.name }
        switch session.mode {
        case .vote:
            let tally = live.tally
            let leader = tally.totalVotes > 0 && !tally.isTie
                ? tally.leaders.first.flatMap { id in session.options.first { $0.id == id }?.name } : nil
            let progress = "\(live.votedCount) of \(live.headcount ?? live.members.count) voted"
            return leader.map { "\($0) is winning · \(progress)" } ?? progress
        case .spin:
            return "\(live.picksIn) of \(live.headcount ?? live.members.count) picks in"
        case .potluck:
            return session.trimmedAddress.map { "At \($0)" } ?? "See who’s bringing what"
        case .order:
            let place = session.orderPlace?.name ?? "the order"
            switch session.orderStage {
            case .collecting: return "\(session.order?.orderedCount ?? 0) in · \(place)"
            case .placed: return "Ordered from \(place)"
            case .arrived: return "Food’s here · \(place)"
            }
        default:
            return plural(session.options.count, "place")
        }
    }

    private var buttonTitle: String {
        switch action {
        case .vote: return "Vote now"
        case .addPick: return "Add your pick"
        case .directions: return "Directions"
        case .open: return session.isPotluck ? "Open the list" : session.isOrder ? "Open the order" : "Open plan"
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Button { model.openPlan(session.id) } label: {
                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        Text(eyebrow)
                            .font(Theme.body(12, .bold))
                            .foregroundStyle(Theme.saffron)
                        Spacer()
                        if others > 0 {
                            Text("+\(others) more")
                                .font(Theme.body(11, .bold))
                                .foregroundStyle(Theme.onInkMuted)
                        }
                    }
                    Text(session.title)
                        .font(Theme.display(19))
                        .foregroundStyle(Theme.onInk)
                        .lineLimit(1)
                    Text(detail)
                        .font(Theme.body(13))
                        .foregroundStyle(Theme.onInkMuted)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityHint("Opens the plan")

            Button {
                if action == .directions, let winner = session.winner {
                    PlaceLinks.openDirections(winner.place)
                } else {
                    model.openPlan(session.id)
                }
            } label: {
                Text(buttonTitle)
                    .font(Theme.body(14, .bold))
                    .foregroundStyle(Theme.onSaffron)
                    .frame(maxWidth: .infinity, minHeight: 40)
                    .background(Theme.saffron, in: Capsule())
            }
            .buttonStyle(.pressable)
        }
        .padding(14)
        .background(Theme.ink, in: RoundedRectangle(cornerRadius: Theme.Radius.button + 2, style: .continuous))
        .transition(.opacity.combined(with: .move(edge: .top)))
    }
}

/// #3: "Can't agree on where to eat?" for people who've never made or joined
/// a plan. Closing it, or starting a plan, hides it for good.
struct PlanWithFriendsCard: View {
    @Environment(AppModel.self) private var model
    @State private var store = HintStore.shared

    var body: some View {
        if FirebaseSetup.isConfigured && store.isVisible(.discoverPlan) && SharedCache.recentSessionIDs().isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .top, spacing: 12) {
                    Image(systemName: "person.3.fill")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(Theme.accentText)
                        .frame(width: 36, height: 36)
                        .background(Theme.accentSoft, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                        .accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(Hint.discoverPlan.title)
                            .font(Theme.body(15, .bold))
                            .foregroundStyle(Theme.text)
                        Text(Hint.discoverPlan.text)
                            .font(Theme.body(13))
                            .foregroundStyle(Theme.muted)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    Spacer(minLength: 0)
                    Button {
                        withAnimation(.snappy) { Hint.discoverPlan.dismiss() }
                    } label: {
                        Image(systemName: "xmark")
                            .font(.system(size: 12, weight: .bold))
                            .foregroundStyle(Theme.muted)
                            .frame(width: 32, height: 32)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.pressable)
                    .accessibilityLabel("Close tip")
                }
                Button {
                    Hint.discoverPlan.dismiss()
                    model.startNewPlan()
                } label: {
                    Text("Start a plan")
                        .font(Theme.body(14, .bold))
                        .foregroundStyle(Theme.onInk)
                        .frame(maxWidth: .infinity, minHeight: 40)
                        .background(Theme.ink, in: Capsule())
                }
                .buttonStyle(.pressable)
            }
            .padding(12)
            .background(Theme.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous)
                .strokeBorder(Theme.saffron.opacity(0.6), style: StrokeStyle(lineWidth: 1.5, dash: [6, 4])))
            .padding(.vertical, 8)
            .transition(.opacity)
        }
    }
}
