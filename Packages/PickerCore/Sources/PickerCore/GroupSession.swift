import Foundation
import CryptoKit

// Group decisions (Phase 2). These types are plain Codable values with no
// Firebase dependency, so the app, the iMessage extension, and the tests can
// all use them. The app stores them in Firestore with the same field names.

/// How a group decides.
public enum GroupMode: String, Codable, Sendable, CaseIterable {
    /// Everyone votes; most votes wins, ties are broken fairly.
    case vote
    /// Everyone adds a place; the app picks one at random.
    case spin
    /// "I'll pick": the creator already chose the place and time, and just
    /// sends the plan (optionally asking who's coming). Created decided.
    case plan
    /// A potluck: the host lists the dishes, friends claim them (or bring an
    /// extra). Stays open; nothing is voted on. Dishes live in items/.
    case potluck
    /// Order together (1.5): one place (the organizer's), everyone adds what
    /// they want, the organizer places it and splits the bill. Orders live in
    /// orders/; the stage and handles in `GroupSession.order`.
    case order

    /// The name a group gets if you don't type one (app and iMessage alike).
    public var defaultTitle: String {
        switch self {
        case .vote: return "Where should we eat?"
        case .spin: return "Spin for where to eat"
        case .plan: return "Dinner plans"
        case .potluck: return "Potluck"
        case .order: return "Lunch order"
        }
    }

    /// Most places you can start a vote with (you can add more later, up to
    /// `GroupSession.maxOptions`). A spin starts with your one pick.
    public static let maxStartingVoteOptions = 8
}

public enum GroupStatus: String, Codable, Sendable {
    case open
    case decided
}

/// A restaurant on the table in a group session.
public struct GroupOption: Codable, Hashable, Identifiable, Sendable {
    public var id: String
    public var name: String
    public var category: String
    public var latitude: Double
    public var longitude: Double
    public var address: String?
    public var phoneNumber: String?
    public var websiteURL: String?
    /// Display name of whoever added it.
    public var addedBy: String
    /// Firebase user ID of whoever added it. Nil on places from older versions.
    public var addedByID: String?

    public init(place: Place, addedBy: String, addedByID: String? = nil) {
        id = place.id
        name = place.name
        category = place.category
        latitude = place.latitude
        longitude = place.longitude
        address = place.address
        phoneNumber = place.phoneNumber
        websiteURL = place.websiteURL?.absoluteString
        self.addedBy = addedBy
        self.addedByID = addedByID
    }

    /// Converts back to a Place (distance unknown, so 0).
    public var place: Place {
        Place(id: id, name: name, category: category,
              latitude: latitude, longitude: longitude, distanceMeters: 0,
              phoneNumber: phoneNumber,
              websiteURL: websiteURL.flatMap(URL.init(string:)),
              address: address)
    }
}

/// Where a group plan is looking for places: set by the creator when they
/// start it, so everyone's picker starts there (not wherever each phone is).
public struct GroupArea: Codable, Hashable, Sendable {
    /// "Johnson City, TN", "Chevy Chase", or "Near you".
    public var name: String
    public var latitude: Double
    public var longitude: Double

    public init(name: String, latitude: Double, longitude: Double) {
        self.name = name
        self.latitude = latitude
        self.longitude = longitude
    }
}

/// Filters the organizer turned on for everyone's picks (1.1). Off by
/// default. Places that break them can't be added from 1.1 pickers, and any
/// that get in anyway (older apps, a stale web page) count as ruled out.
public struct GroupFilters: Codable, Hashable, Sendable {
    public var noFastFood: Bool
    public var noCoffeeSweets: Bool
    /// "Local spots only" (1.5): no chains (see `Chains`).
    public var localOnly: Bool
    /// "Show bars" (1.5): bars show in everyone's picker. Not a limit, so it
    /// doesn't make the filters `isActive`. Saved as "bars".
    public var allowBars: Bool
    /// "Keep picks within" (1.5): miles from the group area, or nil for no
    /// limit. Spin our picks: everyone's pick. Vote: others' suggestions
    /// (`GroupSession.limitsDistance(for:)`). Saved with a box around the
    /// area that the Firestore rules check (`GroupService`).
    public var maxMiles: Int?

    /// The distances the organizer can choose.
    public static let distanceChoices = [2, 5, 10, 25]

