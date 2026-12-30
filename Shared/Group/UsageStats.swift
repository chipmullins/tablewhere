import Foundation
import FirebaseFirestore

/// What ForkRoad counts. Matches `statFields()` in web/firestore.rules and
/// the stats page (web/public/stats.js).
enum UsageStat: String {
    case activeDevices, newDevices, spins, groupsVote, groupsSpin, groupsPlan, groupsPotluck, groupsOrder, rsvps, groupPicks, customPlaces
    case eatInSpins, onMyWay, runningLate, tourFinished, tourSkipped
    // 1.5: which platform, and whether new devices come back (day 1, 7 and 30).
    case activeIos, newIos, returnD1, returnD7, returnD30
}

/// Anonymous daily usage counts for the private stats page: one number per thing
/// per day (stats/{yyyy-mm-dd}), nothing else. No names, places, locations,
/// or IDs are stored, and nothing links a count to a person or device.
/// Days are UTC. Turn off in Settings → Share anonymous usage counts.
@MainActor
enum UsageStats {
    private static let onKey = "stats.on"
    private static let lastActiveKey = "stats.lastActiveDay"
    private static let everActiveKey = "stats.everActive"
    /// The UTC day this device was first counted (only for devices new since 1.5).
    private static let firstDayKey = "stats.firstDay"

    static var isOn: Bool {
        get { SharedDefaults.store.object(forKey: onKey) as? Bool ?? true }
        set { SharedDefaults.store.set(newValue, forKey: onKey) }
    }

    /// Today's document ID, in UTC ("2026-10-31").
    static var today: String {
        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(identifier: "UTC")
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter.string(from: .now)
    }

    /// Adds one to today's count. Fire and forget; failures are ignored.
    static func record(_ stat: UsageStat) {
        guard isOn, FirebaseSetup.configureIfPossible() else { return }
        let day = today
        Task {
            // Writing needs the same anonymous sign-in group picks use.
            guard (try? await GroupService.shared.userID()) != nil else { return }
            try? await Firestore.firestore().collection("stats").document(day)
                .setData([stat.rawValue: FieldValue.increment(Int64(1))], merge: true)
        }
    }

    /// Counts this device once per day (the app and the iMessage app share
    /// the check, so using both still counts once). The first day ever also
    /// counts as a new device.
    static func recordActiveDevice() {
        let day = today
        guard isOn, SharedDefaults.store.string(forKey: lastActiveKey) != day else { return }
        SharedDefaults.store.set(day, forKey: lastActiveKey)
        record(.activeDevices)
        record(.activeIos)
        if !SharedDefaults.store.bool(forKey: everActiveKey) {
            SharedDefaults.store.set(true, forKey: everActiveKey)
            SharedDefaults.store.set(day, forKey: firstDayKey)
            record(.newDevices)
            record(.newIos)
        } else if let first = SharedDefaults.store.string(forKey: firstDayKey), let days = daysBetween(first, day) {
            // Came back exactly 1, 7 or 30 days after first use (the stats page divides by new devices that day).
            switch days {
            case 1: record(.returnD1)
            case 7: record(.returnD7)
            case 30: record(.returnD30)
            default: break
            }
        }
    }

    /// Whole days from one "yyyy-MM-dd" (UTC) to another.
    static func daysBetween(_ from: String, _ to: String) -> Int? {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(identifier: "UTC")
        formatter.dateFormat = "yyyy-MM-dd"
        guard let a = formatter.date(from: from), let b = formatter.date(from: to) else { return nil }
        return Int((b.timeIntervalSince(a) / 86_400).rounded())
    }
}
