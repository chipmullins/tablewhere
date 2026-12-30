import Foundation

// Order together (1.5): the organizer picks where they're ordering from, the
// group adds what they want, the organizer places the order, scans the
// receipt, and everyone sees their share when the food arrives.
// Same rules as Kotlin `OrderTogether.kt`; money is always whole cents.

public enum OrderStage: String, Codable, Sendable, CaseIterable {
    /// Taking orders (until the organizer places it, or the order-by time).
    case collecting
    /// Placed with the restaurant; the organizer may be entering the receipt.
    case placed
    /// The food's here, with everyone's share.
    case arrived
}

public enum PickupKind: String, Codable, Sendable, CaseIterable {
    case pickup, delivery
    public var label: String { self == .pickup ? "Pickup" : "Delivery" }
}

/// The order's details on the plan (`GroupSession.order`).
public struct OrderInfo: Codable, Hashable, Sendable {
    public var stage: OrderStage
    public var kind: PickupKind
    /// The organizer's payment handles, without @ or $.
    public var venmo: String?
    public var cashApp: String?
    /// "Front desk", with Food's here.
    public var arrivedNote: String?
    /// Who has added an order (user ID → true). Their orders stay private.
    public var ordered: [String: Bool]
    /// Tax, fees and tip were split evenly instead of by order size.
    public var splitEvenly: Bool
    /// The receipt's total, in cents, once it's sent.
    public var totalCents: Int?
    /// Nobody pays anyone back (the company or the organizer is covering it).
    public var covered: Bool
    /// What the organizer last sent, so they can change it later: the amounts at
    /// the bottom, and the lines that aren't on anyone's order (split with
    /// everyone, or the organizer's own food when they didn't add an order).
    public var receipt: SavedReceipt?

    public init(stage: OrderStage = .collecting, kind: PickupKind = .pickup, venmo: String? = nil, cashApp: String? = nil,
                arrivedNote: String? = nil, ordered: [String: Bool] = [:], splitEvenly: Bool = false, totalCents: Int? = nil,
                covered: Bool = false, receipt: SavedReceipt? = nil) {
        self.covered = covered
        self.receipt = receipt
        self.stage = stage
        self.kind = kind
        self.venmo = venmo
        self.cashApp = cashApp
        self.arrivedNote = arrivedNote
        self.ordered = ordered
        self.splitEvenly = splitEvenly
        self.totalCents = totalCents
    }

    public var orderedCount: Int { ordered.values.filter { $0 }.count }

    /// Everyone pays their share back (not covered).
    public var splits: Bool { !covered }

    enum CodingKeys: String, CodingKey { case stage, kind, venmo, cashApp, arrivedNote, ordered, splitEvenly, totalCents, covered, receipt }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        stage = (try? c.decodeIfPresent(OrderStage.self, forKey: .stage)) ?? .collecting
        kind = (try? c.decodeIfPresent(PickupKind.self, forKey: .kind)) ?? .pickup
        venmo = try? c.decodeIfPresent(String.self, forKey: .venmo)
        cashApp = try? c.decodeIfPresent(String.self, forKey: .cashApp)
        arrivedNote = try? c.decodeIfPresent(String.self, forKey: .arrivedNote)
        ordered = (try? c.decodeIfPresent([String: Bool].self, forKey: .ordered)) ?? [:]
        splitEvenly = (try? c.decodeIfPresent(Bool.self, forKey: .splitEvenly)) ?? false
        totalCents = try? c.decodeIfPresent(Int.self, forKey: .totalCents)
        covered = (try? c.decodeIfPresent(Bool.self, forKey: .covered)) ?? false
        receipt = try? c.decodeIfPresent(SavedReceipt.self, forKey: .receipt)
    }
}

/// A receipt line and who it went to (`BillSplit.everyone` for split with everyone).
public struct OwnedLine: Codable, Hashable, Sendable {
    public var text: String
    public var cents: Int
    public var quantity: Int
    public var isModifier: Bool
    public var owner: String

    public init(_ line: ReceiptLine, owner: String) {
        text = line.text; cents = line.cents; quantity = line.quantity; isModifier = line.isModifier; self.owner = owner
    }
    public var line: ReceiptLine { ReceiptLine(text: text, cents: cents, quantity: quantity, isModifier: isModifier) }
}

