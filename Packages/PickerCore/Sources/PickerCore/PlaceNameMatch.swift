import Foundation

/// Is this Apple Maps result the same restaurant as one of ours?
///
/// Saved places keep only a name and coordinates (see `Place.makeID`), so to
/// show Apple's place card we search Apple by name nearby and take the closest
/// result whose name matches. "McDonald's" matches "McDonalds", "The Sora
/// Ramen" matches "Sora Ramen", and "Sora Ramen" matches "Sora Ramen - Hamburg".
/// Same rules as `sameName` in web/public/place-card.js and mapkit.html.
public enum PlaceNameMatch {
    /// Results farther than this from our coordinate aren't the same place.
    public static let maxMeters = 150.0

    public static func same(_ a: String, _ b: String) -> Bool {
        let x = normalize(a), y = normalize(b)
        guard !x.isEmpty, !y.isEmpty else { return false }
        if x == y { return true }
        let (short, long) = x.count <= y.count ? (x, y) : (y, x)
        // A whole-word prefix only, and not tiny ("Taco" isn't "Taco Bell").
        guard short.count >= 5 else { return false }
        return long.hasPrefix(short + " ")
    }

    /// Lowercased, no accents or punctuation, "&" as "and", no leading "the".
    public static func normalize(_ name: String) -> String {
        var text = name.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: Locale(identifier: "en_US_POSIX"))
        text = text.replacingOccurrences(of: "&", with: " and ")
        text = text.replacingOccurrences(of: "'", with: "").replacingOccurrences(of: "\u{2019}", with: "")
        let words = text.unicodeScalars
            .map { CharacterSet.alphanumerics.contains($0) ? Character($0) : " " }
            .split(separator: " ")
            .map { String($0) }
        let trimmed = words.first == "the" && words.count > 1 ? Array(words.dropFirst()) : words
        return trimmed.joined(separator: " ")
    }
}
