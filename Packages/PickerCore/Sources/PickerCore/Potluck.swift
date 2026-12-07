import Foundation

// Potluck (1.3): the host lists the dishes, friends claim them, and guests
// can bring an extra of their own when the host allows it. Stored one per
// dish at sessions/{id}/items/{itemID}, with the same field names on iOS,
// the web page, and in the Firestore rules.

/// One dish (or thing) at a potluck: "Mac & cheese", "Ice", "A dessert".
public struct PotluckItem: Codable, Hashable, Identifiable, Sendable {
    public enum Status: String, Codable, Sendable {
        /// On the list (claimed or not).
        case needed
        /// A host took it off: "Not needed anymore" (it can be put back).
        case notNeeded
    }

    public var id: String
    public var name: String
    /// Who put it on the list (a host, or the guest who brings an extra).
    public var addedBy: String
    public var addedByID: String
    /// Who's bringing it. Nil: nobody yet.
    public var claimedBy: String?
    public var claimedByID: String?
    public var claimedAt: Date?
    public var status: Status
    /// Why a host took it off ("Rob's bringing a cooler"), shown to everyone.
    public var reason: String?
    /// A guest's own addition, not on the host's list.
    public var extra: Bool
    /// When it was added; orders the list.
    public var createdAt: Date?
    /// The host who last took it off or put it back (so they don't get the push).
    public var changedByID: String?

    public init(id: String, name: String, addedBy: String, addedByID: String,
                claimedBy: String? = nil, claimedByID: String? = nil, claimedAt: Date? = nil,
                status: Status = .needed, reason: String? = nil, extra: Bool = false,
                createdAt: Date? = nil, changedByID: String? = nil) {
        self.id = id
        self.name = name
        self.addedBy = addedBy
        self.addedByID = addedByID
        self.claimedBy = claimedBy
        self.claimedByID = claimedByID
        self.claimedAt = claimedAt
        self.status = status
        self.reason = reason
        self.extra = extra
        self.createdAt = createdAt
        self.changedByID = changedByID
    }

    public var isClaimed: Bool { claimedByID != nil }
    public var isNeeded: Bool { status == .needed }

    /// The reason, trimmed, or nil when it's blank.
    public var trimmedReason: String? {
        let text = reason?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return text.isEmpty ? nil : text
    }

    /// Longest dish name (the Firestore rules check the same).
    public static let maxNameLength = 60
    /// Longest "not needed" reason.
    public static let maxReasonLength = 80
    /// Most dishes one potluck can list.
    public static let maxItems = 60

    /// A name as it's saved: trimmed, one line, and not too long.
    public static func cleanName(_ text: String) -> String {
        let oneLine = text.replacingOccurrences(of: "\n", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return String(oneLine.prefix(maxNameLength))
    }
}

/// The potluck's list, sorted into what the screens show.
public struct PotluckBoard: Sendable {
    public let items: [PotluckItem]

    public init(_ items: [PotluckItem]) {
        // Oldest first (the host's order), then by name for ties.
        self.items = items.sorted { a, b in
            let at = a.createdAt ?? .distantFuture
            let bt = b.createdAt ?? .distantFuture
            if at != bt { return at < bt }
            return a.name.localizedCaseInsensitiveCompare(b.name) == .orderedAscending
        }
    }

    /// The same list with each person's current name (by ID), since someone
    /// may have changed their name after adding or claiming a dish.
    public func withCurrentNames(_ names: [String: String]) -> PotluckBoard {
        guard !names.isEmpty else { return self }
        return PotluckBoard(items.map { item in
            var item = item
            if let name = names[item.addedByID], !name.isEmpty { item.addedBy = name }
            if let id = item.claimedByID, let name = names[id], !name.isEmpty { item.claimedBy = name }
            return item
        })
    }

    /// On the list and nobody's bringing it yet.
    public var stillNeeded: [PotluckItem] { items.filter { $0.isNeeded && !$0.isClaimed } }

    /// Claimed, from the list, then extras.
    public var bringing: [PotluckItem] {
        let claimed = items.filter { $0.isNeeded && $0.isClaimed }
        return claimed.filter { !$0.extra } + claimed.filter(\.extra)
    }

    /// Taken off the list by a host.
    public var notNeeded: [PotluckItem] { items.filter { !$0.isNeeded } }

    /// The host's list, without extras or what's not needed anymore.
    public var listed: [PotluckItem] { items.filter { $0.isNeeded && !$0.extra } }

    /// How many of the listed dishes someone's bringing.
    public var claimedCount: Int { listed.filter(\.isClaimed).count }

    /// 0...1, for the progress bar (1 when nothing is listed).
    public var progress: Double {
        listed.isEmpty ? 1 : Double(claimedCount) / Double(listed.count)
    }

    /// "5 of 8 claimed", "Everything's claimed", or nil with nothing listed.
    public var progressLine: String? {
        guard !listed.isEmpty else { return nil }
        if claimedCount == listed.count { return "Everything’s claimed" }
        return "\(claimedCount) of \(listed.count) claimed"
    }

    /// "3 still needed", or nil when nothing is.
    public var neededLine: String? {
        let count = stillNeeded.count
        return count == 0 ? nil : "\(count) still needed"
    }

    /// What this person is bringing.
    public func mine(_ userID: String) -> [PotluckItem] {
        bringing.filter { $0.claimedByID == userID }
    }

    /// Something with the same name that someone else is already bringing
    /// ("Mac and cheese" matches "Mac & Cheese"). Nil when there's none.
    public func duplicate(of name: String, excluding itemID: String? = nil) -> PotluckItem? {
        let key = Self.matchKey(name)
        guard !key.isEmpty else { return nil }
        return items.first { $0.id != itemID && $0.isNeeded && Self.matchKey($0.name) == key }
    }

    /// Lowercased, "&" read as "and", only letters and digits.
    public static func matchKey(_ name: String) -> String {
        let lowered = name.lowercased().replacingOccurrences(of: "&", with: " and ")
        let words = lowered.components(separatedBy: CharacterSet.alphanumerics.inverted).filter { !$0.isEmpty }
        return words.joined(separator: " ")
    }

    /// Dishes hosts often list, for the quick-add chips (ones already on the list are skipped).
    public static let commonDishes = [
        "Turkey", "Ham", "Mashed potatoes", "Stuffing", "Green bean casserole", "Mac & cheese",
        "Rolls", "Salad", "Cranberry sauce", "A dessert", "Pie", "Drinks", "Ice", "Plates & cups"
    ]

    public func suggestions(limit: Int = 8) -> [String] {
        let taken = Set(items.map { Self.matchKey($0.name) })
        return Array(Self.commonDishes.filter { !taken.contains(Self.matchKey($0)) }.prefix(limit))
    }
}
