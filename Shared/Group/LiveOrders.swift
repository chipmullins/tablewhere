import Foundation
import Observation
import FirebaseFirestore
import PickerCore

/// Order together's orders, kept up to date in real time. The organizer sees
/// everyone's (sessions/{id}/orders); everyone else only sees their own, since
/// the rules keep orders private. The session itself comes from `LiveSession`.
@MainActor
@Observable
final class LiveOrders {
    let sessionID: String

    /// Everyone's orders (organizer), or just yours.
    private(set) var orders: [OrderEntry] = []
    private(set) var isLoaded = false

    @ObservationIgnored nonisolated(unsafe) private var listener: ListenerRegistration?
    @ObservationIgnored private var listeningAsOrganizer: Bool?

    init(sessionID: String) {
        self.sessionID = sessionID
    }

    deinit {
        listener?.remove()
    }

    func mine(_ userID: String?) -> OrderEntry? {
        guard let userID else { return nil }
        return orders.first { $0.userID == userID }
    }

    /// Starts (or switches) listening: everyone's orders for the organizer, else your own.
    func start(asOrganizer: Bool) async {
        guard listeningAsOrganizer != asOrganizer || listener == nil else { return }
        guard let uid = try? await GroupService.shared.userID() else { return }
        listener?.remove()
        listeningAsOrganizer = asOrganizer
        let ref = GroupService.shared.ordersRef(sessionID)
        if asOrganizer {
            listener = ref.addSnapshotListener { [weak self] snapshot, _ in
                guard let snapshot else { return }
                let orders = snapshot.documents
                    .map { GroupService.entry(id: $0.documentID, data: $0.data()) }
                    .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
                Task { @MainActor in
                    self?.orders = orders
                    self?.isLoaded = true
                }
            }
        } else {
            listener = ref.document(uid).addSnapshotListener { [weak self] snapshot, _ in
                let orders = snapshot.flatMap { snap in
                    snap.exists ? snap.data().map { [GroupService.entry(id: snap.documentID, data: $0)] } : nil
                } ?? []
                Task { @MainActor in
                    self?.orders = orders
                    self?.isLoaded = true
                }
            }
        }
    }

    func stop() {
        listener?.remove()
        listener = nil
        listeningAsOrganizer = nil
    }
}