/// The receipt's bottom and the lines that aren't on anyone's order (OrderInfo.receipt).
public struct SavedReceipt: Codable, Hashable, Sendable {
    public var tax: Int
    public var fees: Int
    public var tip: Int
    public var discount: Int
    public var total: Int?
    public var lines: [OwnedLine]

    public init(tax: Int = 0, fees: Int = 0, tip: Int = 0, discount: Int = 0, total: Int? = nil, lines: [OwnedLine] = []) {
        self.tax = tax; self.fees = fees; self.tip = tip; self.discount = discount; self.total = total; self.lines = lines
    }

    /// What to save after sending: the bottom of the receipt, and the lines no order holds.
    public init(receipt: Receipt, owners: [String?], ordersHeld: Set<String>) {
        self.init(tax: receipt.tax, fees: receipt.fees, tip: receipt.tip, discount: receipt.discount, total: receipt.total,
                  lines: receipt.lines.indices.compactMap { i in
                      guard let owner = owners.indices.contains(i) ? owners[i] : nil, !ordersHeld.contains(owner) else { return nil }
                      return OwnedLine(receipt.lines[i], owner: owner)
                  }.prefix(40).map { $0 })
    }

    /// The receipt as it was sent, back together: each order's lines (in the
    /// order given) then the others, with who each line went to.
    public func rebuilt(orders: [(id: String, lines: [ReceiptLine])]) -> (receipt: Receipt, owners: [String?]) {
        var lines: [ReceiptLine] = []
        var owners: [String?] = []
        for order in orders {
            lines += order.lines
            owners += order.lines.map { _ in order.id }
        }
        lines += self.lines.map(\.line)
        owners += self.lines.map(\.owner)
        return (Receipt(lines: lines, tax: tax, fees: fees, tip: tip, discount: discount, total: total), owners)
    }
}

/// One person's order: what they typed, an optional price, then (from the receipt) their share.
public struct OrderEntry: Codable, Hashable, Identifiable, Sendable {
    public var id: String { userID }
    public var userID: String
    public var name: String
    public var text: String
    /// What they think it costs, in cents. The receipt has the final say.
    public var priceCents: Int?
    public var note: String?
    /// From the receipt: the lines that are theirs.
    public var lines: [ReceiptLine]
    /// What they owe the organizer, in cents (after the receipt is sent).
    public var shareCents: Int?
    /// They tapped "I paid".
    public var paid: Bool

    public static let maxText = 300
    public static let maxNote = 120

    public init(userID: String, name: String, text: String, priceCents: Int? = nil, note: String? = nil,
                lines: [ReceiptLine] = [], shareCents: Int? = nil, paid: Bool = false) {
        self.userID = userID
        self.name = name
        self.text = text
        self.priceCents = priceCents
        self.note = note
        self.lines = lines
        self.shareCents = shareCents
        self.paid = paid
    }
}

/// The first match of `pattern` in `text`: its range and capture groups (nil when a group didn't take part).
func firstMatch(_ pattern: String, in text: String, options: NSRegularExpression.Options = [])
    -> (range: Range<String.Index>, groups: [String?])? {
    guard let regex = try? NSRegularExpression(pattern: pattern, options: options),
          let m = regex.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)),
          let range = Range(m.range, in: text) else { return nil }
    let groups: [String?] = (1..<max(1, m.numberOfRanges)).map { i in
        Range(m.range(at: i), in: text).map { String(text[$0]) }
    }
    return (range, groups)
}

/// Dollars and cents.
public enum Money {
    /// "$13.25", "13.25", "13", "13,25" → 1325; anything else → nil. Negative only with a minus.
    public static func parse(_ text: String) -> Int? {
        let t = text.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: " ", with: "").replacingOccurrences(of: "$", with: "")
        guard let m = firstMatch(#"^(-)?(\d{1,5})(?:[.,](\d{1,2}))?$"#, in: t), let whole = m.groups[1].flatMap({ Int($0) })
        else { return nil }
        var frac = 0
        if let f = m.groups[2], let n = Int(f) { frac = f.count == 1 ? n * 10 : n }
        let cents = whole * 100 + frac
        return m.groups[0] == nil ? cents : -cents
    }

    /// 1325 → "$13.25", -250 → "-$2.50".
    public static func format(_ cents: Int) -> String {
        let a = abs(cents)
        return (cents < 0 ? "-" : "") + "$\(a / 100)." + String(format: "%02d", a % 100)
    }
}