    /// The box around `area` that holds every point within `miles` (a
    /// little bigger than the circle), for the Firestore rules, which can't
    /// do trigonometry. Keys: minLat, maxLat, minLon, maxLon.
    public static func box(around area: GroupArea, miles: Int) -> [String: Double] {
        let latDelta = Double(miles) / 69.0
        let lonDelta = Double(miles) / max(1, 69.17 * cos(area.latitude * .pi / 180))
        return ["minLat": area.latitude - latDelta, "maxLat": area.latitude + latDelta,
                "minLon": area.longitude - lonDelta, "maxLon": area.longitude + lonDelta]
    }

    /// Straight-line miles between two points.
    public static func miles(_ lat1: Double, _ lon1: Double, _ lat2: Double, _ lon2: Double) -> Double {
        let r = 3958.8
        let dLat = (lat2 - lat1) * .pi / 180, dLon = (lon2 - lon1) * .pi / 180
        let a = sin(dLat / 2) * sin(dLat / 2)
            + cos(lat1 * .pi / 180) * cos(lat2 * .pi / 180) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * asin(min(1, sqrt(a)))
    }

    /// Why a place this far out can't be added ("over 5 mi away"), or nil.
    public func distanceRule(latitude: Double, longitude: Double, area: GroupArea?) -> String? {
        guard let maxMiles, let area else { return nil }
        return Self.miles(area.latitude, area.longitude, latitude, longitude) > Double(maxMiles) + 0.05
            ? "over \(maxMiles) mi away" : nil
    }

    public init(noFastFood: Bool = false, noCoffeeSweets: Bool = false, localOnly: Bool = false,
                allowBars: Bool = false, maxMiles: Int? = nil) {
        self.noFastFood = noFastFood
        self.noCoffeeSweets = noCoffeeSweets
        self.localOnly = localOnly
        self.allowBars = allowBars
        self.maxMiles = maxMiles
    }

    /// Something is limited (No fast food, Local spots only, a distance…).
    public var isActive: Bool { noFastFood || noCoffeeSweets || localOnly || maxMiles != nil }
    /// Anything is on, Show bars included: worth saving with the group.
    public var isSet: Bool { isActive || allowBars }

    /// Why this place isn't allowed ("no fast food"), or nil if it's fine.
    public func rule(name: String, category: String) -> String? {
        if noFastFood && (FastFood.isFastFood(name) || category == "Fast food") { return "no fast food" }
        if noCoffeeSweets && CoffeeAndSweets.matches(name: name, category: category) { return "no coffee & sweets" }
        if localOnly && Chains.isChain(name) { return "local spots only" }
        return nil
    }

    public func allows(_ place: Place) -> Bool { rule(name: place.name, category: place.category) == nil }

    /// "No fast food in this group", "Local spots only, no coffee & sweets in this group", or nil.
    public var summary: String? {
        var text = limits
        if let maxMiles {
            text = text.map { "\($0) · within \(maxMiles) mi" } ?? "Picks within \(maxMiles) mi in this group"
        }
        guard allowBars else { return text }
        return text.map { "\($0) · bars included" } ?? "Bars included in this group"
    }

    private var limits: String? {
        var noes: [String] = []
        if noFastFood { noes.append("fast food") }
        if noCoffeeSweets { noes.append("coffee & sweets") }
        let no = noes.isEmpty ? nil : "no " + noes.joined(separator: " or ")
        switch (localOnly, no) {
        case (true, let no?): return "Local spots only, \(no) in this group"
        case (true, nil): return "Local spots only in this group"
        case (false, let no?): return String(no.prefix(1)).uppercased() + String(no.dropFirst()) + " in this group"
        default: return nil
        }
    }

    // Missing keys decode as off (forward and backward compatible).
    enum CodingKeys: String, CodingKey { case noFastFood, noCoffeeSweets, localOnly, allowBars = "bars", maxMiles }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        noFastFood = (try? c.decodeIfPresent(Bool.self, forKey: .noFastFood)) ?? false
        noCoffeeSweets = (try? c.decodeIfPresent(Bool.self, forKey: .noCoffeeSweets)) ?? false
        localOnly = (try? c.decodeIfPresent(Bool.self, forKey: .localOnly)) ?? false
        allowBars = (try? c.decodeIfPresent(Bool.self, forKey: .allowBars)) ?? false
        maxMiles = (try? c.decodeIfPresent(Int.self, forKey: .maxMiles)) ?? nil
    }
}

