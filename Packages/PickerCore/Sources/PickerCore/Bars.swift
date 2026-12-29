import Foundation

/// Bars (1.5): Apple's Nightlife places, labeled "Bar". Searches bring a few
/// back, and they're hidden until you turn Bars on (`Randomizer.Rules.includeBars`).
/// A name search still finds one. Same rules as Kotlin `Bars` and web `isBar`.
public enum Bars {
    /// The label search gives a place from Apple's Nightlife category.
    public static let label = "Bar"

    public static func isBar(category: String) -> Bool { category == label }

    /// Nightlife that isn't somewhere to meet friends: dropped from searches entirely.
    static let leftOut: [String] = [
        "gentlemens club", "gentleman s club", "gentlemen s club", "strip club", "cabaret", "adult",
        "smoke shop", "vape", "hookah lounge", "dispensary",
    ]

    public static func isLeftOut(name: String) -> Bool {
        let n = " " + FastFood.normalize(name) + " "
        return leftOut.contains { n.contains(" " + $0 + " ") }
    }
}
