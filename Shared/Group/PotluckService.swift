import Foundation
import FirebaseFirestore
import FirebaseFunctions
import PickerCore

enum PotluckError: LocalizedError {
    case alreadyClaimed(String)
    case gone
    case tooMany
    case needsName
    case started

    var errorDescription: String? {
        switch self {
        case .alreadyClaimed(let who): return "\(who) just claimed that. Pick something else?"
        case .gone: return "That isn’t on the list anymore."
        case .tooMany: return "This potluck’s list is full."
        case .needsName: return "Add your name first, so everyone knows who’s bringing it."
        case .started: return "The potluck has started, so the list is locked."
        }
    }
}

/// Potluck dishes (sessions/{id}/items/{itemID}): claiming, giving back,
/// extras, and the hosts' edits. The Firestore rules decide who can do what:
/// hosts change anything; everyone else claims what's free, gives back their
/// own, and adds or edits their own extras (when the host allows extras).
extension GroupService {
    private func itemsRef(_ sessionID: String) -> CollectionReference {
        sessionRef(sessionID).collection("items")
    }

    /// The name you go by in this potluck, kept within the rules' limit.
    private func potluckName(_ sessionID: String) throws -> String {
        guard let fallback = Identity.displayName else { throw PotluckError.needsName }
        return String(Self.name(in: sessionID, fallback: fallback).prefix(30))
    }

    /// "I'll bring it": claims something nobody's bringing. Joins the potluck
    /// first, so you get its pushes and it stays in Recent.
    func claim(_ item: PotluckItem, sessionID: String) async throws {
        let uid = try await userID()
        try await joinIfNeeded(sessionID: sessionID)
        let name = try potluckName(sessionID)
        let ref = itemsRef(sessionID).document(item.id)
        _ = try await db.runTransaction { transaction, errorPointer in
            do {
                let snapshot = try transaction.getDocument(ref)
                guard snapshot.exists, let data = snapshot.data(),
                      data["status"] as? String == PotluckItem.Status.needed.rawValue else { throw PotluckError.gone }
                if let other = data["claimedByID"] as? String, other != uid {
                    throw PotluckError.alreadyClaimed(data["claimedBy"] as? String ?? "Someone")
                }
                transaction.updateData([
                    "claimedBy": name,
                    "claimedByID": uid,
                    "claimedAt": FieldValue.serverTimestamp()
                ], forDocument: ref)
            } catch {
                errorPointer?.pointee = error as NSError
            }
            return nil
        }
    }

    /// Gives back what you said you'd bring: it's open again. Your own extra
    /// is removed instead (it was never on the host's list), and so is a spot
    /// in a category (the category gets the spot back).
    func giveBack(_ item: PotluckItem, sessionID: String) async throws {
        let uid = try await userID()
        let ref = itemsRef(sessionID).document(item.id)
        if (item.extra && item.addedByID == uid) || item.isSpot {
            // A host clearing someone's spot says who did it, so they hear about it.
            if item.isSpot, let claimer = item.claimedByID, claimer != uid {
                try await ref.updateData(["removedByID": uid])
            }
            try await ref.delete()
            return
        }
        // Says who did it: a host clearing someone tells them; you giving
        // it back doesn't tell you.
        try await ref.updateData([
            "claimedBy": FieldValue.delete(),
            "claimedByID": FieldValue.delete(),
            "claimedAt": FieldValue.delete(),
            "changedByID": uid
        ])
    }

    // MARK: Categories (1.4)

