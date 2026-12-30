import Foundation

/// The search box's own rules, on top of Apple's results: the name you typed
/// comes first, and a misspelling gets a second try with the right spelling.
/// Same rules as web/public/name-search.js and Kotlin `NameSearch`; keep the
/// three in step.
public enum NameSearch {
    private static func list(_ text: String) -> [String] {
        text.split(whereSeparator: \.isWhitespace).map { String($0) }
    }

    /// Foods and kinds of place people search for, and get misspelled ("resturant").
    static let foods: [String] = list("""
        taco tacos burrito burritos quesadilla pizza burger burgers sushi ramen noodle noodles dumplings
        thai chinese mexican italian indian japanese korean vietnamese greek mediterranean american cuban peruvian
        seafood steak steaks steakhouse chicken wings barbecue breakfast brunch lunch dinner bakery donut donuts
        doughnut doughnuts bagel bagels coffee dessert desserts sandwich sandwiches salad salads buffet diner brewery
        winery vegan vegetarian falafel shawarma kebab hibachi pasta spaghetti pancakes waffles lobster oysters
        smoothie smoothies gelato restaurant restaurants
        """)
    /// Those, and other words that describe what you want rather than name a place.
    static let craving: Set<String> = Set(foods + list("""
        food foods place places eat eats best good great top new near nearby me my in the and a to for with
        open now late night fast quick cheap fancy local spicy healthy family kid kids friendly date romantic outdoor
        patio rooftop seating live music bar bars pub grill deli sub subs cafe tea boba beer wine cocktail cocktails
        drink drinks juice ice cream hot dog dogs fish crab shrimp poke bbq pho gyro gyros curry soup chili crepe
        crepes pita tapas dim sum wok halal kosher gluten free latin southern soul cajun texmex tex mex bowl bowls
        rice egg eggs wing pie pies cake cakes dine dining takeout delivery drive thru
        """))
    /// Words that don't help find a name ("malones restaurant near me").
    private static let extra: Set<String> = ["restaurant", "restaurants", "near", "nearby", "me"]

    static func words(_ text: String) -> [String] {
        PlaceNameMatch.normalize(text).split(separator: " ").map { String($0) }
    }

    private static func nameWords(_ query: String) -> [String] {
        let all = words(query), kept = all.filter { !extra.contains($0) }
        return kept.isEmpty ? all : kept
    }

    /// "tacos", "late night pizza": a craving, not a place's name. Those stay nearest first.
    public static func isCraving(_ query: String) -> Bool {
        let w = words(query)
        return !w.isEmpty && w.allSatisfy { craving.contains($0) }
    }

    /// The name has what was typed: "pf chang" → "P.F. Chang's", "cane" → "Raising Cane's".
    public static func matches(_ name: String, query: String) -> Bool {
        let q = nameWords(query), n = words(name)
        guard !q.isEmpty, !n.isEmpty else { return false }
        let typed = q.joined()
        if n.indices.contains(where: { n[$0...].joined().hasPrefix(typed) }) { return true }
        return q.count > 1 && q.allSatisfy { x in n.contains { $0.hasPrefix(x) } }
    }

    /// Letters that differ (a swap of two neighbors counts once), or more than `max`.
    static func edits(_ x: String, _ y: String, max: Int) -> Int {
        let a = Array(x), b = Array(y)
        guard abs(a.count - b.count) <= max else { return max + 1 }
        guard !a.isEmpty, !b.isEmpty else { return Swift.max(a.count, b.count) }
        var before: [Int] = []
        var last = Array(0...b.count)
        for i in 1...a.count {
            var row = [i]
            for j in 1...b.count {
                var d = min(last[j] + 1, row[j - 1] + 1, last[j - 1] + (a[i - 1] == b[j - 1] ? 0 : 1))
                if i > 1, j > 1, a[i - 1] == b[j - 2], a[i - 2] == b[j - 1] { d = min(d, before[j - 2] + 1) }
                row.append(d)
            }
            before = last
            last = row
        }
        return last[b.count]
    }

