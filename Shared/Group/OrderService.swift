import Foundation
import FirebaseFirestore
import PickerCore

enum OrderError: LocalizedError {
    case closed
    case needsName
    case empty
    case notOrganizer

    var errorDescription: String? {
        switch self {
        case .closed: return "Orders are closed. Ask the organizer if it’s not too late."
        case .needsName: return "Add your name first, so the organizer knows whose order it is."
        case .empty: return "Say what you’d like first."
        case .notOrganizer: return "Only the organizer can do that."
        }
    }
}

/// Order together (sessions/{id} with mode "order", and its private orders/).
/// The Firestore rules decide who can do what: you write your own order while
/// it's taking orders; the organizer places it, fills in the receipt, and
/// sends everyone their share.
extension GroupService {
    func ordersRef(_ sessionID: String) -> CollectionReference {
        sessionRef(sessionID).collection("orders")
    }

    /// Starts a group order: where from, an optional order-by time, pickup or
    /// delivery, and the organizer's Venmo / Cash App for paying them back.
    func createOrder(title: String, place: Place, orderBy: Date?, meetTime: Date?, kind: PickupKind, covered: Bool,
                     venmo: String?, cashApp: String?, note: String?, displayName: String) async throws -> GroupSession {
        let order = OrderInfo(kind: kind,
                              venmo: covered ? nil : venmo.flatMap { PayLinks.cleanHandle($0, prefix: "@") },
                              cashApp: covered ? nil : cashApp.flatMap { PayLinks.cleanHandle($0, prefix: "$") },
                              covered: covered)
        return try await createSession(title: title, mode: .order,
                                       options: [GroupOption(place: place, addedBy: displayName)],
                                       closesInMinutes: nil, displayName: displayName,
                                       meetTime: meetTime, note: note, order: order,
                                       closesAt: orderBy.flatMap { $0 > Date() ? $0 : nil })
    }

    /// Adds or changes your order, and marks you as ordered (both or neither).
    func saveMyOrder(sessionID: String, text: String, priceCents: Int?, note: String?) async throws {
        let uid = try await userID()
        guard let fallback = Identity.displayName else { throw OrderError.needsName }
        let text = String(text.trimmingCharacters(in: .whitespacesAndNewlines).prefix(OrderEntry.maxText))
        guard !text.isEmpty else { throw OrderError.empty }
        let session = try await fetchSession(sessionID)
        guard session.takesOrders() else { throw OrderError.closed }
        try await joinIfNeeded(sessionID: sessionID)
        var data: [String: Any] = [
            "name": String(Self.name(in: sessionID, fallback: fallback).prefix(40)),
            "text": text,
            "updatedAt": FieldValue.serverTimestamp()
        ]
        data["priceCents"] = priceCents.map { min(max($0, 0), 100_000) } ?? FieldValue.delete()
        let cleanNote = note?.trimmingCharacters(in: .whitespacesAndNewlines).prefix(OrderEntry.maxNote) ?? ""
        data["note"] = cleanNote.isEmpty ? FieldValue.delete() : String(cleanNote)
        let ref = ordersRef(sessionID).document(uid)
        let exists = (try? await ref.getDocument())?.exists == true
        let batch = db.batch()
        if exists {
            batch.updateData(data, forDocument: ref)
        } else {
            // A new doc can't hold deletes.
            batch.setData(data.filter { !($0.value is FieldValue) || $0.key == "updatedAt" }, forDocument: ref)
        }
        batch.updateData(["order.ordered.\(uid)": true], forDocument: sessionRef(sessionID))
        try await batch.commit()
    }

    /// Takes your order back while it's still taking orders.
    func removeMyOrder(sessionID: String) async throws {
        let uid = try await userID()
        let batch = db.batch()
        batch.deleteDocument(ordersRef(sessionID).document(uid))
        batch.updateData(["order.ordered.\(uid)": FieldValue.delete()], forDocument: sessionRef(sessionID))
        try await batch.commit()
    }

    /// Organizer: "I placed the order". Nobody can add or change orders after.
    func placeOrder(sessionID: String) async throws {
        try await sessionRef(sessionID).updateData(["order.stage": OrderStage.placed.rawValue])
    }

    /// Organizer: back to taking orders (placed it by mistake).
    func reopenOrders(sessionID: String) async throws {
        try await sessionRef(sessionID).updateData(["order.stage": OrderStage.collecting.rawValue,
                                                     "order.totalCents": FieldValue.delete()])
    }

