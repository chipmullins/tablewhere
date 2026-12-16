import Foundation

/// Which of your group plans Discover shows at the top, and what it says.
///
/// A plan shows while it needs you or is about to happen: a vote or spin
/// that's still open (for up to 3 days after it started), or anything with a
/// meet time in the next 2 days (until 2 hours after it starts). The soonest
/// one wins; the rest are counted ("+1 more").
public enum PlanSpotlight {
    /// How far ahead a meet time counts as "coming up".
    public static let lookAhead: TimeInterval = 48 * 3600
    /// How long after its meet time a plan stays up (you might be on the way).
    public static let grace: TimeInterval = 2 * 3600
    /// How long an open vote or spin with no time stays up.
    public static let openFor: TimeInterval = 3 * 24 * 3600

    /// What the card's main button does.
    public enum Action: Equatable, Sendable {
        case vote          // a vote you can still vote in
        case addPick       // a spin waiting on your pick
        case directions    // decided, with a place to go
        case open          // anything else: just open it
    }

    /// Whether this plan belongs on Discover right now.
    public static func isRelevant(_ session: GroupSession, now: Date = Date()) -> Bool {
        if let meet = session.meetTime {
            return now < meet.addingTimeInterval(grace) && meet.timeIntervalSince(now) <= lookAhead
        }
        // No time: only while it's still waiting on people.
        guard session.acceptsChanges, session.winner == nil,
              session.mode == .vote || session.mode == .spin else { return false }
        return now < session.createdAt.addingTimeInterval(openFor)
    }

    /// When it happens, for sorting: its meet time, or (no time yet) when it
    /// stops showing, so a plan with a time tomorrow comes before an open vote.
    static func sortDate(_ session: GroupSession) -> Date {
        session.meetTime ?? session.createdAt.addingTimeInterval(openFor)
    }

    /// The plan to show, and how many others are also coming up.
    public static func pick(_ sessions: [GroupSession], now: Date = Date()) -> (session: GroupSession, others: Int)? {
        let relevant = sessions.filter { isRelevant($0, now: now) }
            .sorted { sortDate($0) < sortDate($1) }
        guard let first = relevant.first else { return nil }
        return (first, relevant.count - 1)
    }

    /// The main button for this person.
    public static func action(for session: GroupSession, userID: String, hasVoted: Bool) -> Action {
        if let winner = session.winner, winner.latitude != 0 || winner.longitude != 0 { return .directions }
        guard session.acceptsChanges, session.winner == nil else { return .open }
        switch session.mode {
        case .vote: return hasVoted ? .open : .vote
        case .spin: return session.pick(of: userID) == nil && !session.isSurprise ? .addPick : .open
        default: return .open
        }
    }
}