/// One group decision: "Friday dinner".
public struct GroupSession: Codable, Hashable, Identifiable, Sendable {
    public var id: String
    public var title: String
    /// Six-character code friends type to join ("K7Q4MZ").
    public var joinCode: String
    /// Firebase user ID of whoever started it. Only they can lock in the result.
    public var createdBy: String
    public var createdByName: String
    public var createdAt: Date
    public var closesAt: Date?
    public var mode: GroupMode
    public var status: GroupStatus
    public var options: [GroupOption]
    public var winnerID: String?
    public var meetTime: Date?
    /// Who has used their one pick: user ID → option ID. In a spin, everyone
    /// (creator too) adds one place; in a vote, everyone but the creator can
    /// suggest one. Enforced by the Firestore rules. Nil on older sessions.
    public var picksBy: [String: String]?
    /// Short note from the creator sent with the plan ("Bring a gift!").
    /// Optional, so sessions from older app versions still decode.
    public var note: String?
    /// Where the group is looking (the creator's area). Nil on older sessions.
    public var area: GroupArea?
    /// "I'll pick" plans: the creator asked who's coming. Nil/false: no RSVPs.
    public var asksRSVP: Bool?
    /// Replies close at this time (nil: no cutoff).
    public var rsvpBy: Date?
    /// The result has been shared with the group ("It's decided!" push sent).
    /// False while the creator is still watching the spin or setting the time
    /// in iMessage; nil on older sessions (treated as shared).
    public var announced: Bool?
    /// "Surprise us": a spin whose wheel the creator's app filled with up to
    /// 12 random places nearby. Nobody adds picks. Nil/false: a normal spin.
    public var surprise: Bool?
    /// How many people the plan is for, counting the creator: the iMessage
    /// chat's size, or what the creator set ("How many are eating?"). Only the
    /// creator writes it (rules). Nil: unknown, so count people as they join.
    public var expectedCount: Int?
    /// No fast food / No coffee & sweets, set by the creator (1.1). Nil: none.
    public var groupFilters: GroupFilters?
    /// Potluck co-hosts' user IDs (up to `maxCoHosts`), besides the creator.
    public var hosts: [String]?
    /// Potluck: where it is (the host's address, as typed).
    public var address: String?
    /// Potluck: guests can add a dish of their own that isn't on the list.
    public var allowsExtras: Bool?
    /// Order together: the stage, pickup or delivery, the organizer's payment
    /// handles, and who has ordered.
    public var order: OrderInfo?

    public init(id: String, title: String, joinCode: String, createdBy: String,
                createdByName: String, createdAt: Date = Date(), closesAt: Date? = nil,
                mode: GroupMode, status: GroupStatus = .open, options: [GroupOption],
                winnerID: String? = nil, meetTime: Date? = nil, picksBy: [String: String]? = nil,
                note: String? = nil, area: GroupArea? = nil,
                asksRSVP: Bool? = nil, rsvpBy: Date? = nil, surprise: Bool? = nil,
                expectedCount: Int? = nil, groupFilters: GroupFilters? = nil,
                hosts: [String]? = nil, address: String? = nil, allowsExtras: Bool? = nil,
                order: OrderInfo? = nil) {
        self.id = id
        self.title = title
        self.joinCode = joinCode
        self.createdBy = createdBy
        self.createdByName = createdByName
        self.createdAt = createdAt
        self.closesAt = closesAt
        self.mode = mode
        self.status = status
        self.options = options
        self.winnerID = winnerID
        self.meetTime = meetTime
        self.picksBy = picksBy
        self.note = note
        self.area = area
        self.asksRSVP = asksRSVP
        self.rsvpBy = rsvpBy
        self.surprise = surprise
        self.expectedCount = expectedCount
        self.groupFilters = groupFilters
        self.hosts = hosts
        self.address = address
        self.allowsExtras = allowsExtras
        self.order = order
    }

    // MARK: Order together

    public var isOrder: Bool { mode == .order }
    /// Where the group is ordering from.
    public var orderPlace: GroupOption? { isOrder ? options.first : nil }
    public var orderStage: OrderStage { order?.stage ?? .collecting }
    /// Still taking orders: collecting, and the order-by time (if any) hasn't passed.
    public func takesOrders(now: Date = .now) -> Bool {
        guard isOrder, status == .open, orderStage == .collecting else { return false }
        if let closesAt, closesAt <= now { return false }
        return true
    }
    public func hasOrdered(_ userID: String) -> Bool { order?.ordered[userID] == true }