    /// Takes a spot in a category ("Desserts × 3"), saying what you're bringing
    /// ("Brownies") or not yet (blank: it shows as "Desserts, TBD").
    func claimSpot(in category: PotluckItem, bringing what: String, sessionID: String) async throws {
        let uid = try await userID()
        try await joinIfNeeded(sessionID: sessionID)
        let me = try potluckName(sessionID)
        let named = PotluckItem.cleanName(what)
        let ref = itemsRef(sessionID).document()
        var data: [String: Any] = [
            "id": ref.documentID,
            "name": named.isEmpty ? category.name : named,
            "addedBy": me,
            "addedByID": uid,
            "claimedBy": me,
            "claimedByID": uid,
            "claimedAt": FieldValue.serverTimestamp(),
            "status": PotluckItem.Status.needed.rawValue,
            "extra": false,
            "createdAt": Timestamp(date: Date()),
            "spotOf": category.id
        ]
        if named.isEmpty { data["tbd"] = true }
        try await ref.setData(data)
    }

    /// Changes what you're bringing in your spot (blank: back to TBD).
    func editSpot(_ spot: PotluckItem, bringing what: String, categoryName: String, sessionID: String) async throws {
        let uid = try await userID()
        let named = PotluckItem.cleanName(what)
        try await itemsRef(sessionID).document(spot.id).updateData(named.isEmpty
            ? ["name": categoryName, "tbd": true, "changedByID": uid]
            : ["name": named, "tbd": false, "changedByID": uid])
    }

    /// Hosts: how many spots a category has (1 makes it a single dish again,
    /// only while nobody has a spot in it).
    func setSpots(_ category: PotluckItem, to spots: Int, sessionID: String) async throws {
        let uid = try await userID()
        let count = min(max(spots, 1), PotluckItem.maxSpots)
        try await itemsRef(sessionID).document(category.id).updateData([
            "spots": count > 1 ? count : FieldValue.delete(),
            "changedByID": uid
        ])
    }

    /// Adds to the potluck. A host's addition goes on the list (optionally
    /// claimed by them), as a category when it has spots; a guest's is an
    /// extra they're bringing.
    func addItem(name: String, sessionID: String, asHost: Bool, claim: Bool, count: Int, spots: Int = 1) async throws {
        guard count < PotluckItem.maxItems else { throw PotluckError.tooMany }
        let clean = PotluckItem.cleanName(name)
        guard !clean.isEmpty else { return }
        let uid = try await userID()
        try await joinIfNeeded(sessionID: sessionID)
        let me = try potluckName(sessionID)
        let ref = itemsRef(sessionID).document()
        var data: [String: Any] = [
            "id": ref.documentID,
            "name": clean,
            "addedBy": me,
            "addedByID": uid,
            "status": PotluckItem.Status.needed.rawValue,
            "extra": !asHost,
            "createdAt": Timestamp(date: Date())
        ]
        if asHost && spots > 1 {
            data["spots"] = min(spots, PotluckItem.maxSpots)
        } else if claim || !asHost {
            data["claimedBy"] = me
            data["claimedByID"] = uid
            data["claimedAt"] = FieldValue.serverTimestamp()
        }
        try await ref.setData(data)
    }

    /// Guests: suggests something the potluck needs, with an optional note.
    /// An organizer adds it to the list or says it isn't needed.
    func suggest(name: String, note: String, sessionID: String, count: Int) async throws {
        guard count < PotluckItem.maxItems else { throw PotluckError.tooMany }
        let clean = PotluckItem.cleanName(name)
        guard !clean.isEmpty else { return }
        let uid = try await userID()
        try await joinIfNeeded(sessionID: sessionID)
        let me = try potluckName(sessionID)
        let ref = itemsRef(sessionID).document()
        var data: [String: Any] = [
            "id": ref.documentID,
            "name": clean,
            "addedBy": me,
            "addedByID": uid,
            "status": PotluckItem.Status.suggested.rawValue,
            "extra": false,
            "createdAt": Timestamp(date: Date())
        ]
        let why = String(note.trimmingCharacters(in: .whitespacesAndNewlines).prefix(PotluckItem.maxReasonLength))
        if !why.isEmpty { data["reason"] = why }
        try await ref.setData(data)
    }

