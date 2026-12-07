import Foundation
import FirebaseFirestore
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
    /// is removed instead (it was never on the host's list).
    func giveBack(_ item: PotluckItem, sessionID: String) async throws {
        let uid = try await userID()
        let ref = itemsRef(sessionID).document(item.id)
        if item.extra && item.addedByID == uid {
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

    /// Adds to the potluck. A host's addition goes on the list (optionally
    /// claimed by them); a guest's is an extra they're bringing.
    func addItem(name: String, sessionID: String, asHost: Bool, claim: Bool, count: Int) async throws {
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
        if claim || !asHost {
            data["claimedBy"] = me
            data["claimedByID"] = uid
            data["claimedAt"] = FieldValue.serverTimestamp()
        }
        try await ref.setData(data)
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
            if doc.data()["extra"] as? Bool == true, doc.data()["addedByID"] as? String == uid {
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
