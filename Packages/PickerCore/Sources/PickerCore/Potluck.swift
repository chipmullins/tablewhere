import Foundation

// Potluck (1.3): the host lists the dishes, friends claim them, and guests
// can bring an extra of their own when the host allows it. Stored one per
// dish at sessions/{id}/items/{itemID}, with the same field names on iOS,
// the web page, and in the Firestore rules.
//
// Categories (1.4): a listed item can have spots ("Desserts × 3"). Each
// claimed spot is its own item with `spotOf` set to the category, named for
// what that person is bringing ("Brownies"), or the category's name with
// `tbd` when they haven't said. The spot count isn't enforced by the rules:
// two people claiming the last spot at once makes "4 of 3", which is fine.

/// One dish (or thing) at a potluck: "Mac & cheese", "Ice", "A dessert".
public struct PotluckItem: Codable, Hashable, Identifiable, Sendable {
    public enum Status: String, Codable, Sendable {
        /// On the list (claimed or not).
        case needed
        /// A host took it off: "Not needed anymore" (it can be put back).
        case notNeeded
        /// Someone suggested it; an organizer adds it to the list or says it isn't needed.
        case suggested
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
    /// A category with this many spots ("Desserts × 3"). Nil or 1: one dish, one person.
    public var spots: Int?
    /// A claimed spot: the category it's in.
    public var spotOf: String?
    /// A spot whose claimer hasn't said what they're bringing (its name is the category's).
    public var tbd: Bool?

    public init(id: String, name: String, addedBy: String, addedByID: String,
                claimedBy: String? = nil, claimedByID: String? = nil, claimedAt: Date? = nil,
                status: Status = .needed, reason: String? = nil, extra: Bool = false,
                createdAt: Date? = nil, changedByID: String? = nil,
                spots: Int? = nil, spotOf: String? = nil, tbd: Bool? = nil) {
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
        self.spots = spots
        self.spotOf = spotOf
        self.tbd = tbd
    }

    public var isClaimed: Bool { claimedByID != nil }
    /// A category: several people each bring something for it.
    public var isCategory: Bool { spotOf == nil && (spots ?? 1) > 1 }
    /// Someone's spot in a category.
    public var isSpot: Bool { spotOf != nil }
    /// A spot whose claimer hasn't said what they're bringing.
    public var isTBD: Bool { isSpot && tbd == true }
    public var isNeeded: Bool { status == .needed }
    public var isSuggested: Bool { status == .suggested }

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
    /// Most spots one category can have (the rules check the same).
    public static let maxSpots = 20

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

    // MARK: Categories

    /// The category a spot is in.
    public func category(of spot: PotluckItem) -> PotluckItem? {
        guard let id = spot.spotOf else { return nil }
        return items.first { $0.id == id }
    }

    /// The claimed spots in a category, oldest first.
    public func spots(in category: PotluckItem) -> [PotluckItem] {
        items.filter { $0.spotOf == category.id && $0.isNeeded }
    }

    /// Spots nobody has taken yet (never below 0, even at "4 of 3").
    public func openSpots(in category: PotluckItem) -> Int {
        max(0, (category.spots ?? 1) - spots(in: category).count)
    }

    /// What a spot shows: "Brownies", or "Desserts, TBD" before they say.
    public func label(for item: PotluckItem) -> String {
        guard item.isTBD else { return item.name }
        return "\(category(of: item)?.name ?? item.name), TBD"
    }

    /// A spot whose category is on the list (a removed or not-needed
    /// category's spots don't count).
    private func isLive(_ spot: PotluckItem) -> Bool {
        spot.isNeeded && (category(of: spot)?.isNeeded ?? false)
    }

    // MARK: Sections

    /// On the list and still needs someone: unclaimed dishes, and categories with an open spot.
    public var stillNeeded: [PotluckItem] {
        items.filter { item in
            guard item.isNeeded, !item.isSpot else { return false }
            return item.isCategory ? openSpots(in: item) > 0 : !item.isClaimed
        }
    }