    // MARK: Potluck

    public var isPotluck: Bool { mode == .potluck }

    /// Once a potluck starts, the list is locked: nobody claims, gives back,
    /// or adds an extra (the Firestore rules agree). Hosts can still tidy it.
    public func potluckStarted(now: Date = .now) -> Bool {
        guard isPotluck, let meetTime else { return false }
        return meetTime <= now
    }

    /// Co-hosts besides the creator (empty when none).
    public var coHosts: [String] { hosts ?? [] }

    /// The creator or a co-host: can change the list and the details.
    public func isHost(_ userID: String) -> Bool { createdBy == userID || coHosts.contains(userID) }

    /// The address, trimmed, or nil when it's blank.
    public var trimmedAddress: String? {
        let text = address?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return text.isEmpty ? nil : text
    }

    /// Guests can bring something that isn't on the list.
    public var takesExtras: Bool { allowsExtras == true }

    /// Most co-hosts a potluck can have (the Firestore rules check the same).
    public static let maxCoHosts = 3
    /// Longest address the rules accept.
    public static let maxAddressLength = 200

    /// What "How many are eating?" allows (the Firestore rules check the same).
    public static let expectedCountRange = 2...30

    /// Plans that wait on everyone: votes and spins where people add picks.
    public var countsPeople: Bool { mode == .vote || (mode == .spin && !isSurprise) }

    /// How many people this plan is for, when known: the expected count, or
    /// more if more joined. Joins can only raise it, never lower it.
    public func headcount(joined: Int) -> Int? {
        guard countsPeople, status == .open, let expectedCount else { return nil }
        return max(expectedCount, joined)
    }

    /// People expected who haven't opened the link yet. Zero when unknown,
    /// and on a full wheel (nobody is waited on then).
    public func notJoinedYet(joined: Int) -> Int {
        guard countsPeople, status == .open, !(mode == .spin && options.count >= GroupSession.maxOptions) else { return 0 }
        return max(0, (expectedCount ?? 0) - joined)
    }

    /// "Surprise us": the wheel is places nearby, not everyone's picks.
    public var isSurprise: Bool { mode == .spin && surprise == true }

    /// The creator asked who's coming.
    public var hasRSVP: Bool { asksRSVP == true }

    /// People can still reply: RSVPs are on and the reply-by time (if any) hasn't passed.
    public var rsvpOpen: Bool {
        guard hasRSVP else { return false }
        guard let rsvpBy else { return true }
        return rsvpBy.timeIntervalSinceNow > 0
    }

    /// The note, trimmed, or nil when it's blank.
    public var trimmedNote: String? {
        let text = note?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return text.isEmpty ? nil : text
    }

    /// Longest note the creator can add.
    public static let maxNoteLength = 120

    public var winner: GroupOption? {
        guard let winnerID else { return nil }
        return options.first { $0.id == winnerID }
    }

    public func isOwned(by userID: String) -> Bool { createdBy == userID }

    /// The place this person added with their one pick, if any.
    public func pick(of userID: String) -> GroupOption? {
        if let id = picksBy?[userID], let option = options.first(where: { $0.id == id }) { return option }
        // Spin creators pick when they start the group.
        if mode == .spin { return options.first { $0.addedByID == userID } }
        return nil
    }

    /// Whether this person can still add a place: one pick each, except the
    /// creator of a vote, who can add up to the 12-place limit.
    /// A timed vote whose time is up (it stays "open" until someone locks it in).
    public var isTimeUp: Bool {
        guard status == .open, let closesAt else { return false }
        return closesAt.timeIntervalSinceNow <= 0
    }

    /// Votes and new places are accepted: open, and the timer (if any) hasn't run out.
    public var acceptsChanges: Bool { status == .open && !isTimeUp }

    /// The organizer's distance limit applies to this person's picks: in
    /// Spin our picks, everyone's; in a vote, everyone's but the organizer's
    /// (they set the list; the limit is for suggestions).
    public func limitsDistance(for userID: String) -> Bool {
        guard groupFilters?.maxMiles != nil, area != nil else { return false }
        if mode == .spin { return true }
        return mode == .vote && !isOwned(by: userID)
    }