/// A line from a receipt: an item, or a modifier ("+ Guac") that goes with the item above it.
public struct ReceiptLine: Codable, Hashable, Sendable {
    public var text: String
    public var cents: Int
    public var quantity: Int
    public var isModifier: Bool

    public init(text: String, cents: Int, quantity: Int = 1, isModifier: Bool = false) {
        self.text = text
        self.cents = cents
        self.quantity = quantity
        self.isModifier = isModifier
    }
}

/// What a receipt says: its item lines, and the amounts at the bottom.
public struct Receipt: Hashable, Sendable {
    public var lines: [ReceiptLine] = []
    public var subtotal: Int?
    public var tax = 0
    public var fees = 0
    public var tip = 0
    /// Discounts and promos, as a positive number.
    public var discount = 0
    public var total: Int?

    public init(lines: [ReceiptLine] = [], subtotal: Int? = nil, tax: Int = 0, fees: Int = 0, tip: Int = 0,
                discount: Int = 0, total: Int? = nil) {
        self.lines = lines; self.subtotal = subtotal; self.tax = tax; self.fees = fees
        self.tip = tip; self.discount = discount; self.total = total
    }

    public var itemsCents: Int { lines.reduce(0) { $0 + $1.cents } }
    /// Tax, fees and tip, less any discount: what's split on top of the items.
    public var extras: Int { tax + fees + tip - discount }
    /// What it should all add up to.
    public var expectedTotal: Int { itemsCents + extras }
    /// The receipt's total, if it printed one, matches what was read.
    public var addsUp: Bool { total == nil || total == expectedTotal }
}

/// Reads receipt text (from the camera, a screenshot or an order email) into
/// lines and amounts. See Kotlin `ReceiptParser` for the rules; keep them in step.
public enum ReceiptParser {
    // Whole words, so "Cashew Chicken" isn't read as cash.
    private static let skip = ["visa", "mastercard", "amex", "discover card", "debit", "credit", "credits", "card #", "change due", "change",
                               "cash", "cashier", "tendered", "auth", "authorization", "authorized", "approval", "approved", "payment", "payments", "paid",
                               "acct", "account", "ref #", "transaction"]
    private static let modifierStart = ["+", "add ", "extra ", "no ", "sub ", "w/ ", "with ", "side of ", "- ", "* ", "~ "]

    private enum Kind { case subtotal, tax, tip, fee, discount, total }

    // Above the subtotal, "tip", "bag" and the like only count when the whole line
    // is made of these words, so "Tri Tip Sandwich" and "Bag of Chips" stay food.
    private static let tipWords: Set<String> = ["tip", "tips", "gratuity", "driver", "dasher", "courier", "shopper", "server", "staff", "crew", "team", "kitchen", "delivery", "service",
                               "auto", "automatic", "added", "add", "additional", "optional", "your", "my", "for", "the", "to", "of", "party", "large", "group", "amount", "total"]
    private static let feeWords: Set<String> = ["delivery", "service", "bag", "bags", "small", "order", "charge", "charges", "paper", "plastic", "reusable", "carryout", "carry",
                               "out", "takeout", "to", "go", "express", "priority", "standard"]