    /// Claimed, from the list (with spots), then extras.
    public var bringing: [PotluckItem] {
        let claimed = items.filter { $0.isNeeded && $0.isClaimed && !$0.isCategory && (!$0.isSpot || isLive($0)) }
        return claimed.filter { !$0.extra } + claimed.filter(\.extra)
    }

    /// Taken off the list by an organizer.
    public var notNeeded: [PotluckItem] { items.filter { $0.status == .notNeeded && !$0.isSpot } }

    /// Suggested by someone, waiting for an organizer.
    public var suggested: [PotluckItem] { items.filter { $0.isSuggested && !$0.isSpot } }

    /// "Sam": who suggested something that's on the list now (not an organizer's own item or an extra).
    public func suggester(of item: PotluckItem, organizers: Set<String>) -> String? {
        guard !item.extra, !item.isSpot, !organizers.contains(item.addedByID), !item.addedBy.isEmpty else { return nil }
        return item.addedBy
    }

    /// Your spot's place in its category: (2, 3) for "spot 2 of 3".
    public func spotPosition(_ spot: PotluckItem) -> (index: Int, total: Int)? {
        guard let category = category(of: spot),
              let index = spots(in: category).firstIndex(where: { $0.id == spot.id }) else { return nil }
        return (index + 1, category.spots ?? 1)
    }

    /// "dessert" for "Desserts", "side" for "Sides", "berry" for "Berries"; nil when unsure.
    public static func singular(_ category: String) -> String? {
        let word = category.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !word.contains(" "), word.count >= 4 else { return nil }
        if word.hasSuffix("ies") { return String(word.dropLast(3)) + "y" }
        if word.hasSuffix("s") && !word.hasSuffix("ss") { return String(word.dropLast()) }
        return nil
    }

    /// "That’s a general item. Which dessert are you bringing?"
    public static func claimPrompt(_ category: String) -> String {
        if let one = singular(category) { return "That’s a general item. Which \(one) are you bringing?" }
        return "That’s a general item. What are you bringing for \(category.trimmingCharacters(in: .whitespacesAndNewlines))?"
    }

    /// The host's list, without extras, spots, or what's not needed anymore.
    public var listed: [PotluckItem] { items.filter { $0.isNeeded && !$0.extra && !$0.isSpot } }

    /// How many places the list has: 1 per dish, each spot in a category.
    public var totalCount: Int { listed.reduce(0) { $0 + ($1.isCategory ? ($1.spots ?? 1) : 1) } }

    /// How many of those someone has taken ("4 of 3" counts as 3).
    public var claimedCount: Int {
        listed.reduce(0) { sum, item in
            if item.isCategory { return sum + min(item.spots ?? 1, spots(in: item).count) }
            return sum + (item.isClaimed ? 1 : 0)
        }
    }

    /// 0...1, for the progress bar (1 when nothing is listed).
    public var progress: Double {
        totalCount == 0 ? 1 : Double(claimedCount) / Double(totalCount)
    }

    /// "5 of 8 claimed", "Everything's claimed", or nil with nothing listed.
    public var progressLine: String? {
        guard totalCount > 0 else { return nil }
        if claimedCount == totalCount { return "Everything’s claimed" }
        return "\(claimedCount) of \(totalCount) claimed"
    }

    /// "3 still needed", or nil when nothing is.
    public var neededLine: String? {
        let count = totalCount - claimedCount
        return count <= 0 ? nil : "\(count) still needed"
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
        return items.first { $0.id != itemID && $0.isNeeded && !$0.isSpot && Self.matchKey($0.name) == key }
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
        let taken = Set(items.filter { !$0.isSpot }.map { Self.matchKey($0.name) })
        return Array(Self.commonDishes.filter { !taken.contains(Self.matchKey($0)) }.prefix(limit))
    }
}
