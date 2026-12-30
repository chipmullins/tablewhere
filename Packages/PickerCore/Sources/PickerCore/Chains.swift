import Foundation

/// Chains, for "Local spots only" (1.5).
///
/// The list comes from the cuisine data (`chains.json`, rebuilt monthly by
/// tools/fsq: names at 10 or more US places that share their own website).
/// The app loads it at launch. The big chains are built in as well
/// (`sitDown`, plus the fast-food and coffee lists), so the filter works
/// before that list loads, offline, or if it was never published. Same rules
/// as Kotlin `Chains` and web `isChain`.
public enum Chains {
    /// Well-known sit-down chains. They match at the start of a name, so leave
    /// out names a local place could share ("Village Inn", "Melting Pot").
    /// web/tools/make-food-filters.mjs copies this list to the web and Android.
    public static let sitDown: [String] = [
        // Bar and grill.
        "chilis", "applebees", "tgi fridays", "t g i fridays", "tgif", "ruby tuesday", "red robin",
        "buffalo wild wings", "bw3", "hooters", "twin peaks", "ocharleys", "o charleys",
        "cheddars", "bjs restaurant", "bjs brewhouse", "yard house", "houlihans",
        "bennigans", "ninety nine restaurant", "99 restaurants", "millers ale house", "old chicago",
        "world of beer", "beef o bradys", "wild wing cafe", "dave and busters", "chuck e cheese", "chuck e cheeses",
        "topgolf", "top golf", "hard rock cafe", "rainforest cafe", "planet hollywood", "hopdoddy",
        // Steak, barbecue, seafood.
        "texas roadhouse", "longhorn steakhouse", "long horn steakhouse", "outback steakhouse", "outback",
        "logans roadhouse", "lone star steakhouse", "saltgrass", "black angus steakhouse", "sizzler",
        "ruths chris", "mortons the steakhouse", "flemings prime steakhouse", "capital grille", "ocean prime",
        "texas de brazil", "fogo de chao", "famous daves", "sonnys bbq", "dickeys barbecue", "smokey bones",
        "city barbeque", "mission bbq", "red lobster", "bonefish grill", "joes crab shack", "bubba gump",
        "legal sea foods", "mccormick and schmicks", "eddie vs prime seafood",
        // Italian and pizza.
        "olive garden", "carrabbas", "maggianos", "romanos macaroni grill", "macaroni grill", "buca di beppo",
        "bravo italian", "brio italian", "johnny carinos", "north italia", "bertuccis", "california pizza kitchen",
        "mellow mushroom", "uno pizzeria", "pizzeria uno", "giordanos", "round table pizza",
        // Mexican and Tex-Mex.
        "chuys", "on the border mexican", "abuelos", "chevys fresh mex", "el torito",
        "uncle julios", "torchys tacos",
        // Asian.
        "pf changs", "p f changs", "benihana", "kona grill", "genghis grill", "huhot", "hu hot",
        // Breakfast, diners, family.
        "cracker barrel", "ihop", "waffle house", "dennys", "bob evans", "first watch", "another broken egg",
        "huddle house", "perkins restaurant", "perkins american", "village inn restaurant", "friendlys",
        "shoneys", "frischs", "big boy restaurant", "bobs big boy", "black bear diner", "marie callenders",
        "mimis cafe", "coras breakfast", "eggs up grill", "ruby slipper cafe", "snooze an am eatery",
        "metro diner", "silver diner", "johnny rockets", "cheesecake factory", "seasons 52", "bahama breeze",
        "coopers hawk", "true food kitchen", "cheeseburger in paradise",
        // Buffets.
        "ponderosa steakhouse", "old country buffet", "hometown buffet", "sweet tomatoes", "souplantation",
    ]

    private static let builtIn = Set((FastFood.chains + CoffeeAndSweets.chains + sitDown).map(key))

    /// How chain names are compared: like `FastFood.normalize`, and also
    /// ignoring accents, every kind of apostrophe, and a leading "The".
    static func key(_ name: String) -> String {
        var plain = name.folding(options: .diacriticInsensitive, locale: nil)
        for mark in ["\u{2018}", "\u{02BC}", "\u{2032}", "`", "\u{00B4}"] { plain = plain.replacingOccurrences(of: mark, with: "'") }
        let n = FastFood.normalize(plain)
        return n.hasPrefix("the ") ? String(n.dropFirst(4)) : n
    }

    private static let lock = NSLock()
    private static var loaded: Set<String> = []

    /// The chain names in use (normalized like `FastFood.normalize`).
    public static var names: Set<String> {
        get { lock.lock(); defer { lock.unlock() }; return loaded }
        set { lock.lock(); loaded = newValue; lock.unlock() }
    }

    /// A chain: a built-in one, or a name on the list, alone or
    /// followed by more words ("Olive Garden Italian Restaurant").
    public static func isChain(_ name: String, in list: Set<String>? = nil) -> Bool {
        let chains = list ?? names
        let words = key(name).split(separator: " ")
        for count in stride(from: words.count, through: 1, by: -1) {
            let prefix = words.prefix(count).joined(separator: " ")
            if builtIn.contains(prefix) { return true }
            // One short word ("pho", "taco") is too general to call a prefix a chain.
            if count < words.count && prefix.count < 4 { continue }
            if chains.contains(prefix) { return true }
        }
        return false
    }

    /// Reads `chains.json` ({"v":1,"names":[...]}), or nil if it isn't that.
    public static func parse(_ data: Data) -> Set<String>? {
        guard let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              (object["v"] as? Int) == 1,
              let names = object["names"] as? [String] else { return nil }
        return Set(names.map(key).filter { $0.count >= 3 })
    }
}