    /// Why this person can't add this place ("no fast food", "over 5 mi away"), or nil.
    public func ruleOut(name: String, category: String, latitude: Double, longitude: Double, for userID: String) -> String? {
        if let rule = groupFilters?.rule(name: name, category: category) { return rule }
        guard limitsDistance(for: userID) else { return nil }
        return groupFilters?.distanceRule(latitude: latitude, longitude: longitude, area: area)
    }

    public func canAdd(userID: String) -> Bool {
        guard mode == .vote || mode == .spin, !isSurprise, acceptsChanges, options.count < GroupSession.maxOptions else { return false }
        if mode == .vote && isOwned(by: userID) { return true }
        return pick(of: userID) == nil
    }

    /// Most places a group can hold.
    public static let maxOptions = 12

    // MARK: Group blacklist

    /// Places someone in the group has blacklisted. They stay visible but
    /// can't win; nobody is told who blocked them.
    /// If every place is ruled out, nothing is (so the group isn't stuck);
    /// see `everythingRuledOut` to tell people why.
    public func ruledOutIDs(members: [GroupMember]) -> Set<String> {
        let blocked = blockedOptionIDs(members: members)
        return blocked.count == options.count ? [] : blocked
    }

    /// True when someone's blacklist covers every place in the group.
    public func everythingRuledOut(members: [GroupMember]) -> Bool {
        !options.isEmpty && blockedOptionIDs(members: members).count == options.count
    }

    private func blockedOptionIDs(members: [GroupMember]) -> Set<String> {
        let blocked = Set(members.flatMap { $0.blockedHashes ?? [] })
        var ids = filteredOutIDs
        guard !blocked.isEmpty else { return ids }
        ids.formUnion(options.map(\.id).filter { blocked.contains(GroupBlacklist.hash(placeID: $0, sessionID: id)) })
        return ids
    }

    /// Places that break the group's filters (picked on an older app or a
    /// stale web page). Ruled out like blacklisted places.
    public var filteredOutIDs: Set<String> {
        guard let groupFilters, groupFilters.isActive else { return [] }
        return Set(options.filter { groupFilters.rule(name: $0.name, category: $0.category) != nil }.map(\.id))
    }

    /// The group's filters' reason this place can't be added ("no fast food"), or nil.
    public func filterRule(for place: Place) -> String? {
        guard mode == .vote || mode == .spin, !isSurprise else { return nil }
        return groupFilters?.rule(name: place.name, category: place.category)
    }

    /// The vote leader among places that can still win (nil if tied or no votes).
    public func eligibleLeader(votes: [GroupVote], ruledOut: Set<String>) -> String? {
        Tally(options: eligibleOptions(ruledOut: ruledOut), votes: votes).leader
    }

    /// The places that can win: everything not ruled out (or everything, if
    /// the whole list is ruled out, so there's always an answer).
    public func eligibleOptions(ruledOut: Set<String>) -> [GroupOption] {
        let eligible = options.filter { !ruledOut.contains($0.id) }
        return eligible.isEmpty ? options : eligible
    }

    /// The winner: most votes (a random pick among tied places) or a random
    /// spin, skipping ruled-out places. A vote with no votes picks at random.
    /// Truly random, so spinning again after reopening can land somewhere new.
    public func pickWinner(votes: [GroupVote], ruledOut: Set<String> = []) -> String? {
        var generator = SystemRandomNumberGenerator()
        return pickWinner(votes: votes, ruledOut: ruledOut, using: &generator)
    }

    public func pickWinner<G: RandomNumberGenerator>(votes: [GroupVote], ruledOut: Set<String> = [],
                                                     using generator: inout G) -> String? {
        let eligible = eligibleOptions(ruledOut: ruledOut)
        switch mode {
        case .vote:
            let leaders = Tally(options: eligible, votes: votes).leaders
            if !leaders.isEmpty { return leaders.randomElement(using: &generator) }
            return eligible.randomElement(using: &generator)?.id
        case .spin:
            return eligible.randomElement(using: &generator)?.id
        case .plan:
            return options.first?.id
        case .potluck, .order:
            return nil
        }
    }

    // MARK: Spin progress