    /// Organizers: puts a suggestion on the list (whoever suggested it hears).
    func acceptSuggestion(_ item: PotluckItem, sessionID: String) async throws {
        let uid = try await userID()
        try await itemsRef(sessionID).document(item.id).updateData([
            "status": PotluckItem.Status.needed.rawValue,
            "reason": FieldValue.delete(),
            "changedByID": uid
        ])
    }

    /// Organizers say a suggestion isn't needed (whoever suggested it hears),
    /// or you take back your own.
    func declineSuggestion(_ item: PotluckItem, sessionID: String) async throws {
        let uid = try await userID()
        let ref = itemsRef(sessionID).document(item.id)
        if item.addedByID != uid { try await ref.updateData(["removedByID": uid]) }
        try await ref.delete()
    }

    /// When you want reminders for this potluck (`remind` on your member doc; the server reads it).
    func setReminder(_ choice: PotluckReminder, sessionID: String) async throws {
        let uid = try await userID()
        try await joinIfNeeded(sessionID: sessionID)
        try await sessionRef(sessionID).collection("members").document(uid)
            .setData(["remind": choice.rawValue], merge: true)
    }

    /// Renames a dish (hosts, or a guest's own extra).
    func renameItem(_ item: PotluckItem, to name: String, sessionID: String) async throws {
        let clean = PotluckItem.cleanName(name)
        guard !clean.isEmpty, clean != item.name else { return }
        let uid = try await userID()
        // changedByID: if a host renames what you're bringing, you hear about it.
        try await itemsRef(sessionID).document(item.id).updateData(["name": clean, "changedByID": uid])
    }

    /// Hosts: "Not needed anymore", with an optional reason everyone sees.
    /// Whoever was bringing it keeps their name on it (so Undo puts it back
    /// as it was) and gets a push saying they don't need to bring it.
    func markNotNeeded(_ item: PotluckItem, reason: String, sessionID: String) async throws {
        let uid = try await userID()
        let text = String(reason.trimmingCharacters(in: .whitespacesAndNewlines).prefix(PotluckItem.maxReasonLength))
        try await itemsRef(sessionID).document(item.id).updateData([
            "status": PotluckItem.Status.notNeeded.rawValue,
            "reason": text.isEmpty ? FieldValue.delete() : text,
            "changedByID": uid
        ])
    }

    /// Hosts: puts something back on the list.
    func markNeeded(_ item: PotluckItem, sessionID: String) async throws {
        let uid = try await userID()
        try await itemsRef(sessionID).document(item.id).updateData([
            "status": PotluckItem.Status.needed.rawValue,
            "reason": FieldValue.delete(),
            "changedByID": uid
        ])
    }

    /// Hosts (or a guest's own extra): takes it off for good.
    /// If someone else is bringing it, it's marked with who removed it first,
    /// so the server tells them they don't need to bring it.
    func removeItem(_ item: PotluckItem, sessionID: String) async throws {
        let uid = try await userID()
        let ref = itemsRef(sessionID).document(item.id)
        // A category takes its spots with it (each person hears they don't need to bring theirs).
        if item.isCategory {
            let spots = try await itemsRef(sessionID).whereField("spotOf", isEqualTo: item.id).getDocuments().documents
            for spot in spots {
                if let claimer = spot.data()["claimedByID"] as? String, claimer != uid {
                    try? await spot.reference.updateData(["removedByID": uid])
                }
                try? await spot.reference.delete()
            }
        }
        if let claimer = item.claimedByID, claimer != uid, item.isNeeded {
            try await ref.updateData(["removedByID": uid])
        }
        try await ref.delete()
    }

    /// Leaving a potluck: what you claimed goes back on the list, and your extras go.
    func giveBackPotluckItems(sessionID: String, userID uid: String) async {
        guard let docs = try? await itemsRef(sessionID).whereField("claimedByID", isEqualTo: uid).getDocuments().documents
        else { return }
        for doc in docs {
            let isOwnExtra = doc.data()["extra"] as? Bool == true && doc.data()["addedByID"] as? String == uid
            if isOwnExtra || doc.data()["spotOf"] is String {
                try? await doc.reference.delete()
            } else {
                try? await doc.reference.updateData([
                    "claimedBy": FieldValue.delete(),
                    "claimedByID": FieldValue.delete(),
                    "claimedAt": FieldValue.delete(),
                    "changedByID": uid
                ])
            }
        }
    }

