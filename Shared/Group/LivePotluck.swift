import Foundation
import Observation
import FirebaseFirestore
import PickerCore

/// A potluck's dishes, kept up to date in real time (sessions/{id}/items).
/// The session itself and who's in come from `LiveSession`.
@MainActor
@Observable
final class LivePotluck {
    let sessionID: String

    private(set) var items: [PotluckItem] = []
    /// The first snapshot has arrived (before it, an empty list means "loading").
    private(set) var isLoaded = false

    @ObservationIgnored nonisolated(unsafe) private var listener: ListenerRegistration?

    init(sessionID: String) {
        self.sessionID = sessionID
    }

    deinit {
        listener?.remove()
    }

    var board: PotluckBoard { PotluckBoard(items) }

    func start() async {
        guard listener == nil else { return }
        guard (try? await GroupService.shared.userID()) != nil else { return }
        guard listener == nil else { return }
        listener = GroupService.shared.sessionRef(sessionID).collection("items")
            .addSnapshotListener { [weak self] snapshot, _ in
                guard let snapshot else { return }
                let items = snapshot.documents.compactMap { try? $0.data(as: PotluckItem.self) }
                Task { @MainActor in
                    self?.items = items
                    self?.isLoaded = true
                }
            }
    }

    func stop() {
        listener?.remove()
        listener = nil
    }
}