    /// How many wrong letters still count as a misspelling: none under 4 letters, 1, then 2 from 7.
    private static func allowed(_ typed: String) -> Int {
        typed.count < 4 ? 0 : typed.count < 7 ? 1 : 2
    }

    /// Two wrong letters, in a short word or with the first one wrong: a different word.
    private static func stretch(_ typed: String, _ word: String, _ d: Int) -> Bool {
        d == 2 && (word.count < 8 || word.first != typed.first)
    }

    private struct Close { let text: String; let edits: Int; let start: Int }

    /// The part of `name` that looks like a misspelled `typed`, or nil.
    private static func closest(_ name: String, _ typed: String) -> Close? {
        let most = allowed(typed)
        guard most > 0 else { return nil }
        let n = words(name)
        var best: Close?
        for start in n.indices {
            var joined = ""
            for end in start..<n.count {
                joined += n[end]
                if joined.count > typed.count + most { break }
                let d = edits(typed, joined, max: most)
                // Two wrong letters is a stretch: only in longer words with the first letter right.
                if d > most || stretch(typed, joined, d) { continue }
                if d < (best?.edits ?? Int.max) {
                    best = Close(text: n[start...end].joined(separator: " "), edits: d, start: start)
                }
            }
        }
        return best
    }

    /// The name is one misspelling away from what was typed.
    public static func soundsLike(_ name: String, query: String) -> Bool {
        closest(name, nameWords(query).joined()) != nil
    }

    /// The name you typed first, then close spellings, then the rest; nearest
    /// first within each. A craving is only ever nearest first.
    /// `places` must already be nearest first.
    public static func rank(_ places: [Place], query: String) -> [Place] {
        if isCraving(query) { return places }
        var tiers: [[Place]] = [[], [], []]
        for place in places {
            tiers[matches(place.name, query: query) ? 0 : soundsLike(place.name, query: query) ? 1 : 2].append(place)
        }
        return Array(tiers.joined())
    }

    /// Worth looking for another spelling: nothing Apple found is what was typed.
    public static func needsSpelling(_ places: [Place], query: String) -> Bool {
        !isCraving(query) && nameWords(query).joined().count >= 4
            && !places.contains { matches($0.name, query: query) || soundsLike($0.name, query: query) }
    }

    /// Another spelling to search for. `isName`: a place's name, not a food.
    public struct Respelling: Equatable, Sendable {
        public let query: String
        public let isName: Bool
    }

    /// What a misspelling probably meant, or nil. `names`: restaurants around
    /// here first, then chains. Nil when one of them is what was typed: that's
    /// a real place, just not one Apple has here.
    public static func respell(_ query: String, names: [String]) -> Respelling? {
        let typed = nameWords(query).joined()
        var best: Close?
        for name in names {
            if matches(name, query: query) { return nil }
            guard let c = closest(name, typed) else { continue }
            if let b = best {
                if c.edits < b.edits || (c.edits == b.edits && c.start == 0 && b.start > 0) { best = c }
            } else {
                best = c
            }
        }
        // "mexcian resturant": each word fixed on its own.
        var changed = 0
        var fixed: [String] = []
        for w in words(query) {
            if craving.contains(w) { fixed.append(w); continue }
            let most = allowed(w)
            var word: String?
            var off = most + 1
            for f in foods {
                let d = edits(w, f, max: most)
                if d < off, !stretch(w, f, d) { word = f; off = d }
            }
            guard let word else { fixed = []; break }
            changed += off
            fixed.append(word)
        }
        let foodSet = Set(foods)
        if fixed.contains(where: { foodSet.contains($0) }), fixed.count > 1 || changed <= (best?.edits ?? Int.max) {
            return Respelling(query: fixed.joined(separator: " "), isName: false)
        }
        return best.map { Respelling(query: $0.text, isName: true) }
    }

    /// A name search can wander to another city: with something within 25
    /// miles, places over 40 miles away are dropped.
    public static func dropFarOff(_ places: [Place]) -> [Place] {
        places.contains { $0.distanceMiles <= 25 } ? places.filter { $0.distanceMiles <= 40 } : places
    }
}