    // MARK: Your name

    /// After you change your name in Settings: uses it in the potlucks you're
    /// in that haven't started, so hosts see who's really bringing what. (The
    /// server updates the name on your dishes too.) Finished groups keep the
    /// name you had then.
    func renameInPotlucks(to name: String) async {
        let trimmed = String(name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(30))
        guard !trimmed.isEmpty, let uid = await existingUserID() else { return }
        for sessionID in SharedCache.recentSessionIDs() {
            guard let data = try? await sessionRef(sessionID).getDocument().data(),
                  data["mode"] as? String == GroupMode.potluck.rawValue,
                  data["status"] as? String == "open" else { continue }
            if let meet = (data["meetTime"] as? Timestamp)?.dateValue(), meet < Date() { continue }
            let member = sessionRef(sessionID).collection("members").document(uid)
            guard let current = try? await member.getDocument(), current.exists,
                  current.data()?["name"] as? String != trimmed else { continue }
            let unique = await uniqueName(trimmed, sessionID: sessionID, uid: uid)
            guard (try? await member.updateData(["name": unique])) != nil else { continue }
            SharedDefaults.store.set(unique, forKey: Self.nameKey(sessionID))
        }
    }

    // MARK: Details and hosts

    /// The creator makes someone in the potluck a co-host, or takes it back.
    func setCoHost(_ memberID: String, isHost: Bool, sessionID: String) async throws {
        _ = try await userID()
        try await sessionRef(sessionID).updateData([
            "hosts": isHost ? FieldValue.arrayUnion([memberID]) : FieldValue.arrayRemove([memberID])
        ])
    }

    // MARK: The same you on every device (1.4)

    /// Your personal link to this plan: opening it on a laptop signs in as you
    /// there, so you don't show up twice. The same link every time.
    func personalLink(sessionID: String) async throws -> URL {
        _ = try await userID()
        let result = try await Functions.functions(region: "us-central1")
            .httpsCallable("personalLink").call(["sessionId": sessionID])
        guard let text = (result.data as? [String: Any])?["url"] as? String, let url = URL(string: text) else {
            throw URLError(.badServerResponse)
        }
        return url
    }

    /// Hosts: "Same person as…" folds a duplicate into someone. Their dishes,
    /// RSVP and votes move over and the duplicate leaves the list.
    func mergeMember(_ duplicateID: String, into keepID: String, sessionID: String) async throws {
        _ = try await userID()
        _ = try await Functions.functions(region: "us-central1")
            .httpsCallable("mergeMembers").call(["sessionId": sessionID, "from": duplicateID, "into": keepID])
    }

    /// Hosts change the date and time, the address, the note, and extras, all at once.
    func updatePotluck(sessionID: String, meetTime: Date, address: String, note: String,
                       allowsExtras: Bool) async throws {
        _ = try await userID()
        let cleanAddress = String(address.trimmingCharacters(in: .whitespacesAndNewlines)
            .prefix(GroupSession.maxAddressLength))
        let cleanNote = String(note.trimmingCharacters(in: .whitespacesAndNewlines).prefix(GroupSession.maxNoteLength))
        try await sessionRef(sessionID).updateData([
            "meetTime": Timestamp(date: meetTime),
            "meetTimeLabel": MeetTimes.label(for: meetTime),
            "address": cleanAddress,
            "note": cleanNote.isEmpty ? FieldValue.delete() : cleanNote,
            "allowsExtras": allowsExtras
        ])
    }
}

/// A line on a new potluck's list: a dish ("Turkey"), or a category with
/// spots ("Desserts", 3).
struct PotluckDraft: Hashable, Sendable {
    var name: String
    var spots: Int = 1
}
