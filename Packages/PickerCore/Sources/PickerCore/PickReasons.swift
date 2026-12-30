import Foundation

/// One short fact about a pick, shown as a pill under its name: "One of your
/// favorites", "3 of 4 votes", "Out of 24 places".
public struct PickReason: Equatable, Sendable {
    public enum Icon: String, Sendable {
        case heart, bookmark, check, filter, person, list
    }

    public let icon: Icon
    public let text: String

    public init(_ icon: Icon, _ text: String) {
        self.icon = icon
        self.text = text
    }
}

/// Why it was picked: up to three facts about a pick, most meaningful first.
///
/// They're facts about the place, never claims about why the dice landed
/// there: picks are random. Solo reasons can be personal (your lists), so they
/// only ever show on your own phone; group reasons are things everyone in the
/// plan can already see. The Android app and the web page say the same things.
public enum PickReasons {
    public static let maxCount = 3

    /// A solo spin of nearby places (not your own wheel, a typed place or a home meal).
    /// - Parameters:
    ///   - cuisines: the cuisines you filtered by; the first one this place matches is named.
    ///   - poolSize: how many places were on the wheel.
    public static func solo(name: String,
                            category: String,
                            onFavorites: Bool,
                            onToTry: Bool,
                            cuisines: Set<CuisineFilter>,
                            diet: DietFilter,
                            noFastFood: Bool,
                            localOnly: Bool = false,
                            poolSize: Int) -> [PickReason] {
        var reasons: [PickReason] = []
        if onFavorites {
            reasons.append(PickReason(.heart, "One of your favorites"))
        } else if onToTry {
            reasons.append(PickReason(.bookmark, "On your To try list"))
        }
        if let cuisine = CuisineFilter.specific.first(where: { cuisines.contains($0) && $0.matches(name: name, category: category) }) {
            reasons.append(PickReason(.check, "\(cuisine.label), like you asked"))
        }
        if diet != .none {
            reasons.append(PickReason(.check, "Fits your \(diet.label.lowercased()) filter"))
        }
        // A local spot isn't a fast-food chain, so one line says both.
        if localOnly {
            reasons.append(PickReason(.check, "Local spot, like you asked"))
        } else if noFastFood {
            reasons.append(PickReason(.check, "Not fast food, like you asked"))
        }
        if poolSize > 1 {
            reasons.append(PickReason(.list, "Out of \(poolSize) places"))
        }
        return Array(reasons.prefix(maxCount))
    }

    /// A group plan's winner, the same for everyone in it. None for "I'll pick" plans and potlucks.
    /// - Parameters:
    ///   - votes: votes for the winner; `totalVotes`: every vote cast (vote plans).
    public static func group(_ session: GroupSession, winner: GroupOption, votes: Int, totalVotes: Int) -> [PickReason] {
        var reasons: [PickReason] = []
        switch session.mode {
        case .vote:
            if totalVotes > 0 {
                reasons.append(PickReason(.check, "\(votes) of \(totalVotes) vote\(totalVotes == 1 ? "" : "s")"))
            }
        case .spin:
            if !session.isSurprise, let who = name(winner.addedBy) {
                reasons.append(PickReason(.person, "\(who)’s pick"))
            }
        case .plan, .potluck, .order:
            return []
        }
        if session.groupFilters?.isActive == true {
            reasons.append(PickReason(.filter, "Fits the group’s filters"))
        }
        if session.mode == .spin, session.options.count > 1 {
            reasons.append(PickReason(.list, session.isSurprise
                ? "Out of \(session.options.count) places nearby"
                : "Out of \(session.options.count) places"))
        }
        return Array(reasons.prefix(maxCount))
    }

    private static func name(_ raw: String) -> String? {
        let clean = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        return clean.isEmpty ? nil : clean
    }
}
