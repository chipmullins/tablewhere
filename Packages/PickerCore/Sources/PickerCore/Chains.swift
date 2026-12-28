import Foundation

/// Chains, for "Local spots only" (1.5).
///
/// The list comes from the cuisine data (`chains.json`, rebuilt monthly by
/// tools/fsq: names at 10 or more US places that share their own website).
/// The app loads it at launch; until then, or offline, only the fast-food
/// chains are known. Same rules as Kotlin `Chains` and web `isChain`.
public enum Chains {
    private static let lock = NSLock()
    private static var loaded: Set<String> = []

    /// The chain names in use (normalized like `FastFood.normalize`).
    public static var names: Set<String> {
        get { lock.lock(); defer { lock.unlock() }; return loaded }
        set { lock.lock(); loaded = newValue; lock.unlock() }
    }

    /// A chain: a known fast-food chain, or a name on the list, alone or
    /// followed by more words ("Olive Garden Italian Restaurant").
    public static func isChain(_ name: String, in list: Set<String>? = nil) -> Bool {
        if FastFood.isKnownChain(name) { return true }
        let chains = list ?? names
        guard !chains.isEmpty else { return false }
        let words = FastFood.normalize(name).split(separator: " ")
        guard !words.isEmpty else { return false }
        for count in stride(from: words.count, through: 1, by: -1) {
            let prefix = words.prefix(count).joined(separator: " ")
            // One short word ("pho", "taco") is too general to call a prefix a chain.
            if count < words.count && prefix.count < 4 { break }
            if chains.contains(prefix) { return true }
        }
        return false
    }

    /// Reads `chains.json` ({"v":1,"names":[...]}), or nil if it isn't that.
    public static func parse(_ data: Data) -> Set<String>? {
        guard let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              (object["v"] as? Int) == 1,
              let names = object["names"] as? [String] else { return nil }
        return Set(names.map { FastFood.normalize($0) }.filter { $0.count >= 3 })
    }
}