    /// In a spin, the members who haven't added their pick yet. Once the
    /// wheel is full nobody else can add one, so nobody is waited on.
    public func waitingOnPicks(members: [GroupMember]) -> [GroupMember] {
        guard mode == .spin, !isSurprise, options.count < GroupSession.maxOptions else { return [] }
        return members.filter { pick(of: $0.id) == nil }
    }
}

/// Shares blacklists with a group without listing them in the open: each
/// blacklisted place ID is hashed together with the session ID, so the same
/// place looks different in every group. It keeps lists from being read at a
/// glance; it isn't strong secrecy (someone could hash nearby places to guess).
/// Must match `blockedHash` in web/public/app.js.
public enum GroupBlacklist {
    public static func hash(placeID: String, sessionID: String) -> String {
        let digest = SHA256.hash(data: Data("\(sessionID)|\(placeID)".utf8))
        return digest.prefix(8).map { String(format: "%02x", $0) }.joined()
    }

    /// A member's hashes for this group, capped so the document stays small.
    public static func hashes(placeIDs: [String], sessionID: String, limit: Int = 300) -> [String] {
        Array(placeIDs.prefix(limit)).map { hash(placeID: $0, sessionID: sessionID) }
    }
}

/// One person's vote. Stored one per person, so voting again replaces it.
public struct GroupVote: Codable, Hashable, Sendable {
    public var voterID: String
    public var voterName: String
    public var optionID: String
    public var votedAt: Date?

    public init(voterID: String, voterName: String, optionID: String, votedAt: Date? = nil) {
        self.voterID = voterID
        self.voterName = voterName
        self.optionID = optionID
        self.votedAt = votedAt
    }
}

/// One person's answer to an "I'll pick" plan. Stored one per person
/// (sessions/{id}/rsvps/{uid}), so answering again replaces it.
public struct GroupRSVP: Codable, Hashable, Identifiable, Sendable {
    public var userID: String
    public var name: String
    public var going: Bool
    /// People they're bringing (0–`GroupRSVP.maxGuests`), when going.
    public var guests: Int
    public var answeredAt: Date?

    public var id: String { userID }

    public static let maxGuests = 4

    public init(userID: String, name: String, going: Bool, guests: Int = 0, answeredAt: Date? = nil) {
        self.userID = userID
        self.name = name
        self.going = going
        self.guests = going ? min(max(guests, 0), Self.maxGuests) : 0
        self.answeredAt = answeredAt
    }
}

/// The headcount for a plan: "6 coming (4 + 2 guests) · 1 can't".
public struct RSVPCount: Equatable, Sendable {
    public let going: [GroupRSVP]
    public let notGoing: [GroupRSVP]

    /// `creatorID` counts as coming (they made the plan) unless they said otherwise.
    public init(_ rsvps: [GroupRSVP], creatorID: String? = nil, creatorName: String? = nil) {
        var all = rsvps
        if let creatorID, !rsvps.contains(where: { $0.userID == creatorID }) {
            all.append(GroupRSVP(userID: creatorID, name: creatorName ?? "Organizer", going: true))
        }
        going = all.filter(\.going).sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
        notGoing = all.filter { !$0.going }.sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
    }

    public var people: Int { going.count }
    public var guests: Int { going.reduce(0) { $0 + $1.guests } }
    /// The number to book for.
    public var total: Int { people + guests }

    /// "6 coming (4 + 2 guests) · 1 can’t make it".
    public var summary: String {
        var text = "\(total) coming"
        if guests > 0 { text += " (\(people) + \(guests) guest\(guests == 1 ? "" : "s"))" }
        if !notGoing.isEmpty { text += " · \(notGoing.count) can’t make it" }
        return text
    }
}

public struct GroupMember: Codable, Hashable, Identifiable, Sendable {
    public var id: String
    public var name: String
    public var joinedAt: Date?
    /// This person's blacklisted places, scrambled per group (see
    /// `GroupBlacklist`). Nil for web voters and older app versions.
    public var blockedHashes: [String]?
    /// Potlucks (1.4): when this person wants reminders ("both", "day", "soon", "off"). Nil: both.
    public var remind: String?

    public init(id: String, name: String, joinedAt: Date? = nil, blockedHashes: [String]? = nil, remind: String? = nil) {
        self.id = id
        self.name = name
        self.joinedAt = joinedAt
        self.blockedHashes = blockedHashes
        self.remind = remind
    }

