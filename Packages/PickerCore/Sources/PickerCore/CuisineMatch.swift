import Foundation

/// A place from the Foursquare cuisine tiles (Foursquare OS Places, Apache 2.0).
public struct FoursquarePlace: Sendable, Equatable {
    public let name: String
    public let latitude: Double
    public let longitude: Double
    /// One of the app's cuisine labels, or nil.
    public let label: String?
    /// Foursquare files it as fast food.
    public let fastFood: Bool

    public init(name: String, latitude: Double, longitude: Double, label: String?, fastFood: Bool) {
        self.name = name
        self.latitude = latitude
        self.longitude = longitude
        self.label = label
        self.fastFood = fastFood
    }
}

/// Matching our Apple results to Foursquare places, and the label that wins.
/// Same rules as web/public/fsq-match.js (tested in tools/fsq) and Kotlin
/// `CuisineMatch`; keep the three in step.
public enum CuisineMatch {
    /// Same name or whole-word prefix (`PlaceNameMatch`): up to this far apart.
    public static let nameMeters = 150.0
    /// "Most of the words match": must be this close.
    public static let fuzzyMeters = 60.0

    public enum Strength: Sendable { case name, fuzzy }

    // Words that say what kind of place it is, not which one it is.
    static let filler: Set<String> = ["restaurant", "restaurants", "grill", "bar", "and", "cafe", "kitchen", "eatery",
                                      "co", "company", "inc", "llc", "lexington", "ky", "of", "at", "on", "express"]

    static func words(_ name: String) -> [String] {
        PlaceNameMatch.normalize(name).split(separator: " ").map { String($0) }.filter { !filler.contains($0) }
    }

    /// Share of the shorter name's meaningful words found in the other name (0…1).
    public static func wordOverlap(_ a: String, _ b: String) -> Double {
        let x = words(a), y = Set(words(b))
        let shorter = x.count <= y.count ? x : Array(y)
        let other = x.count <= y.count ? y : Set(x)
        guard !shorter.isEmpty else { return 0 }
        return Double(shorter.filter { other.contains($0) }.count) / Double(shorter.count)
    }

    /// How strongly two names say "same place", or nil.
    public static func strength(_ a: String, _ b: String) -> Strength? {
        if PlaceNameMatch.same(a, b) { return .name }
        let x = words(a), y = words(b)
        if !x.isEmpty, !y.isEmpty, x == y { return .name }   // "Joe's Grill" = "Joe's"
        // Two or more words, so "Joe's Pizza" isn't "Joe's Grill".
        if wordOverlap(a, b) >= 0.67, min(x.count, y.count) >= 2 { return .fuzzy }
        return nil
    }

    public static func meters(_ lat1: Double, _ lon1: Double, _ lat2: Double, _ lon2: Double) -> Double {
        let r = 6_371_000.0, toR = Double.pi / 180
        let dLat = (lat2 - lat1) * toR, dLon = (lon2 - lon1) * toR
        let h = pow(sin(dLat / 2), 2) + cos(lat1 * toR) * cos(lat2 * toR) * pow(sin(dLon / 2), 2)
        return 2 * r * asin(min(1, sqrt(h)))
    }

    /// The Foursquare place that is this one: strong name matches first, then the closest.
    public static func bestMatch(name: String, latitude: Double, longitude: Double,
                                 in candidates: [FoursquarePlace]) -> FoursquarePlace? {
        var best: FoursquarePlace?
        var bestRank = Double.infinity
        for c in candidates {
            guard let s = strength(name, c.name) else { continue }
            let m = meters(latitude, longitude, c.latitude, c.longitude)
            guard m <= (s == .name ? nameMeters : fuzzyMeters) else { continue }
            let rank = (s == .name ? 0 : 1_000_000) + m
            if rank < bestRank { best = c; bestRank = rank }
        }
        return best
    }

    /// Labels Foursquare never replaces: Apple's own categories and diets.
    public static let keep: Set<String> = ["Café", "Bakery", "Brewery", "Winery", "Bar", "Market", "Vegetarian", "Vegan", "Gluten-free"]
    /// Name labels that describe the format, not the food.
    static let format: Set<String> = ["Fast food", "Buffet"]

    /// The label a result should show once matched, or nil to keep its own.
    /// Kept: Apple's own category (café, bakery…), a diet, and a cuisine the
    /// name itself gives ("Taqueria" → Mexican). Everything else is a guess
    /// and Foursquare wins: "Restaurant", "Fast food", "Buffet", and labels
    /// from the app's word searches (Apple returns an Italian place for
    /// "chicken"). Foursquare's fast-food places become "Fast food" so "No
    /// fast food" leaves them out, unless the chain list already catches the
    /// name (Taco Bell is Mexican).
    public static func relabel(name: String, category: String, match: FoursquarePlace?) -> String? {
        guard let match, !keep.contains(category) else { return nil }
        if let fromName = CuisineLabel.guess(name: name), fromName == category, !format.contains(fromName) { return nil }
        // A local place whose own name says "fast food" stays fast food
        // ("Grimes's Fast Food" isn't "Latin"); chains keep their cuisine.
        if FastFood.isFastFood(name) && !FastFood.isKnownChain(name) {
            return category == "Fast food" ? nil : "Fast food"
        }
        let wanted: String?
        if match.fastFood && !FastFood.isFastFood(name) {
            wanted = "Fast food"
        } else {
            wanted = match.label ?? (match.fastFood ? "Fast food" : nil)
        }
        guard let wanted, wanted != category else { return nil }
        return wanted
    }

    /// Tiles are 0.1° squares named by their south-west corner in tenths: "380_-846".
    public static func tileKeys(south: Double, west: Double, north: Double, east: Double) -> [String] {
        var keys: [String] = []
        let a0 = Int((south * 10).rounded(.down)), a1 = Int((north * 10).rounded(.down))
        let o0 = Int((west * 10).rounded(.down)), o1 = Int((east * 10).rounded(.down))
        guard a0 <= a1, o0 <= o1 else { return [] }
        for a in a0...a1 { for o in o0...o1 { keys.append("\(a)_\(o)") } }
        return keys
    }
}

/// A grid so matching a search against thousands of Foursquare places is quick.
public struct FoursquareGrid: Sendable {
    static let cell = 0.005
    private let cells: [String: [FoursquarePlace]]

    public init(_ places: [FoursquarePlace]) {
        var cells: [String: [FoursquarePlace]] = [:]
        for p in places { cells[Self.key(p.latitude, p.longitude), default: []].append(p) }
        self.cells = cells
    }

    public var isEmpty: Bool { cells.isEmpty }

    /// Every place's name, once each (for `NameSearch.respell`).
    public var names: [String] { Set(cells.values.joined().map(\.name)).sorted() }

    static func key(_ lat: Double, _ lon: Double) -> String {
        "\(Int((lat / cell).rounded(.down))):\(Int((lon / cell).rounded(.down)))"
    }

    public func near(latitude: Double, longitude: Double) -> [FoursquarePlace] {
        let r = Int((latitude / Self.cell).rounded(.down)), c = Int((longitude / Self.cell).rounded(.down))
        var out: [FoursquarePlace] = []
        for dr in -1...1 { for dc in -1...1 { out += cells["\(r + dr):\(c + dc)"] ?? [] } }
        return out
    }
}