    private static func kind(of label: String, cents: Int, inSummary: Bool) -> Kind? {
        let l = label.lowercased()
        func has(_ pattern: String) -> Bool { l.range(of: pattern, options: .regularExpression) != nil }
        func only(_ words: Set<String>) -> Bool {
            inSummary || l.split { !("a"..."z").contains($0) }.allSatisfy { words.contains(String($0)) }
        }
        if has(#"\bsub\s*-?\s*total\b"#) { return .subtotal }
        if has(#"\btotal\b.*\b(before|without|excl\w*|pre)\b.*\btax|\bpre-?\s?tax\b.*\btotal\b"#) { return .subtotal }
        if has(#"\btotal\b.*\b(incl\w*|with|after)\b.*\btax"#) { return .total }
        if has(#"\b(tax|taxes|sales tax|hst|gst|vat)\b"#) { return .tax }
        if has(#"\b(tip|tips|gratuity)\b"#), only(tipWords) { return .tip }
        if has(#"\b(discount|promo|coupon|savings)\b"#) { return .discount }
        if has(#"\boff\b"#), inSummary || cents < 0 || has(#"\d\s*%?\s*off\b"#) { return .discount }
        if has(#"\b(fee|fees|surcharge)\b"#) { return .fee }
        if has(#"\b(delivery|service|bag|bags|small order)\b"#), only(feeWords) { return .fee }
        if has(#"\b(total|amount due|balance due|grand total|order total)\b"#) { return .total }
        return nil
    }

    public static func parse(_ text: String) -> Receipt {
        var receipt = Receipt()
        var inSummary = false
        var tips: [(cents: Int, percent: Bool)] = []
        var totals: [Int] = []
        // A price at the end, maybe with a tax flag after it ("10.75 T").
        let price = #"(-?)\$?\s?(\d{1,3}(?:[.,]\d{3}){1,2}[.,]\d{2}|\d{1,5}[.,]\d{2})\s*(?:[A-Z]{1,2})?\s*$"#
        let qtyPattern = #"^(\d{1,2})\s*(?:x|×|@)?\s+(?=\D)"#
        for raw in text.components(separatedBy: .newlines) {
            if raw.trimmingCharacters(in: .whitespaces).isEmpty { continue }
            let indented = raw.hasPrefix("  ") || raw.hasPrefix("\t")
            let line = raw.trimmingCharacters(in: .whitespaces)
            let match = firstMatch(price, in: line)
            var label = match.map { String(line[..<$0.range.lowerBound]) } ?? line
            label = label.trimmingCharacters(in: .whitespaces).trimmingCharacters(in: CharacterSet(charactersIn: ".: "))
            let lower = label.lowercased()
            if skip.contains(where: { word in
                lower.hasPrefix(word) && !(lower.dropFirst(word.count).first.map { ("a"..."z").contains($0) } ?? false)
            }) { continue }
            // Always two decimals, so the digits are the cents ("1,150.00").
            guard let match, let amount = match.groups[1], var cents = Int(amount.filter(\.isNumber)) else { continue }
            if match.groups[0] == "-" { cents = -cents }
            if let kind = kind(of: label, cents: cents, inSummary: inSummary) {
                // A bag fee or a discount can sit between items; these end them.
                if kind == .subtotal || kind == .tax || kind == .total { inSummary = true }
                switch kind {
                case .subtotal: receipt.subtotal = cents
                case .tax: receipt.tax += cents
                case .tip: if !lower.contains("suggest") { tips.append((cents, label.contains("%"))) }
                case .fee: receipt.fees += cents
                case .discount: receipt.discount += abs(cents)
                case .total: totals.append(cents)
                }
                continue
            }
            if inSummary || label.isEmpty { continue }
            // A line that's only a negative amount under an item: a discount on it.
            if cents < 0 { receipt.discount += -cents; continue }
            let isModifier = !receipt.lines.isEmpty && (indented || modifierStart.contains { lower.hasPrefix($0) })
            let qty = isModifier ? nil : firstMatch(qtyPattern, in: label, options: .caseInsensitive)
            var name = qty.map { String(label[$0.range.upperBound...]) } ?? label
            name = name.trimmingCharacters(in: CharacterSet(charactersIn: "+-*~ ")).trimmingCharacters(in: .whitespaces)
            if name.isEmpty { continue }
            let quantity = qty.flatMap { $0.groups[0] }.flatMap { Int($0) }.map { min(max($0, 1), 99) } ?? 1
            receipt.lines.append(ReceiptLine(text: name, cents: cents, quantity: quantity, isModifier: isModifier))
        }
        // "18% … 20% … 22%" is a list of suggestions, not three tips.
        let suggested = tips.filter(\.percent).count > 1
        receipt.tip = tips.filter { !(suggested && $0.percent) }.reduce(0) { $0 + $1.cents }
        // Some print one total before the tip and one after: take the one that fits.
        receipt.total = totals.first { $0 == receipt.expectedTotal } ?? totals.first
        return receipt
    }
}

/// Matches receipt lines to people's orders by their words, allowing the
/// shorthand receipts use ("CHKN BRTO BWL" is "chicken burrito bowl").
public enum ReceiptMatcher {
    private static let stop: Set<String> = ["a", "an", "the", "and", "with", "w", "of", "on", "no", "extra", "add", "side", "please", "pls",
                                            "my", "i", "want", "get", "large", "lg", "small", "sm", "medium", "md", "reg", "regular", "order"]
    /// How sure a match must be (share of the line's words that the order explains).
    public static let threshold = 0.5

    public static func words(_ text: String) -> [String] {
        FastFood.normalize(text).split(separator: " ").map(String.init)
            .filter { !$0.isEmpty && !stop.contains($0) && $0.contains(where: \.isLetter) }
    }

    /// "chkn" fits "chicken" (same first letter, its letters in order); "veg" fits "veggie".
    public static func fits(_ short: String, _ long: String) -> Bool {
        if short == long { return true }
        guard short.count >= 2, long.count >= 2, short.first == long.first else { return false }
        if long.hasPrefix(short) && short.count >= 3 { return true }
        if short.hasPrefix(long) && long.count >= 3 { return true }
        if short.count >= long.count { return false }
        let s = Array(short)
        var i = 0
        for c in long where i < s.count && c == s[i] { i += 1 }
        return i == s.count && s.count >= 3
    }

    private static func trimS(_ w: String) -> String { w.hasSuffix("s") ? String(w.dropLast()) : w }

    /// 0…1: how much of the line's wording this order explains.
    public static func score(line: String, order: String) -> Double {
        let lw = words(line).map(trimS), ow = words(order).map(trimS)
        guard !lw.isEmpty, !ow.isEmpty else { return 0 }
        let hits = lw.filter { l in ow.contains { o in fits(l, o) || fits(o, l) } }.count
        return Double(hits) / Double(lw.count)
    }

    /// For each line, the id of the order it belongs to, or nil. Best matches
    /// first; on a tie, the person with fewer matched lines gets it.
    public static func match(_ lines: [ReceiptLine], orders: [(id: String, text: String)]) -> [String?] {
        var result = [String?](repeating: nil, count: lines.count)
        var count: [String: Int] = [:]
        let scored = lines.indices.filter { !lines[$0].isModifier }
            .map { i in (i, orders.map { ($0.id, score(line: lines[i].text, order: $0.text)) }) }
            .enumerated()
            // Stable: equal best scores keep receipt order (as Kotlin's sortedByDescending does).
            .sorted { a, b in
                let x = a.element.1.map(\.1).max() ?? 0, y = b.element.1.map(\.1).max() ?? 0
                return x != y ? x > y : a.offset < b.offset
            }
            .map(\.element)
        for (i, scores) in scored {
            let best = scores.map(\.1).max() ?? 0
            guard best >= threshold else { continue }
            let tied = scores.filter { abs($0.1 - best) < 1e-9 }
            let pick = tied.min { a, b in
                let ca = count[a.0] ?? 0, cb = count[b.0] ?? 0
                if ca != cb { return ca < cb }
                return (orders.firstIndex { $0.id == a.0 } ?? 0) < (orders.firstIndex { $0.id == b.0 } ?? 0)
            }!
            result[i] = pick.0
            count[pick.0, default: 0] += 1
        }
        var owner: String?
        for i in lines.indices {
            if lines[i].isModifier { result[i] = owner } else { owner = result[i] }
        }
        return result
    }
}

/// Splits a bill so everyone's shares add up to the receipt, to the cent.
public enum BillSplit {
    /// An owner meaning "split this line with everyone".
    public static let everyone = "*"

    /// Each person's items plus a part of `extras` (tax, fees and tip, less
    /// discounts), by how much they ordered, or evenly. Leftover cents go to
    /// the largest orders, so the shares add up to items + extras exactly.
    public static func shares(itemCents: [String: Int], extras: Int, evenly: Bool = false) -> [String: Int] {
        let ids = itemCents.keys.sorted()
        guard !ids.isEmpty else { return [:] }
        let itemsTotal = ids.reduce(0) { $0 + itemCents[$1]! }
        let weights = ids.map { evenly || itemsTotal <= 0 ? 1.0 : Double(itemCents[$0]!) }
        let parts = spread(extras, weights: weights)
        var out: [String: Int] = [:]
        for (i, id) in ids.enumerated() { out[id] = itemCents[id]! + parts[i] }
        return out
    }

    /// Splits `cents` by `weights` into whole cents that add up exactly (largest remainder).
    public static func spread(_ cents: Int, weights: [Double]) -> [Int] {
        guard !weights.isEmpty else { return [] }
        let sum = weights.reduce(0, +)
        if sum <= 0 { return spread(cents, weights: weights.map { _ in 1 }) }
        let raw = weights.map { Double(cents) * $0 / sum }
        var base = raw.map { cents >= 0 ? Int($0.rounded(.down)) : Int($0.rounded(.up)) }
        var left = cents - base.reduce(0, +)
        let step = left >= 0 ? 1 : -1
        let order = raw.indices.sorted { a, b in
            let ra = abs(raw[a] - Double(base[a])), rb = abs(raw[b] - Double(base[b]))
            if ra != rb { return ra > rb }
            if weights[a] != weights[b] { return weights[a] > weights[b] }
            return a < b
        }
        var k = 0
        while left != 0 && !order.isEmpty {
            base[order[k % order.count]] += step
            left -= step
            k += 1
        }
        return base
    }

    /// Each person's items from the matched receipt; a line owned by `everyone` is shared evenly.
    public static func itemCents(lines: [ReceiptLine], owners: [String?], people: [String]) -> [String: Int] {
        var out = Dictionary(uniqueKeysWithValues: people.map { ($0, 0) })
        for (i, line) in lines.enumerated() {
            guard i < owners.count, let who = owners[i] else { continue }
            if who == everyone {
                for (j, c) in spread(line.cents, weights: people.map { _ in 1 }).enumerated() { out[people[j], default: 0] += c }
            } else {
                out[who, default: 0] += line.cents
            }
        }
        return out
    }
}

/// Links that open a payment app with the amount filled in (Tablewhere never handles money).
public enum PayLinks {
    /// "@chip-m" or "chip-m" → "chip-m"; nil if it isn't a plausible handle.
    public static func cleanHandle(_ raw: String?, prefix: Character) -> String? {
        guard var h = raw?.trimmingCharacters(in: .whitespaces) else { return nil }
        while let first = h.first, first == prefix || first == "@" || first == "$" { h.removeFirst() }
        h = h.trimmingCharacters(in: .whitespaces)
        return firstMatch(#"^[A-Za-z0-9_.\-]{1,30}$"#, in: h) != nil ? h : nil
    }

    private static func amount(_ cents: Int) -> String { "\(cents / 100)." + String(format: "%02d", cents % 100) }

    public static func venmo(handle: String, cents: Int, note: String) -> URL? {
        var parts = URLComponents(string: "https://venmo.com/\(handle)")
        parts?.queryItems = [URLQueryItem(name: "txn", value: "pay"), URLQueryItem(name: "amount", value: amount(cents)),
                             URLQueryItem(name: "note", value: note)]
        return parts?.url
    }

    public static func cashApp(handle: String, cents: Int) -> URL? {
        URL(string: "https://cash.app/$\(handle)/\(amount(cents))")
    }
}

/// A piece of text the camera read, with its box (0–1, y down from the top).
public struct ReceiptPiece: Hashable, Sendable {
    public var text: String
    public var minX: Double
    public var minY: Double
    public var height: Double

    public init(text: String, minX: Double, minY: Double, height: Double) {
        self.text = text; self.minX = minX; self.minY = minY; self.height = height
    }
    var midY: Double { minY + height / 2 }
}

/// Text recognition reads a receipt's name and its price as separate pieces.
/// This puts pieces on the same line back together, top to bottom, left to
/// right, so `ReceiptParser` sees "CHKN BOWL  10.75". Same as Kotlin `ReceiptRows`.
public enum ReceiptRows {
    public static func join(_ pieces: [ReceiptPiece]) -> String {
        let pieces = pieces.filter { !$0.text.trimmingCharacters(in: .whitespaces).isEmpty }
        guard !pieces.isEmpty else { return "" }
        let heights = pieces.map(\.height).sorted()
        let tolerance = max(heights[heights.count / 2] * 0.6, 0.002)
        var rows: [[ReceiptPiece]] = []
        for piece in pieces.sorted(by: { $0.midY < $1.midY }) {
            if let last = rows.last, let anchor = last.first, abs(piece.midY - anchor.midY) <= tolerance {
                rows[rows.count - 1].append(piece)
            } else {
                rows.append([piece])
            }
        }
        return rows.map { row in
            row.sorted { $0.minX < $1.minX }.map { $0.text.trimmingCharacters(in: .whitespaces) }.joined(separator: "  ")
        }.joined(separator: "\n")
    }
}