    public var reminder: PotluckReminder { remind.flatMap(PotluckReminder.init(rawValue:)) ?? .both }
}

/// When someone wants potluck reminders (1.4). The server sends one about a
/// day before and one about 2 hours before, each listing what you're bringing.
public enum PotluckReminder: String, CaseIterable, Sendable {
    case both, day, soon, off

    /// For the menu: "The day before and 2 hours before".
    public var label: String {
        switch self {
        case .both: return "The day before and 2 hours before"
        case .day: return "The day before"
        case .soon: return "2 hours before"
        case .off: return "No reminders"
        }
    }

    /// For the card: "Remind me the day before and 2 hours before".
    public var line: String {
        switch self {
        case .both: return "Reminders the day before and 2 hours before"
        case .day: return "Reminder the day before"
        case .soon: return "Reminder 2 hours before"
        case .off: return "No reminders"
        }
    }
}

// MARK: - On my way (1.1)

/// One person's "On my way": an arrival time and a status, never a
/// location. Stored one per person at sessions/{id}/eta/{uid}; deleted with
/// the plan (and by the server a couple of hours after the meet time).
public struct GroupETA: Codable, Hashable, Identifiable, Sendable {
    public enum Status: String, Codable, Sendable {
        case onTheWay, late, arrived
    }

    public var userID: String
    public var name: String
    /// When they expect to get there. Nil for "Running late · I'll text you".
    public var eta: Date?
    /// "7:05 PM" in their time zone, for the server's push text.
    public var etaLabel: String?
    public var leftAt: Date?
    public var status: Status
    /// "Running late": +10, +15, or +30 minutes.
    public var lateMinutes: Int?
    /// "text": running late, will text.
    public var lateNote: String?

    public var id: String { userID }

    /// The "Running late" choices, in minutes.
    public static let lateChoices = [10, 15, 30]

    public init(userID: String, name: String, eta: Date?, etaLabel: String? = nil, leftAt: Date? = nil,
                status: Status, lateMinutes: Int? = nil, lateNote: String? = nil) {
        self.userID = userID
        self.name = name
        self.eta = eta
        self.etaLabel = etaLabel
        self.leftAt = leftAt
        self.status = status
        self.lateMinutes = lateMinutes
        self.lateNote = lateNote
    }

    /// "Sam ~7:05", "Sam arrived", "Sam ~15 min late", "Sam running late".
    public func short(time: (Date) -> String) -> String {
        let first = name.split(separator: " ").first.map(String.init) ?? name
        switch status {
        case .arrived: return "\(first) arrived"
        case .late:
            if let lateMinutes { return "\(first) ~\(lateMinutes) min late" }
            if let eta { return "\(first) late, ~\(time(eta))" }
            return "\(first) running late"
        case .onTheWay:
            if let eta { return "\(first) ~\(time(eta))" }
            return "\(first) on the way"
        }
    }
}

/// "Sam ~7:05 · Alex ~7:12 · Jo hasn't left": who's on the way, then
/// members who haven't shared yet. You show as "you".
public enum ArrivalBoard {
    public static func line(etas: [GroupETA], members: [GroupMember], me: String?,
                            time: (Date) -> String) -> String? {
        let sorted = etas.sorted { a, b in
            // Arrived first, then by arrival time; unknown times last.
            if (a.status == .arrived) != (b.status == .arrived) { return a.status == .arrived }
            return (a.eta?.timeIntervalSinceReferenceDate ?? .greatestFiniteMagnitude)
                < (b.eta?.timeIntervalSinceReferenceDate ?? .greatestFiniteMagnitude)
        }
        var parts = sorted.map { eta -> String in
            if eta.userID == me {
                var mine = eta
                mine.name = "You"
                return mine.short(time: time)
            }
            return eta.short(time: time)
        }
        let shared = Set(etas.map(\.userID))
        let notYet = members.filter { !shared.contains($0.id) }
            .map { $0.id == me ? "you" : ($0.name.split(separator: " ").first.map(String.init) ?? $0.name) }
        if !notYet.isEmpty {
            parts.append(notYet == ["you"] ? "you haven’t left"
                         : notYet.count == 1 ? "\(notYet[0]) hasn’t left"
                         : notYet.count <= 3 ? "\(notYet.joined(separator: ", ")) haven’t left"
                         : "\(notYet.count) haven’t left")
        }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }
}