    /// Organizer: everyone's share from the receipt. Each person's lines and
    /// share go on their order (one batch, so nobody sees half), then the total
    /// on the plan, which sends the "your share" pushes.
    /// `people` can include the organizer without an order of their own (their
    /// food is just theirs); only people with an order get a share written.
    func sendTotals(sessionID: String, receipt: Receipt, owners: [String?], splitEvenly: Bool,
                    people: [String], withOrders: Set<String>) async throws {
        let items = BillSplit.itemCents(lines: receipt.lines, owners: owners, people: people)
        let shares = BillSplit.shares(itemCents: items, extras: receipt.extras, evenly: splitEvenly)
        let batch = db.batch()
        for person in people where withOrders.contains(person) {
            let lines = receipt.lines.enumerated().filter { owners[$0.offset] == person }.map { Self.lineData($0.element) }
            batch.updateData([
                "lines": Array(lines.prefix(40)),
                "itemsCents": items[person] ?? 0,
                "shareCents": shares[person] ?? 0
            ], forDocument: ordersRef(sessionID).document(person))
        }
        let saved = SavedReceipt(receipt: receipt, owners: owners, ordersHeld: withOrders)
        batch.updateData([
            "order.totalCents": receipt.expectedTotal,
            "order.splitEvenly": splitEvenly,
            "order.receipt": Self.savedData(saved)
        ], forDocument: sessionRef(sessionID))
        try await batch.commit()
    }

    nonisolated static func savedData(_ saved: SavedReceipt) -> [String: Any] {
        var data: [String: Any] = ["tax": saved.tax, "fees": saved.fees, "tip": saved.tip, "discount": saved.discount,
                                   "lines": saved.lines.map { line -> [String: Any] in
                                       var d = lineData(line.line)
                                       d["owner"] = line.owner
                                       return d
                                   }]
        if let total = saved.total { data["total"] = total }
        return data
    }

    /// Organizer: whether everyone splits the bill, or it's covered (the company's paying).
    func setCovered(sessionID: String, covered: Bool) async throws {
        try await sessionRef(sessionID).updateData(["order.covered": covered])
    }

    nonisolated static func lineData(_ line: ReceiptLine) -> [String: Any] {
        ["text": String(line.text.prefix(80)), "cents": line.cents, "quantity": line.quantity, "isModifier": line.isModifier]
    }

    nonisolated static func line(from data: [String: Any]) -> ReceiptLine? {
        guard let text = data["text"] as? String, let cents = (data["cents"] as? NSNumber)?.intValue else { return nil }
        return ReceiptLine(text: text, cents: cents, quantity: (data["quantity"] as? NSNumber)?.intValue ?? 1,
                           isModifier: data["isModifier"] as? Bool ?? false)
    }

    /// Organizer: the food's here. Everyone who ordered hears, with the note and what they owe.
    func foodIsHere(sessionID: String, note: String?) async throws {
        var data: [String: Any] = ["order.stage": OrderStage.arrived.rawValue]
        let clean = note?.trimmingCharacters(in: .whitespacesAndNewlines).prefix(80) ?? ""
        data["order.arrivedNote"] = clean.isEmpty ? FieldValue.delete() : String(clean)
        try await sessionRef(sessionID).updateData(data)
    }

    /// "I paid" (yourself), or the organizer ticking someone off.
    func markPaid(sessionID: String, userID person: String, paid: Bool) async throws {
        let uid = try await userID()
        try await ordersRef(sessionID).document(person).updateData([
            "paid": paid,
            "paidAt": paid ? FieldValue.serverTimestamp() : FieldValue.delete(),
            "paidBy": paid ? uid : FieldValue.delete()
        ])
    }

    /// Organizer: change pickup/delivery, the order-by time, or the handles.
    func updateOrderDetails(sessionID: String, kind: PickupKind, orderBy: Date?, venmo: String?, cashApp: String?) async throws {
        try await sessionRef(sessionID).updateData([
            "order.kind": kind.rawValue,
            "order.venmo": venmo.flatMap { PayLinks.cleanHandle($0, prefix: "@") } ?? FieldValue.delete(),
            "order.cashApp": cashApp.flatMap { PayLinks.cleanHandle($0, prefix: "$") } ?? FieldValue.delete(),
            "closesAt": orderBy.map { Timestamp(date: $0) } ?? FieldValue.delete(),
            "orderNudged": FieldValue.delete(),
            "orderCutoffSent": FieldValue.delete()
        ])
    }

    nonisolated static func entry(id: String, data: [String: Any]) -> OrderEntry {
        OrderEntry(userID: id,
                   name: data["name"] as? String ?? "Someone",
                   text: data["text"] as? String ?? "",
                   priceCents: (data["priceCents"] as? NSNumber)?.intValue,
                   note: data["note"] as? String,
                   lines: (data["lines"] as? [[String: Any]])?.compactMap(line(from:)) ?? [],
                   shareCents: (data["shareCents"] as? NSNumber)?.intValue,
                   paid: data["paid"] as? Bool ?? false)
    }
}
